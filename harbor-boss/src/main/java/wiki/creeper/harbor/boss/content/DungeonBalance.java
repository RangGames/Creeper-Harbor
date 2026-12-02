package wiki.creeper.harbor.boss.content;

import wiki.creeper.harbor.common.content.type.Balance;

/**
 * The {@code dungeon} section of balance.yml (undersea ruins dungeon). The design names only the
 * daily entry limit and oxygen management, so every value here is a proposed value. Oxygen defaults
 * follow World's ash trench oxygen ({@code world.env.oxygen}).
 */
public record DungeonBalance(Balance balance) {

    private static final String P = "dungeon.";

    public static DungeonBalance defaults() {
        return new DungeonBalance(Balance.of(java.util.Map.of()));
    }

    /**
     * Open the run on the requesting server when no instance server answers (single server setups;
     * instance_servers.dungeon is empty by default).
     */
    public boolean localFallback() {
        return balance.bool(P + "local_fallback", true);
    }

    /** Dungeon cells per server (concurrent runs). */
    public int cells() {
        return Math.max(1, balance.integer(P + "cells", 4));
    }

    /** Distance between cells along Z. */
    public int cellSpacing() {
        return Math.max(256, balance.integer(P + "cell_spacing", 512));
    }

    /** Floor height of the rooms in the dungeon world. */
    public int baseY() {
        return balance.integer(P + "base_y", 40);
    }

    public int replySeconds() {
        return Math.max(1, balance.integer(P + "reply_seconds", 4));
    }

    public int arriveSeconds() {
        return Math.max(5, balance.integer(P + "arrive_seconds", 60));
    }

    /** Countdown after the party arrives before the first room starts. */
    public int startDelaySeconds() {
        return Math.max(0, balance.integer(P + "start_delay_seconds", 5));
    }

    /** A member who quits keeps the slot this long (rejoin). */
    public int leaveKeepSeconds() {
        return Math.max(5, balance.integer(P + "leave_keep_seconds", 60));
    }

    /** Wait before sending everyone back after the run ends. */
    public int endReturnSeconds() {
        return Math.max(1, balance.integer(P + "end_return_seconds", 10));
    }

    // ------------------------------------------------------------------ Oxygen

    public double oxygenMax() {
        return Math.max(10, balance.number(P + "oxygen.max_s", 90));
    }

    public double oxygenNoHelmetMult() {
        return balance.number(P + "oxygen.no_helmet_mult", 2.0);
    }

    public double oxygenRecover() {
        return balance.number(P + "oxygen.recover", 6.0);
    }

    public double oxygenDamage() {
        return balance.number(P + "oxygen.damage", 2.0);
    }

    public double oxygenPocketRadius() {
        return balance.number(P + "oxygen.pocket_radius", 3.0);
    }

    /** Helmet that halves oxygen use (the diving helmet, '3. item list'). */
    public String helmetItem() {
        return balance.string(P + "oxygen.helmet_item").orElse("item/gear/diving_helmet");
    }

    public double oxygenWarnRatio() {
        return balance.number(P + "oxygen.warn_ratio", 0.25);
    }

    // ------------------------------------------------------------------ Rooms

    public double goalRadius() {
        return balance.number(P + "goal_radius", 3.0);
    }

    public double ringRadius() {
        return balance.number(P + "ring.radius", 2.2);
    }

    public int glyphRevealTicks() {
        return Math.max(4, balance.integer(P + "glyph.reveal_ticks", 16));
    }

    public int glyphGapTicks() {
        return Math.max(0, balance.integer(P + "glyph.gap_ticks", 6));
    }

    /** Oxygen lost by the player who presses a wrong glyph. */
    public double glyphPenaltyOxygen() {
        return balance.number(P + "glyph.penalty_oxygen", 15);
    }

    public int glyphRetrySeconds() {
        return Math.max(1, balance.integer(P + "glyph.retry_seconds", 3));
    }

    public String glyphIdleBlock() {
        return balance.string(P + "glyph.idle_block").orElse("minecraft:chiseled_stone_bricks");
    }

    public String glyphLitBlock() {
        return balance.string(P + "glyph.lit_block").orElse("minecraft:sea_lantern");
    }

    public String gateBlock() {
        return balance.string(P + "gate_block").orElse("minecraft:iron_bars");
    }

    /** Mob health increase per extra member. */
    public double mobHpPerPlayer() {
        return balance.number(P + "mob.hp_per_player", 0.35);
    }

    /** Seconds between guardian waves after a wave is cleared. */
    public int waveGapSeconds() {
        return Math.max(0, balance.integer(P + "mob.wave_gap_seconds", 4));
    }
}
