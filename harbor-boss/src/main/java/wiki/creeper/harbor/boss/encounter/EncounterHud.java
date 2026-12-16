package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.WaypointService;

/**
 * Encounter display: boss bars, role hint action bar, and message sending (personal, broadcast,
 * action bar, title). Main thread only.
 */
final class EncounterHud {

    private final Encounter e;

    EncounterHud(Encounter e) {
        this.e = e;
    }

    // ------------------------------------------------------------------ UI

    private static final String WAYPOINT_OWNER = "boss";

    /**
     * Boss direction on the locator bar for present members ("4. Fishing presentation" 1.3,
     * balance.yml waypoint.boss_range, proposed).
     */
    private void waypoints() {
        Balance balance = e.mgr.api().content().snapshot().single(Balance.TYPE);
        WaypointService.Target target =
                new WaypointService.Target(
                        "boss",
                        e.bossRig.location(),
                        balance.string("waypoint.colors.boss").orElse(null),
                        balance.string("waypoint.styles.boss").orElse(null),
                        balance.number("waypoint.boss_range", 512));
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null) {
                continue;
            }
            e.mgr.api()
                    .waypoints()
                    .set(p, WAYPOINT_OWNER, m.present() ? List.of(target) : List.of());
        }
    }

    void clearWaypoint(Player player) {
        e.mgr.api().waypoints().clear(player, WAYPOINT_OWNER);
    }

    void update(long now) {
        var fight = e.fight;
        float progress =
                (float)
                        Math.clamp(
                                e.catfish.enabled() ? e.catfish.bar() : fight.hpRatio(), 0.0, 1.0);
        String key =
                switch (fight.state()) {
                    case HOOK -> "boss.bar.hook";
                    case FINAL_TUG -> e.catfish.enabled() ? "raft.net_bar" : "boss.bar.tug";
                    default ->
                            e.def.goal() == BossDef.Goal.CALM ? "boss.bar.calm" : "boss.bar.fight";
                };
        Component name =
                msg(
                        key,
                        Placeholder.component("boss", bossName()),
                        Placeholder.unparsed(
                                "hp", String.valueOf(Math.round(fight.hpRatio() * 100))),
                        Placeholder.unparsed(
                                "gauge", String.valueOf(Math.round(fight.hookGauge() * 100))),
                        Placeholder.unparsed("metres", String.valueOf(e.catfish.metres())),
                        Placeholder.unparsed("hull", String.valueOf(fight.hull())),
                        Placeholder.unparsed("max", String.valueOf(fight.hullMax())),
                        Placeholder.unparsed("time", time(fight.remainingTicks())));
        float bar = fight.state() == EncounterState.HOOK ? (float) fight.hookGauge() : progress;
        Component hudName = msg("boss.bar.hud", Placeholder.component("boss", bossName()));
        for (Member m : e.members.values()) {
            BossBar b = m.bar;
            if (b != null && m.present()) {
                // Shader HUD viewers: the shader draws the bar; the vanilla bar keeps only its
                // title (Korean boss name) with the pack's transparent pink bar sprites
                boolean shader = e.fx.hud.shows(m.uuid);
                b.name(shader && !e.catfish.enabled() ? hudName : name);
                b.color(shader ? BossBar.Color.PINK : BossBar.Color.RED);
                b.overlay(shader ? BossBar.Overlay.PROGRESS : BossBar.Overlay.NOTCHED_10);
                b.progress(Math.clamp(bar, 0f, 1f));
            }
        }
        if (e.def.isWorld()) {
            e.mgr.worldUi(e, name, progress);
        }
        if (now % 20 == 0) {
            waypoints();
        }
        if (e.catfish.enabled()) return;
        // Role hints share the action bar with pattern warnings, so none while a telegraph is up
        if (fight.state() == EncounterState.COUNTER
                && now % 20 == 0
                && !e.patterns.telegraphing()) {
            for (Member m : e.members.values()) {
                Player p = Bukkit.getPlayer(m.uuid);
                if (p == null || !m.present() || m.session != null) {
                    continue;
                }
                String hint =
                        switch (m.role) {
                            case HARPOONER ->
                                    e.combat.weakExposed()
                                            ? "boss.hint.harpoon_weak"
                                            : "boss.hint.harpoon";
                            case CAPTAIN -> "boss.hint.captain";
                            case MECHANIC -> "boss.hint.mechanic";
                            case QUARTERMASTER -> "boss.hint.quartermaster";
                            case ANCHOR -> "boss.hint.anchor";
                        };
                e.mgr.api()
                        .ui()
                        .actionBar(
                                p,
                                msg(
                                        hint,
                                        Placeholder.unparsed(
                                                "metres", String.valueOf(e.catfish.metres())),
                                        Placeholder.unparsed("hull", String.valueOf(fight.hull())),
                                        Placeholder.unparsed(
                                                "max", String.valueOf(fight.hullMax()))));
            }
        }
        // Smoke at damaged spots
        if (now % 10 == 0) {
            e.stations.smoke();
        }
    }

    private static String time(long ticks) {
        long s = ticks / 20;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------------ Messages

    Component bossName() {
        return MiniMessage.miniMessage().deserialize(e.def.name());
    }

    Component msg(String key, TagResolver... resolvers) {
        return e.mgr.api().messages().get(key, resolvers);
    }

    void send(UUID player, String key, TagResolver... resolvers) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            e.mgr.api().messages().send(p, key, resolvers);
        }
    }

    void broadcast(String key, TagResolver... resolvers) {
        Component c = msg(key, resolvers);
        for (Player p : e.def.isWorld() ? e.viewers() : e.onlinePlayers()) {
            p.sendMessage(c);
        }
    }

    void broadcastBar(String key, TagResolver... resolvers) {
        Component c = msg(key, resolvers);
        for (Player p : e.def.isWorld() ? e.viewers() : e.onlinePlayers()) {
            e.mgr.api().ui().actionBar(p, c);
        }
    }

    /**
     * Subtitle text readable over the sea, sky and shader effects during a fight: the dim grays
     * lifted (the small subtitle line in gray was hard to read). No bold: it smears the server
     * font.
     */
    static Component subtitle(Component c) {
        return lift(c);
    }

    private static Component lift(Component c) {
        TextColor color = c.color();
        if (NamedTextColor.DARK_GRAY.equals(color)) {
            c = c.color(NamedTextColor.GRAY);
        } else if (NamedTextColor.GRAY.equals(color)) {
            c = c.color(NamedTextColor.WHITE);
        }
        if (c.children().isEmpty()) {
            return c;
        }
        return c.children(c.children().stream().map(EncounterHud::lift).toList());
    }

    void titleAll(String title, String subtitle) {
        Component t = msg(title, Placeholder.component("boss", bossName()));
        Component s = subtitle(msg(subtitle, Placeholder.component("boss", bossName())));
        for (Player p : e.def.isWorld() ? e.viewers() : e.onlinePlayers()) {
            e.mgr.api()
                    .ui()
                    .title(
                            p,
                            t,
                            s,
                            Duration.ofMillis(200),
                            Duration.ofSeconds(2),
                            Duration.ofMillis(400));
        }
    }
}
