package wiki.creeper.harbor.world.content;

import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.RegionId;

/**
 * The world section of balance.yml (docs 20 8.4). Missing values fall back to the documented value
 * or a proposed value (environment debuffs and ship upgrade effects are not in the docs, so all of
 * them are proposed values, docs 20 8.8).
 */
public record WorldBalance(Balance b) {

    // ---------------------------------------------------------------- regions
    /** Saved as a safe position only when at least this far from the boundary (blocks). */
    public double safeDistance() {
        return b.number("world.region.safe_distance", 3);
    }

    public double pushSpeed() {
        return b.number("world.region.push_speed", 0.6);
    }

    public int dialogCooldownSeconds() {
        return b.integer("world.region.dialog_cooldown_s", 30);
    }

    public String worldAlias(String world) {
        return b.string("world_alias." + world).orElse(world);
    }

    // ---------------------------------------------------------------- chart
    /** Completion of reward step n (1–4) (25 · 50 · 75 · 95%). */
    public double chartStep(int step) {
        double fallback =
                switch (step) {
                    case 1 -> 0.25;
                    case 2 -> 0.50;
                    case 3 -> 0.75;
                    default -> 0.95;
                };
        return b.number("world.chart.steps." + step, fallback);
    }

    public int chartSteps() {
        return b.integer("world.chart.step_count", 4);
    }

    /** Step gold = regional hourly gold × this value (proposed value 25%). */
    public double chartStepGoldRatio() {
        return b.number("world.chart.step_gold_ratio", 0.25);
    }

    /** Sea scales for completion (last step) ('7. balance design' chapter 7: 2 per region). */
    public int chartCompleteMulbineul() {
        return b.integer("world.chart.complete_mulbineul", 2);
    }

    // ---------------------------------------------------------------- treasure maps
    public double treasureFuzz() {
        return b.number("world.treasure.fuzz", 48);
    }

    public double treasureExactWithin() {
        return b.number("world.treasure.exact_within", 64);
    }

    public double treasureClaimRadius() {
        return b.number("world.treasure.claim_radius", 3);
    }

    public int treasureDigTicks() {
        return (int) Math.round(b.number("world.treasure.dig_seconds", 3) * 20);
    }

    // ---------------------------------------------------------------- ships
    public double summonWaterRadius() {
        return b.number("world.ship.summon_water_radius", 10);
    }

    public int summonCooldownSeconds() {
        return b.integer("world.ship.summon_cooldown_s", 10);
    }

    /** Cost ratio of upgrade step n (10 · 20 · 30% of the ship price). */
    public double upgradeCost(int level) {
        double fallback =
                switch (level) {
                    case 1 -> 0.10;
                    case 2 -> 0.20;
                    default -> 0.30;
                };
        return b.number("world.ship.upgrade_cost." + level, fallback);
    }

    /** Repair cost ratio (same economy.repair value as Economy: 3%, 10% at durability 0). */
    public double repairRate(boolean wrecked) {
        return wrecked
                ? b.number("economy.repair.broken_rate", 0.10)
                : b.number("economy.repair.rate", 0.03);
    }

    public double repairKitRatio() {
        return b.number("world.ship.repair_kit_ratio", 0.30);
    }

    public int repairKitTicks() {
        return (int) Math.round(b.number("world.ship.repair_kit_seconds", 5) * 20);
    }

    public int iceRestoreSeconds() {
        return b.integer("world.ship.ice_restore_s", 60);
    }

    /**
     * Vanilla boat acceleration (per tick on water). The speed modifier adds this value ×
     * (multiplier − 1) forward (Phase 1 verification item).
     */
    public double boatAcceleration() {
        return b.number("world.ship.vanilla_accel", 0.04);
    }

    public String starterShip() {
        return b.string("world.ship.starter").orElse("harbor:ship/rowboat");
    }

