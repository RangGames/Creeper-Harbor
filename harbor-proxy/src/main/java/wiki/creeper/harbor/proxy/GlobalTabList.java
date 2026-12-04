package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.player.TabList;
import com.velocitypowered.api.proxy.player.TabListEntry;
import com.velocitypowered.api.util.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

/**
 * Network-wide tab list (proposed). The proxy owns the whole tab list; backends send none of their
 * own (CMI tablist module off, so nothing overwrites the header between syncs).
 *
 * <ul>
 *   <li>Every player sees everyone connected to the proxy: players on the viewer's own server come
 *       from that backend, the proxy adds the players on other servers with their profile (skin
 *       head) and ping.
 *   <li>The list is padded with blank entries to 80 (4 columns of 20, the most the client shows): a
 *       dark gray skin, as name {@code tab.slot} (a wide space glyph, so every column is at least
 *       that wide), latency -1 (the pack's ping_unknown icon is transparent) and a lower list
 *       order, so real players come first.
 *   <li>Header and footer are messages {@code tab.header} / {@code tab.footer} of harbor-proxy.yml
 *       (the logo glyph in the pack font {@code harbor:tab}, {@code <online>} in the footer); sent
 *       again only when they change or after a server move, which clears them.
 * </ul>
 *
 * Synced on every server move and quit, and every 2 seconds, which also puts back an entry the old
 * backend removed after a move.
 */
final class GlobalTabList {

    private static final long PERIOD_MILLIS = 2000;
    private static final int SLOTS = 80;
    private static final int FILLER_ORDER = -1000;

    private static final String BLANK_SKIN =
            "ewogICJ0aW1lc3RhbXAiIDogMTY0NDcwNTExNjQ2OCwKICAicHJvZmlsZUlkIiA6ICJmZDQ3"
                    + "Y2I4YjgzNjQ0YmY3YWIyYmUxODZkYjI1ZmMwZCIsCiAgInByb2ZpbGVOYW1lIiA6ICJDVUNG"
                    + "TDEyIiwKICAic2lnbmF0dXJlUmVxdWlyZWQiIDogdHJ1ZSwKICAidGV4dHVyZXMiIDogewog"
                    + "ICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0"
                    + "Lm5ldC90ZXh0dXJlL2ZmOWJiOWU1NjEyNWM4MjI3Yjk0YmJkYTlmNmUwZjg2MjkzMWMyMjky"
                    + "NTViYThmMTIwNWQxM2M0NGMxYmI1NjEiCiAgICB9CiAgfQp9";

    private static final String BLANK_SKIN_SIGNATURE =
            "D24yzbg+aBETxe5e+acQR8xJwBkhf8+CdkNYi1ufu3NgXk6YK67dIij8o3QtMx/y3rR6xupR"
                    + "q7bKHUGGgkw+joCC/mtG6yDdLbD32s//VAhA+VVDbIQq/CJrJ8oYarerElTjOF08zxQCw8n9"
                    + "7cfI10gkoZvdTDouRfTfQYIIo6vvG9kTGyAJv7mIriTvxE/nwP3m6WlwRmtKWOqDhiMRNoWw"
                    + "o9btCp5JTZR9HVFaZdsNQvh6gUmjBqHoKtr/xWOVveEhQ5mc8WZh0dAiiC3Astfr0VIx7HW1"
                    + "+xNu+Z7xvRMgbZ+SbKuRwotW2KHCN+BDymTbiQ3GBljjXDjwFao0sBHQ24DjafWQcuEEWNsD"
                    + "nhDHtmG3tKdvGQbZ1bYhh97EjRYKXG+eZKMrFGG4jr9oCg0JD3JMBc88Z0mJWyKzPF9B+klF"
                    + "ocmrFBF/UgkQnzkNShfkpC6RjUfCymrnAFAoV6XBcznbKQzyKKAMeNE3LPFZ3iS2Tygbrqo2"
                    + "Sjmq9zGpjva04RxWHJ1oeKzROQkge0z96AOO7ChTFTXqnNnAjdkfW2TjK7pSIwS0vMGsUgm1"
                    + "C/amzMpZdJuI0FXFEzz1jhFi5cdwHXSQY1gVpa4VTLNQvu1xgcnbOVJaV0Ty+AebI2s6CLt6"
                    + "OcpI3QKY+KPlITuwj5HydMiQvfYldhiHPjc=";

    private final Object plugin;
    private final ProxyServer proxy;
    private final ProxyText text;
    private final List<GameProfile> fillers = new ArrayList<>();

