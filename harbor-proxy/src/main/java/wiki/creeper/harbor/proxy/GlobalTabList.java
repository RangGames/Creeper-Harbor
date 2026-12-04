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
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
 *   <li>The list always has 80 entries (4 columns of 20, the most the client shows). Up to 80
 *       players it is padded with blank entries, named {@code tab.slot} (a wide space glyph, so
 *       every column is at least that wide). Over 80, 79 players are listed (the viewer, then their
 *       own server, then by name; the rest are unlisted) and the last entry reads {@code tab.more}
 *       with the number not shown, padded to keep the column width.
 *   <li>Blank and "more" entries use a skin whose face is exactly RGB(13, 37, 251): the pack's
 *       core/position_tex_color shader does not draw that colour, so their heads are invisible.
 *       They have latency -1 (the pack's ping_unknown icon is transparent) and a lower list order,
 *       so real players come first.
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

    /** Signed skin (MineSkin "tab-blank") with every base texel RGB(13, 37, 251). */
    private static final String HIDDEN_SKIN =
            "ewogICJ0aW1lc3RhbXAiIDogMTc5NjQxMTExODgwNywKICAicHJvZmlsZUlkIiA6ICIyYTYy"
                    + "NjUyZjFlOTY0YTMyYjE0YWRjYjM1NzEwZjdkOSIsCiAgInByb2ZpbGVOYW1lIiA6ICJvazFl"
                    + "X19fIiwKICAic2lnbmF0dXJlUmVxdWlyZWQiIDogdHJ1ZSwKICAidGV4dHVyZXMiIDogewog"
                    + "ICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0"
                    + "Lm5ldC90ZXh0dXJlLzY0NDhkNGJiMWNhODAyMTY3ODFkNWRjNjE1MDE5YmIzMGU4ZjkwY2Fj"
                    + "NWViMGU3M2JlYTAyNzFjYzJjM2MyYmEiCiAgICB9CiAgfQp9";

    private static final String HIDDEN_SKIN_SIGNATURE =
            "PSm8H2GAqLGWssu6bO7ZU/ABcVQ46cQWAKJlsPQtxcHyM8HTBYMtsA6N3Ao5MrZj2YVb81ND"
                    + "K1iHq+5Loyn1khki0XPjxiUBlY2DJu5CqfZn1jrj6rqfsi69RqWNls1DBOAXC7QZXB57jxzG"
                    + "8SIiuo0ZaHu76S51iMB/UUCMPYLV6XD98LcGE5cpjZ9bHI6O1eiUywF/4OD10ZXRKiClmWww"
                    + "wkjWwjVOYQBJJgxBpOj08ZtGC4qONX5qpFOWdqGUY6YIM7PPEMRRwIb/sTPeeo8Z4+dLpbXt"
                    + "xfEaJwxQCwCa3kWny/m1qOAxDXMxrYITGbkFpbCC26zqnrxtXqHpRgp/qYTSxRvgJc1d3nQA"
                    + "zwmyT1OeKO/pEApi+zejZkTzvuxgVrZRkGPWuv2UA153jtuU8XhZFGrkNtQ6h+2ZLitk9rR6"
                    + "G+Rv1f3Ut+gjHd89dJ3UzwLlKSofP+gHfyyeQHMbSvZgrQ+IKkEUzNu7S8aNnIjyLLdp/MAj"
                    + "i+tlcLlZ2bbgzLrWddFFXWKvB6PT2HF7t+5gVRYE4QbfxTjCRBLoGyL/w9siSDE7yA6yfR6W"
                    + "9DUpwQzJn1XYecCFGjhfWPwW6nXQJUyMVhwaKJzb3fxcGLhF/IClOQy2K7+j89qwr9P4tKH4"
                    + "lHr/dC/yqfEwtbHwrlIW5yTZ92ZNsxQ7qYk=";

    private final Object plugin;
    private final ProxyServer proxy;
    private final ProxyText text;
    private final List<GameProfile> fillers = new ArrayList<>();
    private final GameProfile more;

    /** Last header and footer sent to each player (resent when changed or after a move). */
    private final Map<UUID, Component> sent = new ConcurrentHashMap<>();

    GlobalTabList(Object plugin, ProxyServer proxy, ProxyText text) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.text = text;
        List<GameProfile.Property> skin =
                List.of(new GameProfile.Property("textures", HIDDEN_SKIN, HIDDEN_SKIN_SIGNATURE));
        for (int i = 0; i < SLOTS; i++) {
            fillers.add(new GameProfile(id("filler/" + i), String.format("~slot%02d", i), skin));
        }
        more = new GameProfile(id("more"), "~more", skin);
    }

    private static UUID id(String name) {
        return UUID.nameUUIDFromBytes(("harbor:tab/" + name).getBytes(StandardCharsets.UTF_8));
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
        boolean overflow = online > SLOTS;
        Component header = text.get("tab.header");
        Component footer =
                text.get("tab.footer", Placeholder.unparsed("online", String.valueOf(online)));
        Component both = header.append(Component.newline()).append(footer);
        Component slot = text.get("tab.slot");
        Component moreName =
                text.get(
                        "tab.more",
                        Placeholder.unparsed("count", String.valueOf(online - (SLOTS - 1))));
        for (Player viewer : players) {
            String here = server(viewer);
            if (here.isEmpty()) {
                continue;
            }
            if (!both.equals(sent.get(viewer.getUniqueId()))) {
                viewer.sendPlayerListHeaderAndFooter(header, footer);
                sent.put(viewer.getUniqueId(), both);
            }
            TabList tab = viewer.getTabList();
            Set<UUID> shown = shown(viewer, here, players, overflow ? SLOTS - 1 : SLOTS);
            others(viewer, here, players, shown);
            fill(tab, overflow ? 0 : SLOTS - online, slot);
            more(tab, overflow, moreName);
        }
    }

    /** The players listed for the viewer: the viewer, their own server, then the rest by name. */
    private static Set<UUID> shown(
            Player viewer, String here, Collection<Player> players, int limit) {
        Set<UUID> shown = new HashSet<>();
        if (players.size() <= limit) {
            players.forEach(p -> shown.add(p.getUniqueId()));
            return shown;
        }
        players.stream()
                .sorted(
                        Comparator.comparing(
                                        (Player p) -> !p.getUniqueId().equals(viewer.getUniqueId()))
                                .thenComparing(p -> !here.equals(server(p)))
                                .thenComparing(p -> p.getUsername().toLowerCase(Locale.ROOT)))
                .limit(limit)
                .forEach(p -> shown.add(p.getUniqueId()));
        return shown;
    }

    /**
     * Adds (or refreshes) every player on another server to the viewer's list and lists or unlists
     * every player entry as {@code shown} says.
     */
    private void others(Player viewer, String here, Collection<Player> players, Set<UUID> shown) {
        TabList tab = viewer.getTabList();
        for (Player other : players) {
            if (other.getUniqueId().equals(viewer.getUniqueId())) {
                continue;
            }
            boolean listed = shown.contains(other.getUniqueId());
            Optional<TabListEntry> found = tab.getEntry(other.getUniqueId());
            String there = server(other);
            if (there.equals(here)) {
                // The backend's own entry: only list or unlist it.
                found.filter(e -> e.isListed() != listed).ifPresent(e -> e.setListed(listed));
                continue;
            }
            if (there.isEmpty() || !other.isActive()) {
                continue;
            }
            int latency = (int) Math.max(0, other.getPing());
            if (found.isPresent()) {
                TabListEntry entry = found.get();
                if (entry.getLatency() != latency) {
                    entry.setLatency(latency);
                }
                if (entry.isListed() != listed) {
                    entry.setListed(listed);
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
                            .listed(listed)
                            .build());
        }
    }

    /** Keeps exactly {@code count} blank entries in the list. */
    private void fill(TabList tab, int count, Component name) {
        for (int i = 0; i < SLOTS; i++) {
            GameProfile profile = fillers.get(i);
            boolean present = tab.containsEntry(profile.getId());
            if (i < count && !present) {
                tab.addEntry(blank(tab, profile, name));
            } else if (i >= count && present) {
                tab.removeEntry(profile.getId());
            }
        }
    }

    /** The last entry over 80 players ("and N more playing"), absent otherwise. */
    private void more(TabList tab, boolean overflow, Component name) {
        Optional<TabListEntry> found = tab.getEntry(more.getId());
        if (!overflow) {
            found.ifPresent(e -> tab.removeEntry(more.getId()));
            return;
        }
        if (found.isEmpty()) {
            tab.addEntry(blank(tab, more, name));
        } else if (!name.equals(found.get().getDisplayNameComponent().orElse(null))) {
            found.get().setDisplayName(name);
        }
    }

    private static TabListEntry blank(TabList tab, GameProfile profile, Component name) {
        return TabListEntry.builder()
                .tabList(tab)
                .profile(profile)
                .displayName(name)
                .latency(-1)
                .gameMode(0)
                .listed(true)
                .listOrder(FILLER_ORDER)
                .build();
    }

    private static String server(Player player) {
        return player.getCurrentServer()
                .map(ServerConnection::getServerInfo)
                .map(i -> i.getName())
                .orElse("");
    }
}
