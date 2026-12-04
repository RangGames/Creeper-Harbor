package wiki.creeper.harbor.world.housing;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Owner plot settings beyond the visit policy (proposed): name, greeting, personal time and
 * weather, kicking and banning visitors, and the plot info line. Every change goes to the DB first,
 * then to this server's cache and other servers (plot-changed notice). Main thread only.
 */
final class PlotSettings {

    private final WorldKit kit;
    private final PlotStore store;
    private final PlotPresence presence;

    PlotSettings(WorldKit kit, PlotStore store, PlotPresence presence) {
        this.kit = kit;
        this.store = store;
        this.presence = presence;
    }

    int nameMax() {
        return kit.balance().b().integer("world.housing.name_max", 24);
    }

    int greetingMax() {
        return kit.balance().b().integer("world.housing.greeting_max", 60);
    }

    /** The player's own loaded plot, or a message and empty. */
    Optional<PlotState> own(Player player) {
        PlotState s = store.ofOwner(player.getUniqueId());
        if (s == null) {
            kit.send(player, "world.housing.no_plot");
        }
        return Optional.ofNullable(s);
    }

    // ------------------------------------------------------------------ name and greeting

    /** Strips formatting characters and trims; null if too long. */
    static String clean(String raw) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '§' || ch == '\n' || ch == '\r' || Character.isISOControl(ch)) {
                continue;
            }
            out.append(ch);
        }
        return out.toString().strip().replaceAll("\\s{2,}", " ");
    }

    void setName(Player player, String raw) {
        setText(player, raw, true);
    }

    void setGreeting(Player player, String raw) {
        setText(player, raw, false);
    }

    private void setText(Player player, String raw, boolean name) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        String text = clean(raw);
        if ("-".equals(text) || "지우기".equals(text)) {
            text = "";
        }
        int max = name ? nameMax() : greetingMax();
        if (text.length() > max) {
            kit.send(player, "world.housing.text_too_long", Placeholder.unparsed("max", "" + max));
            return;
        }
        PlotState s = own.get();
        String newName = name ? text : s.profile.name();
        String newGreeting = name ? s.profile.greeting() : text;
        long id = s.info.plotId();
        String shown = text;
        save(
                s,
                c -> ProfileRepository.saveText(c, id, newName, newGreeting),
                () -> {
                    s.profile = s.profile.withText(newName, newGreeting);
                    kit.send(
                            player,
                            shown.isEmpty()
                                    ? (name
                                            ? "world.housing.name_cleared"
                                            : "world.housing.greeting_cleared")
                                    : (name
                                            ? "world.housing.name_set"
                                            : "world.housing.greeting_set"),
                            Placeholder.unparsed("text", shown));
                });
    }

    /** Text input dialog for the name or greeting. */
    void askText(Player player, boolean name) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        var msg = kit.api().messages();
        String prefix = name ? "world.housing.ask_name" : "world.housing.ask_greeting";
        kit.api()
                .dialogs()
                .input(
                        player,
                        msg.get(prefix + "_title"),
                        java.util.List.of(msg.get(prefix + "_body")),
                        msg.get(prefix + "_label"),
                        name ? own.get().profile.name() : own.get().profile.greeting(),
                        name ? nameMax() : greetingMax(),
                        false,
                        msg.get("world.housing.ask_confirm"),
                        msg.get("world.housing.ask_cancel"),
                        text -> {
                            if (text.isBlank()) {
                                setText(player, "-", name);
                            } else {
                                setText(player, text, name);
                            }
                        });
    }

    // ------------------------------------------------------------------ time and weather

    void setTime(Player player, PlotProfile.Time time) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        PlotState s = own.get();
        long id = s.info.plotId();
        PlotProfile.Weather weather = s.profile.weather();
        save(
                s,
                c -> ProfileRepository.saveAmbience(c, id, time, weather),
                () -> {
                    s.profile = s.profile.withTime(time);
                    kit.send(
                            player,
                            "world.housing.time_set",
                            Placeholder.component(
                                    "value",
                                    kit.api().messages().get("world.housing.time." + time.key())));
                });
    }

    void setWeather(Player player, PlotProfile.Weather weather) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        PlotState s = own.get();
        long id = s.info.plotId();
        PlotProfile.Time time = s.profile.time();
        save(
                s,
                c -> ProfileRepository.saveAmbience(c, id, time, weather),
                () -> {
                    s.profile = s.profile.withWeather(weather);
                    kit.send(
                            player,
                            "world.housing.weather_set",
                            Placeholder.component(
                                    "value",
                                    kit.api()
                                            .messages()
                                            .get("world.housing.weather." + weather.key())));
                });
    }

    // ------------------------------------------------------------------ visitor flags

    /** Turns one visitor permission on or off. */
    void toggleFlag(Player player, int flag) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        PlotState s = own.get();
        int flags = s.profile.visitorFlags() ^ flag;
        long id = s.info.plotId();
        save(
                s,
                c -> ProfileRepository.saveFlags(c, id, flags),
                () -> {
                    s.profile = s.profile.withVisitorFlags(flags);
                    kit.send(
                            player,
                            (flags & flag) != 0
                                    ? "world.housing.flag_on"
                                    : "world.housing.flag_off",
                            Placeholder.component(
                                    "flag",
                                    kit.api()
                                            .messages()
                                            .get(
                                                    "world.housing.flag."
                                                            + PlotProfile.flagKey(flag))));
                });
    }

    // ------------------------------------------------------------------ kick and ban

    /** /부두 추방 &lt;name&gt;: puts a visitor standing in my plot on the road. */
    void kick(Player player, String name) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        Player target = Bukkit.getPlayerExact(name);
        PlotState s = own.get();
        if (target == null
                || !presence.playersIn(s.info.plotId()).contains(target)
                || target.equals(player)) {
            kit.send(player, "world.housing.kick_absent", Placeholder.unparsed("name", name));
            return;
        }
        if (target.hasPermission("harbor.world.bypass")) {
            kit.send(player, "world.housing.kick_bypass", Placeholder.unparsed("name", name));
            return;
        }
        presence.eject(target, s, "world.housing.ejected_kick");
        kit.send(player, "world.housing.kicked", Placeholder.unparsed("name", target.getName()));
    }

    /** /부두 차단 · 차단해제 &lt;name&gt;. */
    void ban(Player player, String name, boolean add) {
        Optional<PlotState> own = own(player);
        if (own.isEmpty()) {
            return;
        }
        PlotState s = own.get();
        long id = s.info.plotId();
        var _ =
                kit.api()
                        .database()
                        .async(c -> HousingRepository.uuidByName(c, name))
                        .thenAcceptAsync(
                                target -> {
                                    if (target.isEmpty()) {
                                        kit.send(
                                                player,
                                                "world.housing.not_found",
                                                Placeholder.unparsed("name", name));
                                        return;
                                    }
                                    UUID uuid = target.get();
                                    if (uuid.equals(player.getUniqueId())) {
                                        kit.send(player, "world.housing.ban_self");
                                        return;
                                    }
                                    banUuid(player, s, id, uuid, name, add);
                                },
                                kit.tasks().main());
    }

    void banUuid(Player player, PlotState s, long id, UUID uuid, String name, boolean add) {
        save(
                s,
                c -> ProfileRepository.ban(c, id, uuid, add),
                () -> {
                    Set<UUID> banned = new HashSet<>(s.profile.banned());
                    if (add) {
                        banned.add(uuid);
                        if (s.info.members().contains(uuid)) {
                            Set<UUID> members = new HashSet<>(s.info.members());
                            members.remove(uuid);
                            s.info = withMembers(s.info, members);
                        }
                    } else {
                        banned.remove(uuid);
                    }
                    s.profile = s.profile.withBanned(banned);
                    kit.send(
                            player,
                            add ? "world.housing.banned" : "world.housing.unbanned",
                            Placeholder.unparsed("name", name));
                });
    }

    static PlotInfo withMembers(PlotInfo o, Set<UUID> members) {
        return new PlotInfo(
                o.plotId(),
                o.owner(),
                o.ownerName(),
                o.gridX(),
                o.gridZ(),
                o.size(),
                o.theme(),
                o.visitPolicy(),
                o.likes(),
                o.world(),
                o.minX(),
                o.minZ(),
                o.maxX(),
                o.maxZ(),
                o.spawnX(),
                o.spawnY(),
                o.spawnZ(),
                o.spawnYaw(),
                members);
    }

    // ------------------------------------------------------------------ info

    /** /부두 정보: the plot the player stands in, or their own. */
    void info(Player player) {
        Optional<PlotState> s = store.stateAt(WorldKit.loc(player));
        if (s.isEmpty()) {
            s = Optional.ofNullable(store.ofOwner(player.getUniqueId()));
        }
        if (s.isEmpty()) {
            kit.send(player, "world.housing.no_plot");
            return;
        }
        PlotState st = s.get();
        PlotInfo p = st.info;
        var msg = kit.api().messages();
        kit.send(
                player,
                "world.housing.info",
                Placeholder.unparsed("name", presence.displayName(st)),
                Placeholder.unparsed("owner", p.ownerName()),
                Placeholder.unparsed("size", String.valueOf(p.size())),
                Placeholder.unparsed("likes", String.valueOf(p.likes())),
                Placeholder.unparsed("visits", String.valueOf(st.profile.visits())),
                Placeholder.unparsed("builders", String.valueOf(p.members().size())),
                Placeholder.component(
                        "policy", msg.get("world.housing.policy." + p.visitPolicy().key())),
                Placeholder.component(
                        "time", msg.get("world.housing.time." + st.profile.time().key())),
                Placeholder.component(
                        "weather", msg.get("world.housing.weather." + st.profile.weather().key())));
    }

    // ------------------------------------------------------------------ save

    /** DB write, then on the main thread the cache update, refresh and cross-server notice. */
    private void save(PlotState s, Sql write, Runnable applied) {
        long id = s.info.plotId();
        var _ =
                kit.api()
                        .database()
                        .asyncVoid(write::run)
                        .thenRunAsync(
                                () -> {
                                    applied.run();
                                    presence.refresh(s);
                                    store.publishChanged(id, false);
                                },
                                kit.tasks().main())
                        .exceptionally(
                                e -> {
                                    kit.log().warn("부두 설정 저장 실패: {}", String.valueOf(e));
                                    return null;
                                });
    }

    @FunctionalInterface
    interface Sql {
        void run(java.sql.Connection c) throws java.sql.SQLException;
    }

    /** Runs the action with the player's plot if they have one. */
    void withOwn(Player player, Consumer<PlotState> action) {
        own(player).ifPresent(action);
    }
}
