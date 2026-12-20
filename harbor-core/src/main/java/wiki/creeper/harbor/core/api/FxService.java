package wiki.creeper.harbor.core.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxShared;

/**
 * Shared shader presentation (resource pack post effect {@code harbor:fx}, proposed). Every module
 * draws its world-space effects through one bus per viewer, so effects of several modules can be on
 * screen at once: Core owns the viewer's bus displays, the origin they are relative to and the post
 * effect itself. Slot numbers and kinds are in Common {@code fx.FxShared}.
 *
 * <p>Two ways to draw:
 *
 * <ul>
 *   <li>A domain block (ambience, fishing, sea event, story: {@code FxShared.*_BASE}): a few slots
 *       of state the domain's shader include reads every frame (a bobber position, a fog color…).
 *       Write it with {@link View#set}/{@link View#setPos}, clear it with {@link View#clear}.
 *   <li>A timed effect ({@link Effect}): one row of the effect table (a ripple, a light pillar…),
 *       dropped when its time is up. The oldest effect makes room when the table is full.
 * </ul>
 *
 * <p>Viewers with presentation intensity 0 (/설정 or /낚시 설정, flag {@code fishing/settings/intensity})
 * get nothing: callers keep their plain fallback (particles) for them, see {@link #enabled}.
 * Players can also turn single parts off in /설정 ({@link FxOption}): domains ask with {@link
 * #view(Player, FxOption)} / {@link #enabled(Player, FxOption)} and use the same plain fallback
 * when their option is off. Main thread only.
 */
public interface FxService {

    /**
     * One timed effect of the table.
     *
     * @param kind {@code FxShared.K_*} or a domain kind
     * @param style kind specific style (0..255)
     * @param at world position (the effect's center; ground or water level for flat effects)
     * @param size radius in blocks
     * @param aux kind specific (height, length, ring count… see the kind)
     * @param dirRadians direction (0 = +Z, toward +X)
     * @param ticks duration in ticks (1..65535)
     * @param rgb color as 0xRRGGBB
     */
    record Effect(
            int kind,
            int style,
            Location at,
            double size,
            double aux,
            double dirRadians,
            int ticks,
            int rgb) {}

    /** One viewer's bus. Values outlive a single tick until changed or cleared. */
    interface View {

        /**
         * Current value of a slot (e.g. to change some bits of the shared HUD widget slot without
         * clearing another module's bits).
         */
        int get(int slot);

        /** Sets a 16-bit slot (header slots are Core's: only domain block slots). */
        void set(int slot, int value);

        /**
         * Sets three slots (x, y, z) to a world position relative to the viewer's origin. Kept in
         * world coordinates: Core re-encodes it when the origin moves.
         */
        void setPos(int slot, double x, double y, double z);

        /** Sets a slot to the stamp of now (the shader measures the age from it). */
        void stamp(int slot);

        /** Zeroes a domain block ({@code base}, {@code size} slots). */
        void clear(int base, int size);

        /** Adds a timed effect for this viewer only. */
        void effect(Effect effect);

        /**
         * Free rows of this viewer's effect table (proposed). Streams of short effects (ship wakes)
         * check it so they never push out another module's long effect.
         */
        default int effectRoom() {
            return FxShared.FX_MAX;
        }

        /**
         * Turns HUD widget bits ({@code FxShared.W_*}) on or off without touching the bits other
         * modules own (the widget slot is shared by every HUD producer).
         */
        default void widgets(int bits, boolean on) {
            int slot = FxShared.HUD_BASE + FxShared.H_WIDGETS;
            int now = get(slot);
            int next = on ? now | bits : now & ~bits;
            if (next != now) {
                set(slot, next);
            }
        }
    }

    /** Whether the player sees shader effects (intensity 1 or 2). */
    boolean enabled(Player player);

    /** Presentation intensity 0 (minimal) … 2 (full). */
    int intensity(Player player);

