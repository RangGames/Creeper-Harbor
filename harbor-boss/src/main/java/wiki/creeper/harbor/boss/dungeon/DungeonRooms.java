package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Drowned;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.PufferFish;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.content.DungeonDef.Objective;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedMarker;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.logic.DungeonMarker;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.boss.logic.DungeonMarker.MobType;
import wiki.creeper.harbor.boss.logic.GlyphSequence;

/**
 * Room objectives of a run: explore (reach the goal), glyphs (repeat the shown order), rings (swim
 * through the rings in order within the time), guardians (clear the waves), elite (defeat the ruin
 * warden) and treasure. Clearing a room opens its gate; the next room's objective starts when a
 * member swims into it. The last room ends with the treasure chest.
 */
final class DungeonRooms {

    private final DungeonManager mgr;

    DungeonRooms(DungeonManager mgr) {
        this.mgr = mgr;
    }

    private DungeonBalance b() {
        return mgr.balance();
    }

    /** Starts the objective of the run's current room. */
    void begin(DungeonRun run) {
        run.resetObjective();
        run.roomCleared = false;
        PlacedRoom room = run.current();
        DungeonDef.Room def = room.def();
        mgr.title(run, def.name(), "dungeon.objective." + def.objective().key());
        switch (def.objective()) {
            case GLYPHS -> {
                List<Integer> numbers = new ArrayList<>();
                for (PlacedMarker m : room.markers()) {
                    if (m.marker().kind() == Kind.GLYPH) {
                        numbers.add(m.marker().index());
                        run.glyphAt.put(m.at(), m.marker().index());
                    }
                }
                if (numbers.isEmpty()) {
                    done(run);
                    return;
                }
                int length = DungeonVariations.glyphLength(run, numbers.size());
                run.glyphs =
                        new GlyphSequence(
                                wiki.creeper.harbor.boss.logic.DungeonPlan.glyphOrder(
                                        numbers,
                                        length,
                                        run.seed ^ (run.room * 0x9E3779B97F4A7C15L)));
                run.retryIn = 2;
            }
            case GUARDIANS -> {
                run.wave = 0;
                run.waveGap = 2;
                // Variation: 40% of runs face one more wave
                run.waveTotal = def.waves() + (run.random.nextDouble() < 0.4 ? 1 : 0);
            }
            case RINGS -> DungeonVariations.ringPlan(run, room);
            case ELITE -> {
                run.eliteScale = 1 + run.random.nextDouble() * 0.25;
                startElite(run, room);
            }
            case BOSS -> mgr.bosses.start(run);
            case TREASURE -> done(run);
            default -> {
                // explore and rings are checked by fast()
            }
        }
    }

    /** Once per second. */
    void second(DungeonRun run) {
        if (run.roomCleared) {
            return;
        }
        PlacedRoom room = run.current();
        Objective objective = room.def().objective();
        switch (objective) {
            case GLYPHS -> {
                if (run.retryIn > 0 && --run.retryIn == 0) {
                    show(run);
                }
            }
            case RINGS -> {
                if (run.ringNext > 0 && run.ringTimer > 0 && --run.ringTimer == 0) {
                    run.ringNext = 0;
                    mgr.broadcast(run, "dungeon.rings.timeout");
                }
            }
            case GUARDIANS -> {
                run.mobs.removeIf(u -> !alive(run, u));
                if (!run.mobs.isEmpty()) {
                    return;
                }
                if (run.wave >= run.waveTotal) {
                    done(run);
                } else if (run.waveGap > 0) {
                    run.waveGap--;
                } else {
                    run.wave++;
                    spawnWave(run, room);
                    mgr.broadcast(
                            run,
                            "dungeon.guardians.wave",
                            Placeholder.unparsed("wave", String.valueOf(run.wave)),
                            Placeholder.unparsed("waves", String.valueOf(run.waveTotal)));
                    run.waveGap = b().waveGapSeconds();
                }
            }
            case ELITE -> {
                UUID elite = run.elite;
                if (elite == null || !alive(run, elite)) {
                    clearMobs(run);
                    mgr.broadcast(run, "dungeon.elite.defeated");
                    done(run);
                    return;
                }
                DungeonDef.Elite e = room.def().elite();
                if (e != null && e.addInterval() > 0 && run.adds < e.maxAdds()) {
                    if (++run.addTimer >= e.addInterval()) {
                        run.addTimer = 0;
                        List<Location> spots = room.all(Kind.MOB);
                        if (!spots.isEmpty()) {
                            run.adds++;
                            spawn(
                                    run,
                                    MobType.GUARDIAN,
                                    spots.get(run.random.nextInt(spots.size())),
                                    false);
                            mgr.broadcast(run, "dungeon.elite.adds");
                        }
                    }
                }
            }
            default -> {
                // explore, rings: fast()
            }
        }
    }

