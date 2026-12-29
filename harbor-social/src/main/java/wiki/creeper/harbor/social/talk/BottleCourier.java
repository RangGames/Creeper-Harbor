package wiki.creeper.harbor.social.talk;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.RigOptions;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.social.Social;

/** Cosmetic only. The bottle is a rig part and never enters an inventory. Main thread. */
public final class BottleCourier {
    private static final RigId ID = RigId.parse("harbor:rig/social/courier");
    private final Social social;
    private final Tasks tasks;
    private final Map<UUID, RigInstance> active = new HashMap<>();

    public BottleCourier(Social social, Tasks tasks) {
        this.social = social;
        this.tasks = tasks;
    }

    void show(Player player, String clip) {
        try {
            if (!player.isOnline() || player.isDead()) return;
            UUID owner = player.getUniqueId();
            clear(owner);
            Location eye = player.getEyeLocation();
            eye.setPitch(0);
            var offset = eye.getDirection().multiply(1.85).setY(-0.35);
            Location at = eye.add(offset);
            at.setYaw(at.getYaw() + 180);
            if (!at.isChunkLoaded()) return;
            var rig =
                    social.api()
                            .rigs()
                            .spawn(ID, at, RigOptions.privateTo(player).withAnimation(clip));
            active.put(owner, rig);
            // Follow movement through the handoff; after that, leave the flight in world space.
            Runnable flight =
                    new Runnable() {
                        private int tick;

                        @Override
                        public void run() {
                            if (!rig.equals(active.get(owner))) return;
                            try {
                                tick += 2;
                                if (!rig.isValid()
                                        || tick >= 118
                                        || !player.isOnline()
                                        || player.isDead()
                                        || !player.getWorld().equals(at.getWorld())) {
                                    clear(owner);
                                    return;
                                }
                                if (tick <= 84) {
                                    Location target = player.getEyeLocation().add(offset);
                                    double moved = target.distanceSquared(rig.location());
                                    if (moved > 36 || !target.isChunkLoaded()) {
                                        clear(owner);
                                        return;
                                    }
                                    if (moved > 0.0001) rig.moveTo(target, 2);
                                }
                                var _ = tasks.later(2, this);
                            } catch (RuntimeException error) {
                                clear(owner);
                                social.log().warn("Bottle courier playback failed", error);
                            }
                        }
                    };
            var _ = tasks.later(2, flight);
        } catch (RuntimeException error) {
            social.log().warn("Bottle courier unavailable for {}", clip, error);
        }
    }

    private void clear(UUID owner) {
        var old = active.remove(owner);
        if (old != null && old.isValid()) old.remove();
    }

    public void close() {
        List.copyOf(active.keySet()).forEach(this::clear);
    }
}
