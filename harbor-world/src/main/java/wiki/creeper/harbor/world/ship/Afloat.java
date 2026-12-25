package wiki.creeper.harbor.world.ship;

import org.bukkit.entity.Boat;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.RigInstance;

/** A launched boat. Main thread only. */
final class Afloat {
    ShipRepository.Row row;
    final Boat boat;
    @Nullable ExplorerDeck deck;
    @Nullable RigInstance rig;
    final boolean follow;
    final SeaPassage passage = new SeaPassage();
    final CruiseSpeed cruise = new CruiseSpeed();
    double damage;
    int ticks;

    /** Looping sailing sound (only while moving under control, '15. sound' 4.4). */
    HarborSounds.Loop engine = HarborSounds.Loop.NONE;

    // Sailing presentation state (ShipFx)
    double lastX = Double.NaN;
    double lastZ;

    /** Smoothed horizontal velocity (blocks/tick), from position deltas. */
    double vx;

    double vz;

    /** Distance moved in the previous tick (blocks), for telling a bump from a late update. */
    double lastStep;

    /** Ticks since the current wake piece started (-1 = none). */
    int wakeAge = -1;

    /** Ticks left without a wake after a bump. */
    int wakeHold;

    double wakeDir;
    int lastDurability = -1;
    double appliedOffset = Double.NaN;
    double lastYaw = Double.NaN;

    /** Smoothed yaw change per tick (degrees). */
    double yawRate;

    /** Height that puts the hull's waterline on the water (blocks, NaN until measured). */
    double lift = Double.NaN;

    double appliedLift = Double.NaN;

    Afloat(ShipRepository.Row row, Boat boat, @Nullable RigInstance rig, boolean follow) {
        this.row = row;
        this.boat = boat;
        this.rig = rig;
        this.follow = follow;
    }
}
