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

    void spawn() {
        add(0, 2, "barrel", Material.BARREL);
        add(-3, -2, "winch", Material.LODESTONE);
        add(3, -2, "winch", Material.LODESTONE);
        add(0, 4, "repair", Material.CRAFTING_TABLE);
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
        boolean net = step == Step.NET || step == Step.CLOSING;
        for (int i = 0; i < stations.size(); i++) {
            Station station = stations.get(i);
            String key;
            if (i == 0) key = net ? "empty" : "barrel";
            else if (i == 3) key = net ? "empty" : repairReady ? "repair" : "cooling";
            else if (net) key = hunt.set(i) ? "fixed" : "secure";
            else if (step == Step.TRAPPED)
                key = !hunt.hauled() && i == (hunt.side() < 0 ? 1 : 2) ? "haul" : "idle";
            else key = hunt.set(i) ? "armed" : hunt.ready() ? "idle" : "winch";
            boolean glow = key.equals("secure") || key.equals("haul");
            if (!labels.get(i).equals(key)) {
                labels.set(i, key);
                station.label().text(e.msg("raft." + key));
                station.prop().setGlowing(glow);
                if (i == 1 || i == 2)
                    station.prop()
                            .setBlock(
                                    (glow
                                                    ? Material.SEA_LANTERN
                                                    : hunt.set(i)
                                                            ? Material.OXIDIZED_COPPER
                                                            : Material.LODESTONE)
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
        stations.clear();
        parts.clear();
        labels.clear();
    }
}
