package wiki.creeper.harbor.shop.cosmetic;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.RigInstance;

/** One spawned pet's state for {@link PetManager} (proposed). Main thread only. */
final class PetState {

    private PetState() {}

    enum Mode {
        GROUND,
        WATER,
        PERCH
    }

    static final class Pet {
        final RigInstance rig;
        final Interaction hitbox;
        final @Nullable String idleAnimation;
        final Set<UUID> hitboxShown = new HashSet<>();
        final Set<UUID> nameShown = new HashSet<>();
        @Nullable TextDisplay nameTag;

        /** Lifted by a hop: the next update must put it back down even if it did not move. */
        boolean lifted;

        List<Player> viewers = List.of();
        Location pos;
        Mode mode = Mode.GROUND;
        boolean moving;
        boolean staying;
        @Nullable String animation;
        @Nullable Location vehicleLast;
        long holdUntil = -1;
        long happyUntil = -1;
        long lastPetted = Long.MIN_VALUE / 2;

        Pet(RigInstance rig, Interaction hitbox, @Nullable String idleAnimation, Location pos) {
            this.rig = rig;
            this.hitbox = hitbox;
            this.idleAnimation = idleAnimation;
            this.pos = pos;
        }
    }
}