    /**
     * Sailing presentation (Harbor-World ShipFx, all proposed values): wake rows, the sailing gauge
     * and the decoration's motion.
     *
     * @param wakePeriod ticks per wake piece (a new piece also starts on a sharp turn)
     * @param wakeTicks how long the water keeps the foam
     * @param wakeMinSpeed slowest speed (blocks/tick) that leaves a wake
     * @param wakeView viewers within this many blocks see the wake
     * @param wakeRoom only add a piece while the viewer's effect table has this many free rows
     * @param wakeColor foam color
     * @param topSpeed vanilla boat top speed on water (blocks/tick), the gauge's full scale × ship
     *     speed
     * @param pitch bow lift at top speed (degrees)
     * @param turnTicks client interpolation of the decoration's heading (ticks)
     * @param turnLead the heading is sent this many ticks of turning ahead (keeps up with the
     *     driver's client, which turns the boat at once)
     * @param waterline height of the hull models' waterline in rig space (blocks); the rig is
     *     lifted so it sits on the measured water surface
     * @param hideBoat hide the vanilla boat under a decorated hull (bamboo raft, transparent in the
     *     Harbor pack)
     */
    public record ShipFx(
            int wakePeriod,
            int wakeTicks,
            double wakeMinSpeed,
            double wakeView,
            int wakeRoom,
            int wakeColor,
            double topSpeed,
            double pitch,
            int turnTicks,
            double turnLead,
            double waterline,
            boolean hideBoat) {}

    public ShipFx shipFx() {
        String color = b.string("world.ship.fx.wake_color").orElse("#eaf6ff");
        int rgb;
        try {
            rgb = Integer.parseInt(color.replace("#", ""), 16);
        } catch (NumberFormatException e) {
            rgb = 0xEAF6FF;
        }
        return new ShipFx(
                Math.clamp(b.integer("world.ship.fx.wake_period", 6), 2, 40),
                Math.clamp(b.integer("world.ship.fx.wake_ticks", 44), 10, 400),
                b.number("world.ship.fx.wake_min_speed", 0.06),
                b.number("world.ship.fx.wake_view", 48),
                Math.clamp(b.integer("world.ship.fx.wake_room", 2), 1, 16),
                rgb,
                b.number("world.ship.fx.top_speed", 0.36),
                b.number("world.ship.fx.pitch", 2.5),
                Math.clamp(b.integer("world.ship.fx.turn_ticks", 2), 1, 10),
                b.number("world.ship.fx.turn_lead", 2.0),
                b.number("world.ship.fx.waterline", -0.24),
                b.integer("world.ship.fx.hide_boat", 1) != 0);
    }

    // ---------------------------------------------------------------- environment
    public double coldOutdoor() {
        return b.number("world.env.cold.outdoor", 1);
    }

    public double coldWater() {
        return b.number("world.env.cold.water", 3);
    }

    public double coldWarm() {
        return b.number("world.env.cold.warm", -2);
    }

    public int coldHeatRadius() {
        return b.integer("world.env.cold.heat_radius", 4);
    }

    public double coldSlowAt() {
        return b.number("world.env.cold.slow_at", 60);
    }

    public double coldMax() {
        return b.number("world.env.cold.max", 100);
    }

    public double coldDamage() {
        return b.number("world.env.cold.damage", 1);
    }

    public int coldDamageIntervalSeconds() {
        return b.integer("world.env.cold.damage_interval_s", 3);
    }

    public double oxygenMax() {
        return b.number("world.env.oxygen.max_s", 120);
    }

    public double oxygenNoHelmetMult() {
        return b.number("world.env.oxygen.no_helmet_mult", 2);
    }

    public double oxygenNautilusMult() {
        return b.number("world.env.oxygen.nautilus_mult", 0.5);
    }

    public double oxygenRecover() {
        return b.number("world.env.oxygen.recover", 5);
    }

    public double oxygenWarnRatio() {
        return b.number("world.env.oxygen.warn_ratio", 0.2);
    }

    public double oxygenDamage() {
        return b.number("world.env.oxygen.damage", 2);
    }

    public double airPocketRadius() {
        return b.number("world.env.oxygen.pocket_radius", 3);
    }

    public double heatBootsMult() {
        return b.number("world.env.heat.boots_mult", 0.5);
    }

    // ---------------------------------------------------------------- fish schools
    public double spotRadius() {
        return b.number("world.spot.radius", 6);
    }

    public int spotMoveMinSeconds() {
        return b.integer("world.spot.move_min_s", 900);
    }

    public int spotMoveMaxSeconds() {
        return b.integer("world.spot.move_max_s", 1800);
    }

    public double spotParticleRadius() {
        return b.number("world.spot.particle_radius", 32);
    }

    /** Bite wait multiplier when casting into a fish school (−20%, proposed value). */
    public double spotBiteWait() {
        return b.number("world.spot.bite_wait", 0.8);
    }

