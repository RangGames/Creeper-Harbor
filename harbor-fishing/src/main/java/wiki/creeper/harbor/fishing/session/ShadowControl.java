package wiki.creeper.harbor.fishing.session;

import java.util.List;
import java.util.random.RandomGenerator;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.fishing.Locs;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.fishing.api.ShadowDriver;
import wiki.creeper.harbor.fishing.content.FishingPresets;
import wiki.creeper.harbor.fishing.present.ShadowPresenter;

/**
 * Shadow progress for one session (docs 20 3.4). While waiting it starts underwater 6~10 blocks
 * from the bobber and approaches over the wait time, goes under the bobber on the bite, moves left
 * and right with the fish direction during the minigame and leaps on jump patterns. If Wildlife
 * takes over (ShadowDriver), nothing is drawn while waiting and it takes over from that
 * individual's position at the bite. Also keeps where the shadow is and which way it swims for the
 * shader layer ({@link #position}, {@link #heading}). Main thread only.
 */
final class ShadowControl {

    private static final double DEPTH = 1.2;
    private static final int STEP_TICKS = 40;
    private static final double SIDE = 2.0;

    private final ShadowPresenter presenter;
    private final Player viewer;
    private final FishDef fish;
    private final FishingPresets.GradePreset preset;
    private final boolean glow;
    private final Location hook;
    private final int waitTicks;
    private @Nullable ShadowDriver driver;
    private ShadowPresenter.@Nullable Shadow shadow;
    private @Nullable Location start;
    private int elapsed;
    private boolean bitten;

    // Shader tracking: the current move (from → to over ticks) and the last heading
    private @Nullable Location fxFrom;
    private @Nullable Location fxTo;
    private long fxStart;
    private int fxTicks = 1;
    private double fxHeading;

    ShadowControl(
            ShadowPresenter presenter,
            Player viewer,
            FishDef fish,
            FishingPresets.GradePreset preset,
            boolean glow,
            Location hook,
            int waitTicks,
            @Nullable ShadowDriver driver,
            RandomGenerator random) {
        this.presenter = presenter;
        this.viewer = viewer;
        this.fish = fish;
        this.preset = preset;
        this.glow = glow;
        this.hook = hook.clone();
        this.waitTicks = Math.max(1, waitTicks);
        this.driver = driver;
        if (driver != null) {
            driver.approach(this.hook, waitTicks);
            Location at = driver.location();
            this.shadow = presenter.spawn(viewer, at, fish, preset, glow);
            track(at, 1);
        } else {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = 6 + random.nextDouble() * 4;
            Location from =
                    under(this.hook).add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
            this.start = from;
            this.shadow = presenter.spawn(viewer, from, fish, preset, glow);
            track(from, 1);
        }
    }

    /** Moves the drawn shadow and records the move for the shader. */
    private void move(ShadowPresenter.Shadow own, Location target, int ticks) {
        own.moveTo(target, ticks);
        track(target, ticks);
    }

    private void track(Location target, int ticks) {
        Location from = fxTo == null ? target : position();
        double dx = target.getX() - from.getX();
        double dz = target.getZ() - from.getZ();
        if (dx * dx + dz * dz > 0.01) {
            fxHeading = Math.atan2(dx, dz);
        }
        fxFrom = from;
        fxTo = target.clone();
        fxStart = Bukkit.getCurrentTick();
        fxTicks = Math.max(1, ticks);
    }

    /** Where the fish is now (the takeover individual, or the drawn shadow on its way). */
    Location position() {
        ShadowDriver d = driver;
        if (d != null && shadow == null && d.isValid()) {
            Location at = d.location();
            if (fxTo != null) {
                double dx = at.getX() - fxTo.getX();
                double dz = at.getZ() - fxTo.getZ();
                if (dx * dx + dz * dz > 0.01) {
                    fxHeading = Math.atan2(dx, dz);
                }
            }
            fxTo = at.clone();
            return at;
        }
        Location to = fxTo;
        Location from = fxFrom;
        if (to == null || from == null) {
            return under(hook);
        }
        double k = Math.clamp((double) (Bukkit.getCurrentTick() - fxStart) / fxTicks, 0.0, 1.0);
        return from.clone().add(to.toVector().subtract(from.toVector()).multiply(k));
    }

    /** Heading of the fish (radians, 0 = +Z toward +X): where it last swam. */
    double heading() {
        return fxHeading;
    }

