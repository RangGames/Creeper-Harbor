package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;

/**
 * What the party always sees during a run (proposed, WoW-style objective tracker): a boss bar with
 * the room number, the current goal with its count (glyph presses, rings, waves and enemies left),
 * the time and the shared lives, filling up as the run advances. It also keeps the room's enemies
 * findable: the last three glow through walls and an enemy that left its room is put back where it
 * spawned. Ring courses get a guide line from each member to the next ring. Main thread only.
 */
final class DungeonTracker {

    /** Enemies left at which the rest glow (findable through walls). */
    private static final int GLOW_AT = 3;

    private final DungeonManager mgr;
    private final Map<UUID, BossBar> bars = new HashMap<>();

    DungeonTracker(DungeonManager mgr) {
        this.mgr = mgr;
    }

    // ------------------------------------------------------------------ bar

    private BossBar bar(DungeonRun run) {
        return bars.computeIfAbsent(
                run.id,
                id ->
                        BossBar.bossBar(
                                Component.empty(),
                                0f,
                                BossBar.Color.BLUE,
                                BossBar.Overlay.PROGRESS));
    }

    void show(DungeonRun run, Player p) {
        update(run);
        p.showBossBar(bar(run));
    }

    void hide(DungeonRun run, Player p) {
        BossBar bar = bars.get(run.id);
        if (bar != null) {
            p.hideBossBar(bar);
        }
    }

    void close(DungeonRun run) {
        BossBar bar = bars.remove(run.id);
        if (bar == null) {
            return;
        }
        for (DungeonRun.Member m : run.members.values()) {
            Player p = org.bukkit.Bukkit.getPlayer(m.uuid);
            if (p != null) {
                p.hideBossBar(bar);
            }
        }
    }

    /** Once per second: bar text and fill, enemy upkeep. */
    void second(DungeonRun run) {
        if (run.state == DungeonRun.State.RUNNING) {
            police(run);
        }
        update(run);
    }

    void update(DungeonRun run) {
        BossBar bar = bar(run);
        var msg = mgr.messages();
        int total = Math.max(1, run.roomCount());
        double part = 0;
        Component goal;
        if (run.state == DungeonRun.State.STARTING) {
            goal =
                    msg.get(
                            "dungeon.tracker.goal.starting",
                            Placeholder.unparsed("seconds", String.valueOf(run.countdown)));
        } else if (run.choosing) {
            goal =
                    msg.get(
                            "dungeon.tracker.goal.branch",
                            Placeholder.unparsed("seconds", String.valueOf(run.chooseLeft)));
        } else if (run.roomCleared) {
            part = 1;
            goal =
                    msg.get(
                            run.chest != null
                                    ? "dungeon.tracker.goal.chest"
                                    : "dungeon.tracker.goal.next");
        } else {
            PlacedRoom room = run.current();
            switch (room.def().objective()) {
                case GLYPHS -> {
                    int len = run.glyphs == null ? 0 : run.glyphs.order().size();
                    int done = run.glyphs == null ? 0 : run.glyphs.progress();
                    part = len == 0 ? 0 : (double) done / len;
                    goal =
                            msg.get(
                                    run.showing
                                            ? "dungeon.tracker.goal.glyphs_watch"
                                            : "dungeon.tracker.goal.glyphs",
                                    Placeholder.unparsed("done", String.valueOf(done)),
                                    Placeholder.unparsed("total", String.valueOf(len)));
                }
                case RINGS -> {
                    int rings = run.ringOrder.size();
                    part = rings == 0 ? 0 : (double) run.ringNext / rings;
                    goal =
                            msg.get(
                                    run.ringNext == 0
                                            ? "dungeon.tracker.goal.rings_start"
                                            : "dungeon.tracker.goal.rings",
                                    Placeholder.unparsed("done", String.valueOf(run.ringNext)),
                                    Placeholder.unparsed("total", String.valueOf(rings)),
                                    Placeholder.unparsed("seconds", String.valueOf(run.ringTimer)));
                }
                case GUARDIANS -> {
                    int waves = Math.max(1, run.waveTotal);
                    part = (double) Math.max(0, run.wave - (run.mobs.isEmpty() ? 0 : 1)) / waves;
                    goal =
                            msg.get(
                                    "dungeon.tracker.goal.guardians",
                                    Placeholder.unparsed(
                                            "wave", String.valueOf(Math.max(1, run.wave))),
                                    Placeholder.unparsed("waves", String.valueOf(waves)),
                                    Placeholder.unparsed("left", String.valueOf(run.mobs.size())));
                }
                case ELITE ->
                        goal =
                                msg.get(
                                        "dungeon.tracker.goal.elite",
                                        Placeholder.unparsed(
                                                "left", String.valueOf(run.livingAdds())));
                case TREASURE -> goal = msg.get("dungeon.tracker.goal.chest");
                case BOSS -> {
                    var fight =
                            run.encounter == null
                                    ? Optional.<wiki.creeper.harbor.boss.encounter.Encounter>empty()
                                    : mgr.encounters.encounter(run.encounter);
                    if (fight.isPresent()) {
                        var info = fight.get().info();
                        part = 1 - info.hpRatio();
                        goal =
                                msg.get(
                                        info.state().fighting()
                                                ? "dungeon.tracker.goal.boss"
                                                : "dungeon.tracker.goal.boss_ready",
                                        Placeholder.unparsed(
                                                "hp",
                                                String.valueOf(Math.round(info.hpRatio() * 100))),
                                        Placeholder.unparsed("hull", String.valueOf(info.hull())),
                                        Placeholder.unparsed(
                                                "hull_max", String.valueOf(info.hullMax())));
                    } else {
                        goal =
                                msg.get(
                                        run.waitingForRod()
                                                ? "dungeon.tracker.goal.rod_wait"
                                                : "dungeon.tracker.goal.boss_reset",
                                        Placeholder.unparsed(
                                                "seconds", String.valueOf(run.bossRetry)));
                    }
                }
                default -> goal = msg.get("dungeon.tracker.goal.explore");
            }
        }
        bar.name(
                msg.get(
                        "dungeon.tracker.title",
                        Placeholder.component(
                                "room",
                                MiniMessage.miniMessage().deserialize(run.current().def().name())),
                        Placeholder.unparsed("n", String.valueOf(run.room + 1)),
                        Placeholder.unparsed("total", String.valueOf(total)),
                        Placeholder.component("goal", goal),
                        Placeholder.unparsed("time", DungeonManager.clock(run.timeLeft)),
                        Placeholder.unparsed("lives", String.valueOf(run.lives))));
        double progress = (run.room + Math.min(1, Math.max(0, part))) / total;
        bar.progress((float) Math.max(0, Math.min(1, progress)));
        bar.color(
                run.timeLeft <= 120
                        ? BossBar.Color.RED
                        : run.choosing ? BossBar.Color.YELLOW : BossBar.Color.BLUE);
    }

