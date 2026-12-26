package wiki.creeper.harbor.boss.dungeon;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Drowned;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.PufferFish;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.content.DungeonDef.Objective;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedMarker;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.boss.logic.DungeonMarker.MobType;

/** Guardian waves, elite reinforcements and the lifetime of objective mobs. */
final class DungeonMobs {
    private final DungeonManager mgr;

    DungeonMobs(DungeonManager mgr) {
        this.mgr = mgr;
    }

    void begin(DungeonRun run, PlacedRoom room) {
        DungeonDef.Room def = room.def();
        switch (def.objective()) {
            case GUARDIANS -> {
                if (room.first(Kind.MOB).isEmpty()) {
                    mgr.abortRoom(run);
                    return;
                }
                run.wave = 0;
                run.waveGap = 2;
                // Variation: 40% of runs face one more wave
                run.waveTotal = def.waves() + (run.random.nextDouble() < 0.4 ? 1 : 0);
            }
            case ELITE -> {
                run.eliteScale = 1 + run.random.nextDouble() * 0.25;
                startElite(run, room);
            }
            default -> throw new IllegalArgumentException(def.objective().name());
        }
    }

    void second(DungeonRun run, PlacedRoom room) {
        Objective objective = room.def().objective();
        // Only confirmed deaths remove objective mobs. A failed spawn or purge is not a clear.
        if (run.mobs.stream().anyMatch(uuid -> !alive(run, uuid))) {
            mgr.abortRoom(run);
            return;
        }
        switch (objective) {
            case GUARDIANS -> {
                if (!run.mobs.isEmpty()) {
                    return;
                }
                if (run.wave >= run.waveTotal) {
                    mgr.rooms.done(run);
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
                    run.waveGap = mgr.balance().waveGapSeconds();
                }
            }
            case ELITE -> {
                UUID elite = run.elite;
                if (elite != null && !run.mobs.contains(elite)) {
                    clearMobs(run);
                    mgr.broadcast(run, "dungeon.elite.defeated");
                    mgr.rooms.done(run);
                    return;
                }
                DungeonDef.Elite e = room.def().elite();
                if (e != null && e.addInterval() > 0 && run.livingAdds() < e.maxAdds()) {
                    if (++run.addTimer >= e.addInterval()) {
                        run.addTimer = 0;
                        List<Location> spots = room.all(Kind.MOB);
                        if (!spots.isEmpty()) {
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
            default -> throw new IllegalArgumentException(objective.name());
        }
    }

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
    private LivingEntity spawn(DungeonRun run, MobType type, Location block, boolean elite) {
        Location at = DungeonRooms.center(block);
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
                            if (m instanceof Mob ai) {
                                ai.setPersistenceRequired(true);
                            }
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
                                        elite && e != null
                                                ? e.perPlayer()
                                                : mgr.balance().mobHpPerPlayer();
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
        List<Player> players =
                run.players().stream().filter(p -> DungeonAccess.participating(run, p)).toList();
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
        run.mobHome.clear();
    }
}