    /**
     * The player's bus, or null when they have shader effects off. Writing to it keeps the post
     * effect on while the block holds data or effects are running.
     */
    @Nullable View view(Player player);

    /** Adds a timed effect for every enabled player within {@code viewRadius} blocks. */
    void effect(Effect effect, double viewRadius);

    /** Whether the player sees shader effects and has that option on (/설정). */
    default boolean enabled(Player player, FxOption option) {
        return enabled(player) && (options(player) & option.bit()) != 0;
    }

    /**
     * The player's bus for one domain, or null when they have shader effects off or turned that
     * option off (then the caller uses its plain fallback, as for intensity 0).
     */
    default @Nullable View view(Player player, FxOption option) {
        return enabled(player, option) ? view(player) : null;
    }

    /**
     * Like {@link #effect(Effect, double)}, skipping players who turned {@code option} off. Callers
     * check {@link #enabled(Player, FxOption)} for their fallback.
     */
    void effect(Effect effect, double viewRadius, FxOption option);

    /** The player's graphics option bits ({@code FxShared.O_*}, all on by default). */
    default int options(Player player) {
        return FxShared.O_ALL;
    }

    /**
     * Keeps the post effect on for the player even with nothing on the shared page (Harbor-Boss
     * draws on its own page of the same post effect). Idempotent per reason.
     */
    void hold(Player player, String reason);

    /** Releases a {@link #hold}. */
    void release(Player player, String reason);

    /**
     * Takes the post effect and the bus displays off the player while any suppress reason is set
     * (proposed). For screens that draw with their own post effect and read the depth buffer (the
     * mahjong table): the bus glyphs would show up in it. Idempotent per reason.
     */
    default void suppress(Player player, String reason) {}

    /** True while a dedicated camera owns the screen. Main thread only. */
    default boolean hudSuppressed(Player player) {
        return false;
    }

    /** Lifts a {@link #suppress}. */
    default void unsuppress(Player player, String reason) {}

    /** The screen curtain of world and server moves (see {@link Curtain}). */
    default Curtain curtain() {
        return Curtain.NOOP;
    }

    /**
     * Screen curtain of world and server moves (proposed): a slanted wipe in the deep sea blue of
     * the pack's loading screens covers the screen before a move and sweeps off after arrival, so
     * the client's own loading screens (blanked to the same blue by the pack) read as part of it.
     * Core covers moves that go through {@link ProxyBridge} and reveals after every world change
     * and join; modules that move players themselves cover first and wait the returned ticks.
     * Players with story effects off in /설정 (or shader effects off) move without it. Main thread
     * only.
     */
    interface Curtain {

        /**
         * Starts covering the screen (does nothing if it is covered already).
         *
         * @return ticks to wait before moving: 0 if the player does not see the curtain or it is
         *     fully covered already
         */
        int cover(Player player);

        /**
         * Covers the screen at once and keeps it covered (an arrival whose final teleport is still
         * to come): a pending reveal is called off.
         */
        void hold(Player player);

        /** Sweeps the cover off shortly (after the arrival teleport, or when a move failed). */
        void reveal(Player player);

        /** Used when Core has not registered the service (tests). */
        Curtain NOOP =
                new Curtain() {
                    @Override
                    public int cover(Player player) {
                        return 0;
                    }

                    @Override
                    public void hold(Player player) {}

                    @Override
                    public void reveal(Player player) {}
                };
    }

    /** Used when Core has not registered the service (tests). */
    FxService NOOP =
            new FxService() {
                @Override
                public boolean enabled(Player player) {
                    return false;
                }

                @Override
                public int intensity(Player player) {
                    return 0;
                }

                @Override
                public @Nullable View view(Player player) {
                    return null;
                }

                @Override
                public void effect(Effect effect, double viewRadius) {}

                @Override
                public void effect(Effect effect, double viewRadius, FxOption option) {}

                @Override
                public void hold(Player player, String reason) {}

                @Override
                public void release(Player player, String reason) {}
            };
}
