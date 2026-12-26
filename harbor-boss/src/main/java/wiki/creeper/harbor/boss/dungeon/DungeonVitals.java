package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.logic.DungeonMarker;
import wiki.creeper.harbor.boss.logic.OxygenGauge;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;

/**
 * Per-second member upkeep: the run's oxygen gauge (air pockets, diving helmet) and the HUD line.
 */
final class DungeonVitals {

    private final DungeonManager mgr;

    DungeonVitals(DungeonManager mgr) {
        this.mgr = mgr;
    }

    /** Oxygen step and drowning damage for every member (once per second). */
    void oxygen(DungeonRun run, DungeonBalance b) {
        List<Location> pockets = new ArrayList<>();
        for (DungeonWorld.PlacedRoom r : run.rooms) {
            pockets.addAll(r.all(DungeonMarker.Kind.AIR));
        }
        double pocket2 = b.oxygenPocketRadius() * b.oxygenPocketRadius();
        Optional<ItemId> helmetItem = helmetItem(b);
        for (DungeonRun.Member m : run.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !DungeonAccess.participating(run, p)) {
                continue;
            }
            // Vanilla air never runs out in the dungeon: the run's oxygen gauge replaces it
            p.addPotionEffect(
                    new PotionEffect(PotionEffectType.WATER_BREATHING, 60, 0, true, false, false));
            Location head = p.getEyeLocation();
            boolean inPocket = false;
            for (Location a : pockets) {
                if (DungeonRooms.center(a).distanceSquared(head) <= pocket2
                        || DungeonRooms.center(a).add(0, 2, 0).distanceSquared(head) <= pocket2) {
                    inPocket = true;
                    break;
                }
            }
            ItemStack helmet = p.getInventory().getHelmet();
            boolean hasHelmet = helmetItem.isPresent() && mgr.items.idOf(helmet).equals(helmetItem);
            double before = m.oxygen;
            m.oxygen =
                    OxygenGauge.step(
                            m.oxygen,
                            b.oxygenMax(),
                            p.isUnderWater(),
                            inPocket,
                            hasHelmet,
                            b.oxygenRecover(),
                            b.oxygenNoHelmetMult());
            if (run.affix("strong_current") && m.oxygen < before) {
                // strong_current affix: oxygen drains half again as fast
                m.oxygen = Math.max(0, m.oxygen - (before - m.oxygen) * 0.5);
            }
            double warn = b.oxygenMax() * b.oxygenWarnRatio();
            if (m.oxygen <= warn && before > warn && !m.warned) {
                m.warned = true;
                mgr.api.messages().send(p, "dungeon.oxygen.low");
            } else if (m.oxygen > warn) {
                m.warned = false;
            }
            if (m.oxygen <= 0) {
                p.damage(b.oxygenDamage());
                if (run.state != DungeonRun.State.RUNNING) {
                    return;
                }
            }
        }
    }

    private Optional<ItemId> helmetItem(DungeonBalance b) {
        return HarborId.tryParse(b.helmetItem()).map(ItemId::new);
    }

    void hud(DungeonRun run, DungeonBalance b) {
        for (Player p : run.players()) {
            DungeonRun.Member m = run.members.get(p.getUniqueId());
            if (m == null) {
                continue;
            }
            int segments = 10;
            int full = (int) Math.ceil(m.oxygen / b.oxygenMax() * segments);
            Component bar = Component.empty();
            for (int i = 0; i < segments; i++) {
                bar =
                        bar.append(
                                mgr.api
                                        .messages()
                                        .get(
                                                i < full
                                                        ? "dungeon.hud.oxygen_full"
                                                        : "dungeon.hud.oxygen_empty"));
            }
            p.sendActionBar(
                    mgr.api
                            .messages()
                            .get(
                                    "dungeon.hud.line",
                                    Placeholder.component("oxygen", bar),
                                    Placeholder.unparsed(
                                            "time", DungeonManager.clock(run.timeLeft)),
                                    Placeholder.unparsed("lives", String.valueOf(run.lives)),
                                    Placeholder.unparsed("room", String.valueOf(run.room + 1)),
                                    Placeholder.unparsed(
                                            "rooms", String.valueOf(run.roomCount()))));
        }
    }
}