    /** Last header and footer sent to each player (resent when changed or after a move). */
    private final Map<UUID, Component> sent = new ConcurrentHashMap<>();

    GlobalTabList(Object plugin, ProxyServer proxy, ProxyText text) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.text = text;
        List<GameProfile.Property> skin =
                List.of(new GameProfile.Property("textures", BLANK_SKIN, BLANK_SKIN_SIGNATURE));
        for (int i = 0; i < SLOTS; i++) {
            UUID id =
                    UUID.nameUUIDFromBytes(
                            ("harbor:tab/filler/" + i).getBytes(StandardCharsets.UTF_8));
            fillers.add(new GameProfile(id, String.format("~slot%02d", i), skin));
        }
    }

    void start() {
        var _ =
                proxy.getScheduler()
                        .buildTask(plugin, this::syncAll)
                        .delay(PERIOD_MILLIS, TimeUnit.MILLISECONDS)
                        .repeat(PERIOD_MILLIS, TimeUnit.MILLISECONDS)
                        .schedule();
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        // Velocity cleared the mover's list and header. The new backend sends its own list first
        // and the old one removes the mover from its players' lists: sync once that has settled.
        sent.remove(event.getPlayer().getUniqueId());
        var _ =
                proxy.getScheduler()
                        .buildTask(plugin, this::syncAll)
                        .delay(500, TimeUnit.MILLISECONDS)
                        .schedule();
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        Player leaver = event.getPlayer();
        sent.remove(leaver.getUniqueId());
        String server = server(leaver);
        for (Player viewer : proxy.getAllPlayers()) {
            if (!viewer.getUniqueId().equals(leaver.getUniqueId())
                    && !server.equals(server(viewer))) {
                viewer.getTabList().removeEntry(leaver.getUniqueId());
            }
        }
    }

    private void syncAll() {
        Collection<Player> players = proxy.getAllPlayers();
        int online = players.size();
        Component header = text.get("tab.header");
        Component footer =
                text.get("tab.footer", Placeholder.unparsed("online", String.valueOf(online)));
        Component slot = text.get("tab.slot");
        Component both = header.append(Component.newline()).append(footer);
        for (Player viewer : players) {
            if (server(viewer).isEmpty()) {
                continue;
            }
            if (!both.equals(sent.get(viewer.getUniqueId()))) {
                viewer.sendPlayerListHeaderAndFooter(header, footer);
                sent.put(viewer.getUniqueId(), both);
            }
            others(viewer, players);
            fill(viewer.getTabList(), SLOTS - online, slot);
        }
    }

    /** Adds (or refreshes the ping of) every player on another server to the viewer's list. */
    private void others(Player viewer, Collection<Player> players) {
        String here = server(viewer);
        TabList tab = viewer.getTabList();
        for (Player other : players) {
            String there = server(other);
            if (other.getUniqueId().equals(viewer.getUniqueId())
                    || there.isEmpty()
                    || there.equals(here)
                    || !other.isActive()) {
                continue;
            }
            int latency = (int) Math.max(0, other.getPing());
            Optional<TabListEntry> entry = tab.getEntry(other.getUniqueId());
            if (entry.isPresent()) {
                if (entry.get().getLatency() != latency) {
                    entry.get().setLatency(latency);
                }
                continue;
            }
            tab.addEntry(
                    TabListEntry.builder()
                            .tabList(tab)
                            .profile(other.getGameProfile())
                            .displayName(Component.text(other.getUsername()))
                            .latency(latency)
                            .gameMode(0)
                            .listed(true)
                            .build());
        }
    }

    /** Keeps exactly {@code count} blank entries in the list. */
    private void fill(TabList tab, int count, Component name) {
        for (int i = 0; i < SLOTS; i++) {
            GameProfile profile = fillers.get(i);
            boolean present = tab.containsEntry(profile.getId());
            if (i < count && !present) {
                tab.addEntry(
                        TabListEntry.builder()
                                .tabList(tab)
                                .profile(profile)
                                .displayName(name)
                                .latency(-1)
                                .gameMode(0)
                                .listed(true)
                                .listOrder(FILLER_ORDER)
                                .build());
            } else if (i >= count && present) {
                tab.removeEntry(profile.getId());
            }
        }
    }

    private static String server(Player player) {
        return player.getCurrentServer()
                .map(ServerConnection::getServerInfo)
                .map(i -> i.getName())
                .orElse("");
    }
}
