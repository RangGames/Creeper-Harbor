package wiki.creeper.harbor.fishing.present;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.SwingAnimation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.content.FishingPresets;

/**
 * Casting pose (presets.yml cast_pose, proposed): a slow forced swing plus two rod model frames,
 * wound back then thrown forward.
 *
 * <p>The caster's own rod is never changed (changing the held item would replay the first-person
 * equip dip). The caster instead gets an item cooldown on the rod, which the pack reads with
 * range_dispatch on minecraft:cooldown (smooth on the client, 60%+ = wind-up, above 0 = throw).
 * Cooldowns are only known to their owner, so the players tracking the caster get a held item sent
 * only to them with custom_model_data string 0 = {@value #BACK} / {@value #THROW}, then the real
 * item again. Main thread only.
 */
final class CastPose {

    static final String BACK = "cast_back";
    static final String THROW = "cast_throw";

    private final Tasks tasks;

    /** Latest pose per player: a newer cast makes the older one's steps no-ops. */
    private final Map<UUID, Integer> runs = new HashMap<>();

    private int next;

    CastPose(Tasks tasks) {
        this.tasks = tasks;
    }

    void play(Player player, FishingPresets.CastPose pose) {
        if (!pose.enabled()) {
            return;
        }
        player.swingHand(
                EquipmentSlot.HAND,
                SwingAnimation.swingAnimation()
                        .type(
                                pose.type().equals("stab")
                                        ? SwingAnimation.Animation.STAB
                                        : SwingAnimation.Animation.WHACK)
                        .duration(pose.swingTicks())
                        .build());
        ItemStack rod = player.getInventory().getItemInMainHand();
        int frames = pose.frameTicks();
        if (frames <= 0 || rod.getType() != Material.FISHING_ROD) {
            return;
        }
        player.setCooldown(rod, frames);
        List<Player> viewers = new ArrayList<>(player.getTrackedBy());
        if (viewers.isEmpty()) {
            return;
        }
        UUID id = player.getUniqueId();
        int run = ++next;
        runs.put(id, run);
        show(player, viewers, frame(rod, BACK));
        var _ =
                tasks.later(
                        pose.backTicks(),
                        () -> {
                            if (current(id, run)) {
                                show(player, viewers, frame(rod, THROW));
                            }
                        });
        var _ =
                tasks.later(
                        frames,
                        () -> {
                            if (current(id, run)) {
                                runs.remove(id);
                                show(player, viewers, player.getInventory().getItemInMainHand());
                            }
                        });
    }

    void forget(UUID player) {
        runs.remove(player);
    }

    private boolean current(UUID id, int run) {
        Integer latest = runs.get(id);
        return latest != null && latest == run;
    }

    private static void show(Player player, List<Player> viewers, ItemStack item) {
        if (!player.isOnline()) {
            return;
        }
        for (Player viewer : viewers) {
            if (viewer.isOnline() && viewer.canSee(player)) {
                viewer.sendEquipmentChange(player, EquipmentSlot.HAND, item);
            }
        }
    }

    /** The rod with the frame name as custom_model_data string 0 (its own data kept after it). */
    private static ItemStack frame(ItemStack rod, String name) {
        ItemStack copy = rod.clone();
        CustomModelData base = copy.getData(DataComponentTypes.CUSTOM_MODEL_DATA);
        CustomModelData.Builder data = CustomModelData.customModelData().addString(name);
        if (base != null) {
            data.addStrings(base.strings())
                    .addFloats(base.floats())
                    .addFlags(base.flags())
                    .addColors(base.colors());
        }
        copy.setData(DataComponentTypes.CUSTOM_MODEL_DATA, data.build());
        return copy;
    }
}