    /** Every 5 ticks: goal and ring checks, ring guide particles, moving on to the next room. */
    void fast(DungeonRun run) {
        List<Player> players = run.players();
        if (run.roomCleared) {
            if (!run.lastRoom() && run.rooms.size() > run.room + 1) {
                PlacedRoom next = run.rooms.get(run.room + 1);
                for (Player p : players) {
                    if (next.box().contains(BossItems.loc(p).toVector())) {
                        run.room++;
                        mgr.roomEntered(run);
                        begin(run);
                        return;
                    }
                }
            }
            return;
        }
        PlacedRoom room = run.current();
        switch (room.def().objective()) {
            case EXPLORE -> {
                Optional<PlacedMarker> goal = room.first(Kind.GOAL);
                Location target =
                        goal.map(m -> center(m.at()))
                                .orElse(
                                        center(
                                                room.origin()
                                                        .clone()
                                                        .add(
                                                                room.size().getBlockX() - 3,
                                                                3,
                                                                Math.floorDiv(
                                                                        room.size().getBlockZ(),
                                                                        2))));
                run.world.spawnParticle(Particle.GLOW, target, 4, 0.6, 0.6, 0.6, 0);
                if (near(players, target, b().goalRadius())) {
                    done(run);
                }
            }
            case RINGS -> rings(run, room, players);
            default -> {
                // second()
            }
        }
    }

    private void rings(DungeonRun run, PlacedRoom room, List<Player> players) {
        List<PlacedMarker> rings = new ArrayList<>();
        for (PlacedMarker m : room.markers()) {
            if (m.marker().kind() == Kind.RING) {
                rings.add(m);
            }
        }
        rings.sort(
                (a, c) ->
                        Integer.compare(
                                DungeonVariations.orderOf(run, a.marker().index()),
                                DungeonVariations.orderOf(run, c.marker().index())));
        if (rings.isEmpty() || run.ringNext >= rings.size()) {
            done(run);
            return;
        }
        Location target = center(rings.get(run.ringNext).at());
        mgr.tracker.guide(run, target, players);
        run.world.spawnParticle(Particle.BUBBLE_POP, target, 10, 1.2, 1.2, 1.2, 0.02);
        run.world.spawnParticle(Particle.GLOW, target, 3, 0.4, 0.4, 0.4, 0);
        if (!near(players, target, b().ringRadius())) {
            return;
        }
        if (run.ringNext == 0) {
            run.ringTimer = run.ringSeconds;
            mgr.broadcast(
                    run,
                    "dungeon.rings.start",
                    Placeholder.unparsed("seconds", String.valueOf(run.ringSeconds)));
        }
        run.ringNext++;
        run.world.playSound(target, Sound.BLOCK_CONDUIT_ACTIVATE, SoundCategory.PLAYERS, 1f, 1.4f);
        if (run.ringNext >= rings.size()) {
            done(run);
        } else {
            mgr.actionbar(
                    run,
                    "dungeon.rings.passed",
                    Placeholder.unparsed("count", String.valueOf(run.ringNext)),
                    Placeholder.unparsed("total", String.valueOf(rings.size())));
        }
    }