    // ------------------------------------------------------------------ enemies

    /**
     * Keeps the room's enemies findable: one that left the room goes back to where it spawned, and
     * the last few glow.
     */
    private void police(DungeonRun run) {
        if (run.mobs.isEmpty()) {
            return;
        }
        PlacedRoom room = run.current();
        List<LivingEntity> alive = new ArrayList<>();
        for (UUID u : run.mobs) {
            Entity e = run.world.getEntity(u);
            if (e instanceof LivingEntity le && le.isValid() && !le.isDead()) {
                alive.add(le);
            }
        }
        boolean glow = alive.size() <= GLOW_AT;
        for (LivingEntity le : alive) {
            Location at = BossItems.loc(le);
            if (!room.box().clone().expand(-0.5).contains(at.toVector())) {
                Location home = run.mobHome.get(le.getUniqueId());
                if (home != null) {
                    var _ = le.teleportAsync(home);
                }
            }
            if (le.isGlowing() != glow) {
                le.setGlowing(glow);
            }
        }
    }

    // ------------------------------------------------------------------ rings

    /** A short dotted line from each member toward the next ring (only that member sees it). */
    void guide(DungeonRun run, Location target, List<Player> players) {
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(0x7f, 0xf0, 0xff), 0.9f);
        for (Player p : players) {
            Location from = BossItems.loc(p).add(0, 1.0, 0);
            Vector dir = target.toVector().subtract(from.toVector());
            double len = dir.length();
            if (len < 2.5) {
                continue;
            }
            dir.multiply(1 / len);
            for (double d = 1.5; d < Math.min(len, 10); d += 0.8) {
                p.spawnParticle(Particle.DUST, from.clone().add(dir.clone().multiply(d)), 1, dust);
            }
        }
    }

    /** Ring markers of a room in the run's ring order. */
    static List<Location> rings(DungeonRun run, PlacedRoom room) {
        List<Location> out = new ArrayList<>();
        for (int n : run.ringOrder) {
            for (DungeonWorld.PlacedMarker m : room.markers()) {
                if (m.marker().kind() == Kind.RING && m.marker().index() == n) {
                    out.add(m.at());
                }
            }
        }
        return out;
    }
}