    /** Rare weight bonus in a fish school (+10%, proposed value). */
    public double spotRareWeight() {
        return b.number("world.spot.rare_weight", 0.10);
    }

    public int spotModifierSeconds() {
        return b.integer("world.spot.modifier_s", 45);
    }

    public double spotRadarRadius() {
        return b.number("world.spot.radar_radius", 64);
    }

    // ---------------------------------------------------------------- rides
    public int airshipIntervalSeconds() {
        return b.integer("world.airship.interval_s", 60);
    }

    public int airshipCapacity() {
        return b.integer("world.airship.capacity", 4);
    }

    /** Flight speed (blocks/tick). */
    public double airshipSpeed() {
        return b.number("world.airship.speed", 1.2);
    }

    /** Proposed minimum for both crossings of the ridge south of the harbor. */
    public double airshipAltitude(RegionId from, RegionId to) {
        return airshipAltitude(from, to, "");
    }

    public double airshipAltitude(RegionId from, RegionId to, String departure) {
        RegionId harbor = RegionId.parse("region/harbor");
        RegionId coral = RegionId.parse("region/coral_isles");
        RegionId fjord = RegionId.parse("region/frost_fjord");
        if ((from.equals(coral) && to.equals(fjord))
                || (to.equals(coral) && (from.equals(fjord) || departure.equals("npc/aircrew")))) {
            return Math.max(airshipAltitude(), b.number("world.airship.coral_ridge_altitude", 145));
        }
        if ((from.equals(harbor) && to.equals(coral))
                || (from.equals(coral) && to.equals(harbor))) {
            return Math.max(
                    airshipAltitude(), b.number("world.airship.harbor_coral_altitude", 130));
        }
        return airshipAltitude();
    }

    public double airshipAltitude() {
        return b.number("world.airship.altitude", 110);
    }

    public double airshipBoardRadius() {
        return b.number("world.airship.board_radius", 6);
    }

    public int nautilusReturnSeconds() {
        return b.integer("world.nautilus.return_after_s", 30);
    }

    // ---------------------------------------------------------------- housing
    public String housingWorld() {
        return b.string("world.housing.world").orElse("harbor_islands");
    }

    /** Plot cell (32 max size + 8 road, proposed value). */
    public int housingCell() {
        return b.integer("world.housing.cell", 512);
    }

    public int housingBaseSize() {
        return b.integer("world.housing.base_size", 32);
    }

    public int housingLargeSize() {
        return b.integer("world.housing.large_size", 128);
    }

    /**
     * Large plot when the best cross-season reputation tier is at least this (member of the harbor
     * = 4).
     */
    public int housingLargeTier() {
        return b.integer("world.housing.large_tier", 4);
    }

    public int housingFloorY() {
        return b.integer("world.housing.floor_y", 64);
    }

    public int housingEntityLimit() {
        return b.integer("world.housing.entity_limit", 30);
    }

    public int housingRedstoneLimit() {
        return b.integer("world.housing.redstone_limit", 20);
    }

    public int housingAnchorLimit() {
        return b.integer("world.housing.anchor_limit", 12);
    }

    // ---------------------------------------------------------------- misc
    public int occupancyPublishSeconds() {
        return b.integer("world.occupancy.publish_s", 60);
    }

    public int occupancyStaleSeconds() {
        return b.integer("world.occupancy.stale_s", 180);
    }

    public int eventCheckSeconds() {
        return b.integer("world.event.check_s", 60);
    }

    // ---------------------------------------------------------------- tools (proposed values)
    /** Return conch destination region. */
    public String conchRegion() {
        return b.string("world.tools.conch_region").orElse("region/harbor");
    }

    public int conchCooldownSeconds() {
        return b.integer("world.tools.conch_cooldown_s", 300);
    }

    public int compassSeconds() {
        return b.integer("world.tools.compass_seconds", 60);
    }

    public int compassCooldownSeconds() {
        return b.integer("world.tools.compass_cooldown_s", 5);
    }

    public String compassColor() {
        return b.string("world.tools.compass_color").orElse("#7fd4ff");
    }

    public int telescopeCooldownSeconds() {
        return b.integer("world.tools.telescope_cooldown_s", 3);
    }

    public int telescopeBossStaleSeconds() {
        return b.integer("world.tools.telescope_boss_stale_s", 10);
    }
}
