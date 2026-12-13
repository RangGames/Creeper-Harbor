package wiki.creeper.harbor.shop.cosmetic;

import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.entity.Dummy;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import com.ticxo.modelengine.api.model.bone.BoneBehaviorTypes;
import com.ticxo.modelengine.api.model.bone.ModelBone;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/**
 * The body of a posed emote (proposed): the Model Engine model {@code emote_body} (blueprint {@code
 * ModelEngine/blueprints/Harbor/emote_body.bbmodel}, made by the server folder's {@code
 * tools/emote_body.py}; classic player limb bones, so it wears the emoting player's skin without a
 * skin upload) standing where the emote began, shown to everyone in range, playing the looping
 * animation named like the motion. The player is hidden meanwhile ({@link NapBody#vanish}). Loaded
 * only while Model Engine is installed.
 */
final class EmoteBody {

    static final String MODEL = "emote_body";

    private final Dummy<?> dummy;

    private EmoteBody(Dummy<?> dummy) {
        this.dummy = dummy;
    }

    /**
     * Spawns the body at {@code at} (yaw = facing) in the player's skin, playing {@code animation};
     * null if the model or the animation is not loaded.
     */
    static @Nullable EmoteBody spawn(Player player, Location at, String animation) {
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
        dummy.setLocation(at);
        dummy.setYBodyRot(at.getYaw());
        dummy.setYHeadRot(at.getYaw());
        ModeledEntity entity = ModelEngineAPI.createModeledEntity(dummy);
        entity.addModel(model, true);
        for (ModelBone bone : model.getBones().values()) {
            bone.getBoneBehavior(BoneBehaviorTypes.PLAYER_LIMB)
                    .ifPresent(limb -> limb.setTexture(player));
        }
        model.getAnimationHandler().playAnimation(animation, 0.1, 0.1, 1, true);
        return new EmoteBody(dummy);
    }

    void remove() {
        dummy.setRemoved(true);
    }
}
