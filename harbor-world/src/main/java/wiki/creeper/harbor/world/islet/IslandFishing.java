package wiki.creeper.harbor.world.islet;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.MinigameResult;
import wiki.creeper.harbor.fishing.api.event.*;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.IsletTheme;

/**
 * Additional expedition specimens only. The regional roll, pity, fish ledger and quests stay
 * intact.
 */
final class IslandFishing implements Listener {
    private final Islets islands;
    private final Map<UUID, Cast> casts = new HashMap<>();

    private record Cast(Island island, RegionId region, String fish, boolean rod, boolean won) {}

    IslandFishing(Islets islands) {
        this.islands = islands;
    }

    static boolean eligible(IsletTheme theme, long time, boolean moonBait) {
        return theme != IsletTheme.MOON || (moonBait && time >= 13800 && time < 23000);
    }

    static boolean success(boolean first, int roll, int chance) {
        return first || roll < Math.clamp(chance, 0, 100);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void cast(FishingCastEvent event) {
        var p = event.getPlayer();
        var id = p.getUniqueId();
        casts.remove(id);
        if (!islands.ready(p)) return;
        var at = event.hook();
        var w = at.getWorld();
        if (w == null || Math.abs(at.getY() - IslandPlan.SEA) > 2) return;
        for (var a : islands.sea.active()) {
            if (!w.getUID().equals(a.world())
                    || !a.region().equals(event.region())
                    || !a.near(
                            at.getX(),
                            at.getZ(),
                            Math.clamp(islands.setting("fishing_radius", 23), 14, 36))
                    || !islands.allowed(p, a)) continue;
            if (!eligible(a.theme(), w.getTime(), Islets.item("moon").equals(event.bait()))) {
                islands.kit.send(p, "islet.moon");
                return;
            }
            boolean rod =
                    islands.kit
                            .itemId(p.getInventory().getItemInMainHand())
                            .filter(Islets.item("rod")::equals)
                            .isPresent();
            casts.put(id, new Cast(a, event.region(), event.fish().id().toString(), rod, false));
            islands.kit.actionBar(
                    p,
                    "islet.bite",
                    net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component(
                            "name", islands.name(a)));
            return;
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        casts.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void abort(FishingSessionEndEvent e) {
        casts.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void end(MinigameEndEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Cast c = casts.remove(id);
        if (c != null
                && e.result() == MinigameResult.CAUGHT
                && c.fish.equals(e.fish().id().toString()))
            casts.put(id, new Cast(c.island, c.region, c.fish, c.rod, true));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void caught(FishCaughtEvent event) {
        if (event.source() != CatchSource.ROD) return;
        Player p = event.getPlayer();
        Cast cast = casts.remove(p.getUniqueId());
        if (cast == null
                || !cast.won
                || event.released()
                || event.capped()
                || !cast.region.equals(event.region())
                || !cast.fish.equals(event.fish().id().toString())
                || !islands.ready(p)) return;
        var a = cast.island;
        var at = WorldKit.loc(p);
        if (!islands.sea.current(a)
                || !a.world().equals(p.getWorld().getUID())
                || !a.near(at.getX(), at.getZ(), 64)
                || !islands.allowed(p, a)) return;
        islands.discover(p, a);
        var data = islands.book(p);
        int chance = islands.setting("catch_percent", 22);
        if (cast.rod) chance += islands.setting("rod_bonus", 12);
        if (islands.has(p, "lens")) chance += islands.setting("lens_bonus", 10);
        if (a.end() - System.currentTimeMillis() < islands.setting("school_minutes", 3) * 60000L)
            chance *= 2;
        if (!success(
                !data.has(a, Logbook.FISHED), ThreadLocalRandom.current().nextInt(100), chance))
            return;
        var key = a.theme().catchId;
        if (islands.give(p, key, 1).isEmpty()) return;
        if (!data.has(a, Logbook.FISHED)) data = data.claim(a, Logbook.FISHED);
        islands.save(p, data.add(key, 1));
        islands.kit.journey(p, "sample");
        if (data.count(key) == 0
                && Arrays.stream(IsletTheme.values())
                        .allMatch(t -> islands.book(p).count(t.catchId) > 0))
            islands.title(p, "islet_angler");
    }
}