    /** Whether the viewer sees the shadow's grade color (feature_shadow_grade skill). */
    boolean tinted() {
        return glow && preset.glowColor() != null;
    }

    private static Location under(Location at) {
        return at.clone().add(0, -DEPTH, 0);
    }

    /**
     * FishingService.claimShadow for a session: only while waiting. Hands an existing shadow over,
     * or starts a driver-only control if none was drawn yet.
     */
    static boolean claimFor(
            FishingSession s,
            Player player,
            ShadowDriver driver,
            ShadowPresenter shadows,
            FishingPresets presets,
            RandomGenerator random) {
        FishDef fish = s.fish;
        Location hook = s.hookLoc;
        if (fish == null || hook == null || s.state != SessionState.WAITING) {
            return false;
        }
        int remaining = Math.max(20, s.waitTicks - s.castTicks);
        ShadowControl control = s.shadow;
        if (control != null) {
            return control.claim(driver, remaining);
        }
        s.shadow =
                new ShadowControl(
                        shadows,
                        player,
                        fish,
                        presets.of(fish.grade()),
                        false,
                        hook,
                        remaining,
                        driver,
                        random);
        return true;
    }

    /**
     * Accepts a takeover individual (FishingService.claimShadow, while waiting). If a default
     * shadow already exists, it follows the claimed fish.
     */
    boolean claim(ShadowDriver claimed, int remainingTicks) {
        if (driver != null) {
            return false;
        }
        driver = claimed;
        claimed.approach(hook, remainingTicks);
        return true;
    }

    boolean hasDriver() {
        return driver != null;
    }

    /** One tick while waiting. */
    void tickWaiting() {
        if (bitten) return;
        elapsed++;
        if (elapsed % (driver == null ? STEP_TICKS : 3) != 0) {
            return;
        }
        ShadowDriver d = driver;
        if (d != null) {
            if (!d.isValid()) {
                // If the individual disappears, switch to the default shadow immediately
                d.release(false);
                driver = null;
                start = d.location();
                if (shadow != null) move(shadow, under(hook), 3);
            } else if (shadow != null) {
                move(shadow, d.location(), 3);
            }
            return;
        }
        ShadowPresenter.Shadow own = shadow;
        Location from = start;
        if (own == null || from == null) {
            return;
        }
        double progress = Math.min(1, (double) (elapsed + STEP_TICKS) / waitTicks);
        Location target = under(hook);
        Vector delta = target.toVector().subtract(from.toVector()).multiply(progress);
        move(own, from.clone().add(delta), STEP_TICKS);
    }

    /** Bite: the takeover individual dives and the default shadow takes over at that spot. */
    void bite() {
        bitten = true;
        ShadowDriver d = driver;
        if (d != null) {
            d.bite();
            Location at = d.location();
            if (shadow == null) {
                shadow = presenter.spawn(viewer, at, fish, preset, glow);
                track(at, 1);
            }
        }
        ShadowPresenter.Shadow own = shadow;
        if (own != null) {
            move(own, under(hook), 4);
            own.bite();
        }
    }

    /** During the minigame: moves left/right toward the fish direction (every 10 ticks). */
    void tickFight(Minigame.Direction direction, int ticks) {
        ShadowPresenter.Shadow own = shadow;
        if (own == null || ticks % 10 != 0) {
            return;
        }
        Location eye = Locs.of(viewer);
        Vector forward = hook.toVector().subtract(eye.toVector()).setY(0);
        if (forward.lengthSquared() < 1e-6) {
            return;
        }
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        double side =
                switch (direction) {
                    case LEFT -> -SIDE;
                    case RIGHT -> SIDE;
                    case CENTER -> 0;
                };
        move(own, under(hook).add(right.multiply(side)), 10);
        if (side == 0) {
            // Holding still: it faces away from the angler, pulling
            fxHeading = Math.atan2(forward.getX(), forward.getZ());
        }
    }

    void jump(List<Player> extraViewers) {
        ShadowPresenter.Shadow own = shadow;
        if (own != null) {
            own.jump(extraViewers);
        }
    }

    /** End: removes the shadow and releases the takeover individual. */
    void close(boolean caught) {
        ShadowPresenter.Shadow own = shadow;
        if (own != null) {
            own.remove();
            shadow = null;
        }
        ShadowDriver d = driver;
        if (d != null) {
            driver = null;
            d.release(caught);
        }
    }
}
