package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import wiki.creeper.harbor.boss.logic.RaftHunt;
import wiki.creeper.harbor.boss.logic.RaftHunt.Step;

/** The visible prop, label and forgiving click volume travel together on the raft. */
final class RaftStations {
    private record Station(Interaction box, BlockDisplay prop, TextDisplay label) {}

    private final Encounter e;
    private final List<Station> stations = new ArrayList<>();
    private final List<Entity> parts = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();

    RaftStations(Encounter e) {
        this.e = e;
    }

    private final List<TextDisplay> rings = new ArrayList<>();

    void spawn() {
        add(0, -1, "drum", Material.LODESTONE);
        add(-3, -2, "idle", Material.BARREL);
        add(3, -2, "idle", Material.BARREL);
        add(0, 4, "repair", Material.CRAFTING_TABLE);
        for (double[] pos : new double[][] {{-3.2, 0}, {3.2, 0}, {0, -3.5}, {0, 3.5}, {0, 3}}) {
            var ring = attach(e.deckSpawn().add(pos[0], .55, pos[1]), TextDisplay.class);
            ring.setBillboard(Display.Billboard.CENTER);
            ring.setSeeThrough(true);
            rings.add(ring);
        }
        for (Player p : e.onlinePlayers()) show(p);
    }

    private void add(int x, int z, String label, Material material) {
        Location at = e.deckSpawn().add(x, 0, z);
        var box = attach(at, Interaction.class);
        box.setInteractionWidth(1.65f);
        box.setInteractionHeight(1.7f);
        box.setResponsive(true);
        e.mgr.bindClick(box, e, Encounter.ClickKind.RAFT, stations.size());
        var prop = attach(at.clone().add(-.5, 0, -.5), BlockDisplay.class);
        prop.setBlock(material.createBlockData());
        var text = attach(at.clone().add(0, 1.45, 0), TextDisplay.class);
        text.setBillboard(Display.Billboard.CENTER);
        text.setSeeThrough(true);
        text.text(e.msg("raft." + label));
        labels.add(label);
        stations.add(new Station(box, prop, text));
    }

    private <T extends Entity> T attach(Location at, Class<T> type) {
        T entity =
                e.world.spawn(
                        at,
                        type,
                        v -> {
                            v.setPersistent(false);
                            v.setVisibleByDefault(false);
                        });
        parts.add(entity);
        e.ship.carry(entity, at);
        return entity;
    }

    boolean near(Player p, int i) {
        return i >= 0
                && i < stations.size()
                && p.getWorld().equals(e.world)
                && BossItems.loc(p).distanceSquared(BossItems.loc(stations.get(i).box())) <= 25;
    }

    void update(RaftHunt hunt, long now, boolean repairReady) {
        Step step = hunt.step();
        int index =
                hunt.ringX() < 0
                        ? 0
                        : hunt.ringX() > 0 ? 1 : hunt.ringZ() < 0 ? 2 : hunt.ringZ() > 3 ? 3 : 4;
        for (int i = 0; i < rings.size(); i++) {
            var ring = rings.get(i);
            var label =
                    step == Step.WARN && i == index
                            ? e.msg(hunt.braced() ? "raft.locked" : "raft.ring")
                            : net.kyori.adventure.text.Component.empty();
            if (!label.equals(ring.text())) ring.text(label);
        }
        for (int i = 0; i < stations.size(); i++) {
            Station station = stations.get(i);
            String key;
            if (i == 0) key = step == Step.REEL ? "reel" : "drum";
            else if (hunt.metres() > 0 || hunt.closing()) key = "empty";
            else if (i == 3) key = repairReady ? "repair" : "cooling";
            else if (hunt.bait() != 0) key = (i == 1 ? -1 : 1) == hunt.bait() ? "armed" : "empty";
            else key = hunt.stage() == 0 ? "idle" : hunt.lures() > 0 ? "lure" : "empty";
            boolean glow = key.equals("reel") || key.equals("armed");
            if (!labels.get(i).equals(key)) {
                labels.set(i, key);
                station.label().text(e.msg("raft." + key));
                station.prop().setGlowing(glow);
                if (i == 0)
                    station.prop()
                            .setBlock(
                                    (glow ? Material.SEA_LANTERN : Material.LODESTONE)
                                            .createBlockData());
            }
            if (glow && now % 10 == 0)
                for (Player p : e.onlinePlayers())
                    p.spawnParticle(
                            Particle.HAPPY_VILLAGER,
                            BossItems.loc(station.box()).add(0, 1, 0),
                            6,
                            .5,
                            .35,
                            .5,
                            0);
        }
    }

    void show(Player p) {
        for (Entity entity : parts) p.showEntity(e.mgr.plugin(), entity);
    }

    void remove() {
        for (Station station : stations) e.mgr.unbindClick(station.box());
        for (Entity part : parts) part.remove();
        rings.clear();
        stations.clear();
        parts.clear();
        labels.clear();
    }
}