    // ------------------------------------------------------------------ Glyphs

    /** Plays the glyph order: each glyph lights up in turn. */
    private void show(DungeonRun run) {
        GlyphSequence seq = run.glyphs;
        if (seq == null) {
            return;
        }
        seq.reset();
        setAllGlyphs(run, false);
        run.showing = true;
        int token = ++run.showToken;
        int reveal = b().glyphRevealTicks();
        int step = reveal + b().glyphGapTicks();
        mgr.broadcast(run, "dungeon.glyphs.watch");
        List<Integer> order = seq.order();
        for (int i = 0; i < order.size(); i++) {
            int glyph = order.get(i);
            long at = 20L + (long) i * step;
            mgr.later(
                    at,
                    () -> {
                        if (run.showToken == token) {
                            setGlyph(run, glyph, true);
                            playGlyph(run, glyph, 0.8f + 0.15f * glyph);
                        }
                    });
            mgr.later(
                    at + reveal,
                    () -> {
                        if (run.showToken == token) {
                            setGlyph(run, glyph, false);
                        }
                    });
        }
        mgr.later(
                20L + (long) order.size() * step,
                () -> {
                    if (run.showToken == token) {
                        run.showing = false;
                        mgr.broadcast(run, "dungeon.glyphs.your_turn");
                    }
                });
    }

    /**
     * A member pressed a block; returns true if it was a glyph of the active room (the click is
     * consumed).
     */
    boolean press(DungeonRun run, Player player, Location block) {
        Integer glyph = run.glyphAt.get(block);
        GlyphSequence seq = run.glyphs;
        if (glyph == null || seq == null || run.roomCleared) {
            return false;
        }
        if (run.showing || run.retryIn > 0) {
            mgr.messages().send(player, "dungeon.glyphs.wait");
            return true;
        }
        boolean wasLit = seq.lit(glyph);
        switch (seq.press(glyph)) {
            case CORRECT -> {
                playGlyph(run, glyph, 0.8f + 0.15f * glyph);
                if (wasLit) {
                    // A repeated glyph is already lit: blink it so the press is visible
                    setGlyph(run, glyph, false);
                    mgr.later(
                            4L,
                            () -> {
                                if (run.glyphs == seq && seq.lit(glyph)) {
                                    setGlyph(run, glyph, true);
                                }
                            });
                } else {
                    setGlyph(run, glyph, true);
                }
            }
            case SOLVED -> {
                setGlyph(run, glyph, true);
                playGlyph(run, glyph, 2.0f);
                done(run);
            }
            case WRONG -> {
                setAllGlyphs(run, false);
                run.world.playSound(
                        block, Sound.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 1f, 0.7f);
                mgr.penalty(
                        run,
                        player,
                        b().glyphPenaltyOxygen() * (run.affix("brittle_glyphs") ? 1.5 : 1));
                mgr.broadcast(
                        run,
                        "dungeon.glyphs.wrong",
                        Placeholder.unparsed("player", player.getName()));
                run.retryIn = b().glyphRetrySeconds();
            }
            case REPEAT -> {
                // already lit
            }
        }
        return true;
    }

    private void setAllGlyphs(DungeonRun run, boolean lit) {
        for (Location at : run.glyphAt.keySet()) {
            at.getBlock().setType(glyphBlock(lit), false);
        }
    }

    private void setGlyph(DungeonRun run, int glyph, boolean lit) {
        run.glyphAt.forEach(
                (at, n) -> {
                    if (n == glyph) {
                        at.getBlock().setType(glyphBlock(lit), false);
                    }
                });
    }

    private Material glyphBlock(boolean lit) {
        return lit
                ? DungeonWorld.material(b().glyphLitBlock(), Material.SEA_LANTERN)
                : DungeonWorld.material(b().glyphIdleBlock(), Material.CHISELED_STONE_BRICKS);
    }

