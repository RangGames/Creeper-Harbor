package wiki.creeper.harbor.shop.cosmetic;

import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.entity.Dummy;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import com.ticxo.modelengine.api.model.bone.BoneBehaviorTypes;
import com.ticxo.modelengine.api.model.bone.ModelBone;
import com.ticxo.modelengine.api.nms.entity.wrapper.BodyRotationController;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The body of a posed emote (proposed): the Model Engine model {@code emote_body} (blueprint {@code
 * ModelEngine/blueprints/Harbor/emote_body.bbmodel}, made by the server folder's {@code
 * tools/emote_body.py}; classic player limb bones, so it wears the emoting player's skin without a
 * skin upload) standing where the emote began, shown to everyone in range, playing the looping
 * animation named like the motion. The player is hidden meanwhile ({@link NapBody#vanish}), so the
 * body holds and wears what the player would show ({@link OutfitManager.BodyItems}) on its item
 * bones: main and off hand, head item and backpack. Loaded only while Model Engine is installed.
 */
final class EmoteBody {

    static final String MODEL = "emote_body";

    /** Item bones of the blueprint (tools/emote_body.py ITEM_BONES). */
    private static final String MAIN = "ir_main";

    private static final String OFF = "il_off";
    private static final String HAT = "ih_hat";
    private static final String BACK = "ih_back";

    private final Dummy<?> dummy;
    private final ActiveModel model;
    private final UUID player;

    /** Read by Model Engine's item suppliers (possibly off the main thread). */
    private volatile OutfitManager.BodyItems items;

    private EmoteBody(
            Dummy<?> dummy, ActiveModel model, UUID player, OutfitManager.BodyItems items) {
        this.dummy = dummy;
        this.model = model;
        this.player = player;
        this.items = items;
    }

    /**
     * Spawns the body at {@code at} (yaw = facing) in the player's skin, playing {@code animation};
     * null if the model or the animation is not loaded.
     */
    static @Nullable EmoteBody spawn(
            Player player, Location at, String animation, OutfitManager.BodyItems items) {
        ActiveModel model;
        try {
            model = ModelEngineAPI.createActiveModel(MODEL);
        } catch (RuntimeException e) {
            return null;
        }
        if (model == null || !model.getBlueprint().getAnimations().containsKey(animation)) {
            return null;
        }
        Dummy<?> dummy = new Dummy<>();
        float yaw = at.getYaw();
        dummy.setLocation(at);
        dummy.setYBodyRot(yaw);
        dummy.setYHeadRot(yaw);
        dummy.setXHeadRot(0f);
        // The dummy's body rotation controller keeps its own body and head yaw (0 = south at
        // first) and eases them toward the head over a few ticks, so the body started facing
        // south and turned: set them to the facing too, and keep the body from turning
        BodyRotationController turn = dummy.getBodyRotationController();
        turn.setYBodyRot(yaw);
        turn.setYHeadRot(yaw);
        turn.setXHeadRot(0f);
        turn.setRotationDelay(Integer.MAX_VALUE);
        ModeledEntity entity = ModelEngineAPI.createModeledEntity(dummy);
        entity.addModel(model, true);
        for (ModelBone bone : model.getBones().values()) {
            bone.getBoneBehavior(BoneBehaviorTypes.PLAYER_LIMB)
                    .ifPresent(limb -> limb.setTexture(player));
        }
        model.getAnimationHandler().playAnimation(animation, 0.1, 0.1, 1, true);
        EmoteBody body = new EmoteBody(dummy, model, player.getUniqueId(), items);
        body.hold(MAIN, null, () -> body.items.main());
        body.hold(OFF, null, () -> body.items.off());
        body.hold(HAT, null, () -> body.items.head());
        body.hold(BACK, ItemDisplay.ItemDisplayTransform.FIXED, () -> body.items.back());
        NapBody.POSING.add(player.getUniqueId());
        return body;
    }

    private void hold(
            String bone,
            ItemDisplay.@Nullable ItemDisplayTransform display,
            Supplier<ItemStack> item) {
        ModelBone b = model.getBones().get(bone);
        if (b == null) {
            return;
        }
        b.getBoneBehavior(BoneBehaviorTypes.ITEM)
                .ifPresent(
                        held -> {
                            if (display != null) {
                                held.setDisplay(display);
                            }
                            held.setItemProvider(item);
                        });
    }

    /** What the body holds and wears now (the player changed hands or cosmetics meanwhile). */
    void dress(OutfitManager.BodyItems now) {
        items = now;
    }

    void remove() {
        NapBody.POSING.remove(player);
        dummy.setRemoved(true);
    }
}