    private void playGlyph(DungeonRun run, int glyph, float pitch) {
        run.glyphAt.forEach(
                (at, n) -> {
                    if (n == glyph) {
                        run.world.playSound(
                                center(at),
                                Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                                SoundCategory.PLAYERS,
                                1.5f,
                                pitch);
                    }
                });
    }

    // ------------------------------------------------------------------ Mobs

    private void spawnWave(DungeonRun run, PlacedRoom room) {
        for (PlacedMarker m : room.markers()) {
            if (m.marker().kind() == Kind.MOB) {
                spawn(run, DungeonVariations.waveMob(run, m.marker().mobType()), m.at(), false);
            }
        }
    }

    private void startElite(DungeonRun run, PlacedRoom room) {
        Optional<PlacedMarker> marker = room.first(Kind.ELITE);
        Location at =
                marker.map(PlacedMarker::at)
                        .orElse(
                                room.origin()
                                        .clone()
                                        .add(
                                                room.size().getBlockX() / 2.0,
                                                room.size().getBlockY() / 2.0,
                                                room.size().getBlockZ() / 2.0));
        MobType type = marker.map(m -> m.marker().mobType()).orElse(MobType.ELDER_GUARDIAN);
        LivingEntity elite = spawn(run, type, at, true);
        run.elite = elite.getUniqueId();
        spawnWave(run, room);
        mgr.bossbar(run, elite);
    }

    /** Spawns a dungeon mob (tagged with the run, health scaled by party size). */
    LivingEntity spawn(DungeonRun run, MobType type, Location block, boolean elite) {
        Location at = center(block);
        Class<? extends LivingEntity> cls =
                switch (type) {
                    case GUARDIAN -> Guardian.class;
                    case ELDER_GUARDIAN -> ElderGuardian.class;
                    case DROWNED -> Drowned.class;
                    case PUFFERFISH -> PufferFish.class;
                };
        int extra = Math.max(0, run.members.size() - 1);
        DungeonDef.Elite e = run.current().def().elite();
        LivingEntity mob =
                run.world.spawn(
                        at,
                        cls,
                        m -> {
                            m.getPersistentDataContainer()
                                    .set(
                                            DungeonManager.RUN_KEY,
                                            PersistentDataType.STRING,
                                            run.id.toString());
                            m.setPersistent(true);
                            m.customName(
                                    mgr.messages()
                                            .get(
                                                    elite
                                                            ? "dungeon.mob.elite"
                                                            : "dungeon.mob." + type.key()));
                            m.setCustomNameVisible(elite);
                            AttributeInstance hp = m.getAttribute(Attribute.MAX_HEALTH);
                            if (hp != null) {
                                double base = elite && e != null ? e.hp() : hp.getBaseValue();
                                double per =
                                        elite && e != null ? e.perPlayer() : b().mobHpPerPlayer();
                                double scale =
                                        (run.affix("armored") ? 1.4 : 1)
                                                * (elite ? run.eliteScale : 1);
                                hp.setBaseValue(Math.min(2048, base * (1 + per * extra) * scale));
                                m.setHealth(hp.getValue());
                            }
                            if (m instanceof Drowned d && d.getEquipment() != null) {
                                d.getEquipment().clear();
                            }
                        });
        run.mobs.add(mob.getUniqueId());
        run.mobHome.put(mob.getUniqueId(), at.clone());
        List<Player> players = run.players();
        if (mob instanceof Mob ai && !players.isEmpty()) {
            ai.setTarget(players.get(run.random.nextInt(players.size())));
        }
        return mob;
    }

    private static boolean alive(DungeonRun run, UUID uuid) {
        Entity e = run.world.getEntity(uuid);
        return e != null && e.isValid() && !e.isDead();
    }

    void clearMobs(DungeonRun run) {
        for (UUID u : run.mobs) {
            Entity e = run.world.getEntity(u);
            if (e != null) {
                e.remove();
            }
        }
        run.mobs.clear();
    }

    // ------------------------------------------------------------------ Clear

    /** The active room's objective is done: open the gate, or place the treasure chest. */
    void done(DungeonRun run) {
        if (run.roomCleared) {
            return;
        }
        run.roomCleared = true;
        run.roomsCleared++;
        PlacedRoom room = run.current();
        if (run.lastRoom()) {
            placeChest(run, room);
            run.chestBonus = 0;
            mgr.broadcast(run, "dungeon.room.treasure");
            return;
        }
        if (room.def().objective().endsWithChest()) {
            // Bonus room in the middle: its chest adds to the clear reward (DungeonPaths)
            placeChest(run, room);
            run.chestBonus = room.def().bonus();
            mgr.broadcast(run, "dungeon.room.bonus_chest");
        }
        if (mgr.paths.afterClear(run)) {
            return; // the gate opens once the party picks the next room
        }
        openGate(run, room);
    }

    /** Opens the room's gates toward the next room. */
    void openGate(DungeonRun run, PlacedRoom room) {
        for (Location gate : room.all(Kind.GATE)) {
            gate.getBlock().setType(Material.WATER, false);
        }
        Location door =
                room.origin()
                        .clone()
                        .add(room.size().getBlockX() - 1, 3, room.size().getBlockZ() / 2.0);
        run.world.playSound(door, Sound.BLOCK_IRON_DOOR_OPEN, SoundCategory.BLOCKS, 2f, 0.6f);
        run.world.spawnParticle(Particle.BUBBLE_COLUMN_UP, door, 40, 0.6, 1.5, 1.2, 0.1);
        mgr.broadcast(run, "dungeon.room.cleared", Placeholder.parsed("room", room.def().name()));
    }

    void placeChest(DungeonRun run, PlacedRoom room) {
        Optional<PlacedMarker> marker = room.first(Kind.CHEST);
        Location at =
                marker.map(PlacedMarker::at)
                        .orElse(room.spawn().getBlock().getLocation().add(2, 0, 0));
        BlockFace facing = BlockFace.WEST;
        if (marker.isPresent()) {
            try {
                facing =
                        BlockFace.valueOf(
                                marker.get().marker().arg().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                // keep west
            }
        }
        Chest data = (Chest) Material.CHEST.createBlockData();
        if (facing == BlockFace.NORTH
                || facing == BlockFace.SOUTH
                || facing == BlockFace.EAST
                || facing == BlockFace.WEST) {
            data.setFacing(facing);
        }
        data.setWaterlogged(true);
        at.getBlock().setBlockData(data, false);
        run.chest = at.getBlock().getLocation();
        run.world.spawnParticle(Particle.GLOW, center(at), 30, 0.6, 0.6, 0.6, 0);
        run.world.playSound(at, Sound.BLOCK_CONDUIT_ACTIVATE, SoundCategory.BLOCKS, 2f, 1f);
    }

    // ------------------------------------------------------------------ Helpers

    static Location center(Location block) {
        return block.getBlock().getLocation().add(0.5, 0.5, 0.5);
    }

    private static boolean near(List<Player> players, Location target, double radius) {
        double r2 = radius * radius;
        for (Player p : players) {
            if (p.getWorld().equals(target.getWorld())
                    && BossItems.loc(p).add(0, 0.9, 0).distanceSquared(target) <= r2) {
                return true;
            }
        }
        return false;
    }

    /** Marker list of the room for a kind (debug, tests). */
    static List<DungeonMarker> markers(PlacedRoom room, Kind kind) {
        List<DungeonMarker> out = new ArrayList<>();
        for (PlacedMarker m : room.markers()) {
            if (m.marker().kind() == kind) {
                out.add(m.marker());
            }
        }
        return out;
    }
}
