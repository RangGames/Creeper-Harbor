package wiki.creeper.harbor.social.play;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.CompanionService;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;

/** Consent and session state live on the main thread. Rewards and daily limits live in SQL. */
public final class Companions implements CompanionService, Listener {
    private final Social social;
    private final Presence presence;
    private final BondStore store;
    private final TeamFishing fishing;
    private final SharedTable table;
    private final @Nullable DuoSailing sailing;
    final Pairing pairs = new Pairing();
    private final Map<UUID, Set<UUID>> blocked = new HashMap<>();
    private final Set<UUID> disabled = new HashSet<>();
    private final Set<UUID> saving = new HashSet<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Map<UUID, Long> effects = new HashMap<>();
    private final Map<UUID, Long> generation = new HashMap<>();
    private long serial;

    private record Settings(Set<UUID> blocked, boolean off) {}

    public Companions(ModuleContext ctx, Social social, Presence presence) {
        this.social = social;
        this.presence = presence;
        store = new BondStore(social);
        fishing = new TeamFishing(social, this, store);
        table = new SharedTable(social, this);
        ctx.listen(this);
        fishing.register(ctx);
        table.register(ctx);
        var plugins = Bukkit.getPluginManager();
        if (plugins.isPluginEnabled("Harbor-Fishing")) ctx.listen(new DuoFishing(this));
        sailing = plugins.isPluginEnabled("Harbor-World") ? new DuoSailing(this) : null;
        var _ = ctx.tasks().timer(40, 40, this::tick);
        Bukkit.getOnlinePlayers().forEach(this::load);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        var waiting = pairs.waiting();
        pairs.expire(now);
        for (UUID id : waiting) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (!pairs.busy(id)) {
                send(p, "expired");
                continue;
            }
            match(p, now);
        }
        if (sailing != null) sailing.tick();
    }

    private void match(Player p, long now) {
        UUID mate =
                pairs.match(
                        p.getUniqueId(),
                        now,
                        (id, other) -> {
                            var candidate = Bukkit.getPlayer(other);
                            return candidate != null && allowed(p, candidate, 48);
                        });
        if (mate != null) {
            var b = Bukkit.getPlayer(mate);
            if (b != null) linked(p, b);
        }
    }

    private void linked(Player a, Player b) {
        for (var p : List.of(a, b)) {
            send(p, "matched", p.equals(a) ? b.getName() : a.getName());
            p.sendMessage(button("greet", "퀘스트 인사").appendSpace().append(button("end", "퀘스트 해제")));
        }
    }

    private void load(Player p) {
        UUID id = p.getUniqueId();
        long token = ++serial;
        generation.put(id, token);
        social.then(
                p,
                social.api()
                        .database()
                        .async(
                                c -> {
                                    Set<UUID> ids = new HashSet<>();
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT target FROM social_block WHERE owner=?")) {
                                        ps.setObject(1, id);
                                        try (var rs = ps.executeQuery()) {
                                            while (rs.next()) ids.add(rs.getObject(1, UUID.class));
                                        }
                                    }
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT 1 FROM social_companion_optout WHERE uuid=?")) {
                                        ps.setObject(1, id);
                                        try (var rs = ps.executeQuery()) {
                                            return new Settings(ids, rs.next());
                                        }
                                    }
                                }),
                data -> {
                    if (!Objects.equals(generation.get(id), token)) return;
                    blocked.put(id, data.blocked);
                    if (data.off) disabled.add(id);
                    else disabled.remove(id);
                    store.recover(id);
                });
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        stop(id);
        generation.remove(id);
        blocked.remove(id);
        disabled.remove(id);
        cooldown.remove(id);
        effects.remove(id);
    }

    private void stop(UUID id) {
        fishing.quit(id);
        table.quit(id);
        unpair(id);
    }

    private void unpair(UUID id) {
        if (sailing != null) sailing.reset(id);
        UUID mate = pairs.clear(id);
        if (mate != null) {
            var p = Bukkit.getPlayer(mate);
            if (p != null) send(p, "ended");
        }
    }

    public void close() {
        fishing.close();
        table.close();
        generation.clear();
    }

    public void block(UUID owner, UUID target, boolean value) {
        Set<UUID> ids = blocked.get(owner);
        if (ids == null) {
            var p = Bukkit.getPlayer(owner);
            if (p != null) load(p);
            return;
        }
        if (value) {
            ids.add(target);
            if (target.equals(pairs.partner(owner))) unpair(owner);
            var a = pairs.request(owner);
            var b = pairs.request(target);
            if ((a != null && a.sender().equals(target)) || (b != null && b.sender().equals(owner)))
                unpair(owner);
        } else ids.remove(target);
    }

    public boolean enabled(Player p) {
        UUID id = p.getUniqueId();
        return p.isOnline()
                && !p.isDead()
                && p.getGameMode() != GameMode.SPECTATOR
                && p.hasPermission("harbor.social")
                && p.hasPermission("harbor.party")
                && blocked.containsKey(id)
                && !disabled.contains(id)
                && !saving.contains(id)
                && !social.api().players().frozen(id);
    }

    public boolean allowed(Player a, Player b, double radius) {
        var x = a.getUniqueId();
        var y = b.getUniqueId();
        if (x.equals(y)
                || !enabled(a)
                || !enabled(b)
                || !a.canSee(b)
                || !b.canSee(a)
                || !a.getWorld().equals(b.getWorld())) return false;
        if (blocked.getOrDefault(x, Set.of()).contains(y)
                || blocked.getOrDefault(y, Set.of()).contains(x)) return false;
        int afk = social.balance().afkSeconds();
        return !Presence.AWAY.equals(presence.status(a, afk))
                && !Presence.AWAY.equals(presence.status(b, afk))
                && a.getBoundingBox().getCenter().distanceSquared(b.getBoundingBox().getCenter())
                        <= radius * radius;
    }

    public void credit(Player a, Player b, String activity, String detail) {
        if (!allowed(a, b, Double.MAX_VALUE)) return;
        social.then(
                a,
                store.credit(a.getUniqueId(), b.getUniqueId(), activity, detail),
                rows -> {
                    for (String row : rows) {
                        a.sendMessage(Component.text(row));
                        if (b.isOnline()) b.sendMessage(Component.text(row));
                    }
                });
    }

    private @Nullable Player partner(Player p) {
        UUID mate = pairs.partner(p.getUniqueId());
        return mate == null ? null : Bukkit.getPlayer(mate);
    }

    void caught(Player p, String species) {
        var other = partner(p);
        if (other == null || !allowed(p, other, 24)) return;
        for (var fish : pairs.catches(p.getUniqueId(), species, System.currentTimeMillis())) {
            if (fish.actor().equals(p.getUniqueId())) credit(p, other, "낚시", fish.species());
            else credit(other, p, "낚시", fish.species());
        }
    }

    private void toggle(Player p, boolean off) {
        var id = p.getUniqueId();
        if (!blocked.containsKey(id)) {
            load(p);
            send(p, "retry");
            return;
        }
        if (!saving.add(id)) return;
        if (off) stop(id);
        var _ =
                social.api()
                        .database()
                        .async(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    off
                                                            ? "INSERT IGNORE INTO social_companion_optout(uuid) VALUES(?)"
                                                            : "DELETE FROM social_companion_optout WHERE uuid=?")) {
                                        ps.setObject(1, id);
                                        ps.executeUpdate();
                                        return off;
                                    }
                                })
                        .whenCompleteAsync(
                                (value, error) -> {
                                    saving.remove(id);
                                    if (error != null) {
                                        social.log().warn("Cannot save social preferences", error);
                                        if (p.isOnline()) send(p, "retry");
                                        return;
                                    }
                                    if (off) disabled.add(id);
                                    else disabled.remove(id);
                                    if (p.isOnline()) send(p, off ? "off" : "on");
                                },
                                social.main());
    }

    private Component button(String key, String args) {
        return social.api()
                .messages()
                .get("companions." + key)
                .clickEvent(ClickEvent.runCommand("/동행 " + args));
    }

    private void send(Player p, String key, Object... args) {
        var msg = social.api().messages();
        if (args.length == 0) p.sendMessage(msg.get("companions." + key));
        else p.sendMessage(msg.get("companions." + key, Social.text("value", args[0])));
    }

    private void panel(Player p) {
        var id = p.getUniqueId();
        social.then(
                p,
                store.quests(id),
                rows -> {
                    for (int i = 0; i < rows.size(); i++) {
                        Component line = Component.text(rows.get(i));
                        if (i >= 1 && i <= 5)
                            line = line.appendSpace().append(button("select", "퀘스트 선택 " + i));
                        p.sendMessage(line);
                    }
                    var mate = partner(p);
                    if (mate != null) send(p, "matched", mate.getName());
                    if (disabled.contains(id)) p.sendMessage(button("enable", "퀘스트 켜기"));
                    else if (mate != null)
                        p.sendMessage(
                                button("greet", "퀘스트 인사")
                                        .appendSpace()
                                        .append(button("emote", "퀘스트 연출"))
                                        .appendSpace()
                                        .append(button("end", "퀘스트 해제")));
                    else if (pairs.busy(id)) p.sendMessage(button("end", "퀘스트 해제"));
                    else {
                        social.api()
                                .parties()
                                .flatMap(service -> service.partyOf(id))
                                .ifPresent(
                                        party -> {
                                            for (UUID member : party.players()) {
                                                var peer = Bukkit.getPlayer(member);
                                                if (peer != null
                                                        && allowed(p, peer, 48)
                                                        && !pairs.busy(member))
                                                    p.sendMessage(
                                                            Component.text(peer.getName() + " ")
                                                                    .append(
                                                                            button(
                                                                                    "invite",
                                                                                    "퀘스트 초대 "
                                                                                            + peer
                                                                                                    .getName())));
                                            }
                                        });
                        p.sendMessage(
                                button("match", "퀘스트 매칭")
                                        .appendSpace()
                                        .append(button("invite_list", "퀘스트 초대")));
                    }
                    p.sendMessage(
                            button("fish", "낚시")
                                    .appendSpace()
                                    .append(
                                            button("food", "식탁")
                                                    .appendSpace()
                                                    .append(button("history", "퀘스트 기록")))
                                    .appendSpace()
                                    .append(button("friend", "친밀도")));
                    if (!disabled.contains(id)) p.sendMessage(button("disable", "퀘스트 끄기"));
                });
    }

    @Override
    public List<String> actions() {
        return List.of("퀘스트", "낚시", "식탁", "친밀도");
    }

    @Override
    public List<String> choices(UUID viewer, String text) {
        Player p = Bukkit.getPlayer(viewer);
        if (p == null || !p.hasPermission("harbor.social")) return List.of();
        String[] a = text.split(" +", -1);
        if (a.length == 2)
            return switch (a[0]) {
                case "퀘스트" -> List.of("선택", "매칭", "초대", "해제", "인사", "연출", "기록", "켜기", "끄기");
                case "낚시" -> List.of("모집", "참가", "시작", "취소");
                case "식탁" -> List.of("열기", "먹기", "목록", "닫기");
                default -> nearby(p);
            };
        if (a.length == 3 && a[1].equals("선택")) return List.of("1", "2", "3", "4", "5");
        if (a.length == 3 && Set.of("초대", "참가", "먹기", "열기").contains(a[1])) return nearby(p);
        return List.of();
    }

    private List<String> nearby(Player p) {
        return Bukkit.getOnlinePlayers().stream()
                .filter(o -> allowed(p, o, 48))
                .map(Player::getName)
                .sorted()
                .toList();
    }

    private void rows(Player p, List<String> rows) {
        for (String row : rows) p.sendMessage(Component.text(row));
    }

    @Override
    public void command(Player p, String line) {
        var id = p.getUniqueId();
        if (!p.hasPermission("harbor.social")
                || !p.hasPermission("harbor.party")
                || social.api().players().frozen(id)) return;
        presence.active(id);
        String[] parts = line.strip().split("\\s+", -1);
        String[] args = Arrays.copyOfRange(parts, 1, parts.length);
        if (parts[0].equals("친밀도")) {
            if (args.length == 0) social.then(p, store.bonds(id), list -> rows(p, list));
            else
                social.resolve(
                        p,
                        args[0],
                        ref -> {
                            if (id.equals(ref.uuid())) {
                                send(p, "invalid");
                                return;
                            }
                            social.then(
                                    p,
                                    store.profile(id, ref.uuid()),
                                    list -> {
                                        send(p, "with", ref.name());
                                        rows(p, list);
                                    });
                        });
            return;
        }
        if (parts[0].equals("퀘스트")) {
            if (args.length == 0) {
                panel(p);
                return;
            }
            if (args[0].equals("켜기") || args[0].equals("끄기")) {
                toggle(p, args[0].equals("끄기"));
                return;
            }
            if (args[0].equals("기록")) {
                social.then(p, store.history(id), list -> rows(p, list));
                return;
            }
            if (args[0].equals("선택") && args.length == 2 && args[1].matches("[1-5]")) {
                social.then(
                        p,
                        store.select(id, Integer.parseInt(args[1])),
                        list -> {
                            rows(p, list);
                            panel(p);
                        });
                return;
            }
        }
        if (!enabled(p)) {
            send(p, "inactive");
            return;
        }
        switch (parts[0]) {
            case "낚시" -> fishing.command(p, args);
            case "식탁" -> table.command(p, args);
            case "퀘스트" -> session(p, args);
            default -> panel(p);
        }
    }

    private void session(Player p, String[] a) {
        var id = p.getUniqueId();
        long now = System.currentTimeMillis();
        pairs.expire(now);
        switch (a[0]) {
            case "해제" -> {
                unpair(id);
                send(p, "ended");
            }
            case "매칭" -> {
                if (pairs.busy(id)) {
                    send(p, "busy");
                    return;
                }
                pairs.enqueue(id, now);
                match(p, now);
                if (pairs.partner(id) == null) send(p, "waiting");
            }
            case "초대" -> {
                if (a.length == 1) {
                    var nearby = nearby(p);
                    if (nearby.isEmpty()) send(p, "empty");
                    for (String n : nearby)
                        p.sendMessage(
                                Component.text(n + " ").append(button("invite", "퀘스트 초대 " + n)));
                    return;
                }
                if (cooldown.getOrDefault(id, 0L) > now) {
                    send(p, "slow");
                    return;
                }
                var other = Bukkit.getPlayerExact(a[1]);
                if (other == null || !allowed(p, other, 48)) {
                    send(p, "invalid");
                    return;
                }
                var r = pairs.invite(id, other.getUniqueId(), now);
                if (r == null) {
                    send(p, "busy");
                    return;
                }
                cooldown.put(id, now + 15000);
                send(p, "sent", other.getName());
                send(other, "offer", p.getName());
                other.sendMessage(
                        button("yes", "퀘스트 수락 " + r.ticket())
                                .appendSpace()
                                .append(button("no", "퀘스트 거절 " + r.ticket())));
            }
            case "수락", "거절" -> {
                var r = pairs.request(id);
                boolean yes = a[0].equals("수락");
                if (a.length != 2 || r == null || !r.ticket().toString().equals(a[1])) {
                    send(p, "expired");
                    return;
                }
                var sender = Bukkit.getPlayer(r.sender());
                if (sender == null || !allowed(p, sender, 48)) {
                    unpair(id);
                    send(p, "invalid");
                    return;
                }
                if (!pairs.answer(id, a[1], yes, now)) {
                    send(p, "expired");
                    return;
                }
                if (yes) linked(p, sender);
                else {
                    send(p, "ended");
                    send(sender, "ended");
                }
            }
            case "인사", "연출" -> {
                Player mate = partner(p);
                if (mate == null || !allowed(p, mate, 12)) {
                    send(p, "close");
                    return;
                }
                if (a[0].equals("연출")) {
                    emote(p, mate);
                    return;
                }
                switch (pairs.greet(id, now)) {
                    case WAIT -> {
                        send(p, "greeted");
                        send(mate, "hello", p.getName());
                        mate.sendMessage(button("greet", "퀘스트 인사"));
                    }
                    case RETURN -> {
                        credit(p, mate, "교류", "서로 인사");
                        send(p, "together");
                        send(mate, "together");
                    }
                    case COOLDOWN -> send(p, "slow");
                }
            }
            default -> panel(p);
        }
    }

    private void emote(Player a, Player b) {
        var x = a.getUniqueId();
        var y = b.getUniqueId();
        long now = System.currentTimeMillis();
        if (effects.getOrDefault(x, 0L) > now || effects.getOrDefault(y, 0L) > now) {
            send(a, "slow");
            return;
        }
        effects.put(x, now + 10000);
        effects.put(y, now + 10000);
        social.then(
                a,
                store.level(x, y),
                lv -> {
                    if (!allowed(a, b, 12) || !y.equals(pairs.partner(x))) return;
                    if (lv < 2) {
                        send(a, "locked");
                        return;
                    }
                    for (var viewer : List.of(a, b))
                        for (var actor : List.of(a, b)) {
                            viewer.spawnParticle(
                                    Particle.HEART,
                                    actor.getX(),
                                    actor.getY() + 2.2,
                                    actor.getZ(),
                                    2,
                                    .18,
                                    .05,
                                    .18,
                                    0);
                            if (lv >= 5)
                                viewer.spawnParticle(
                                        Particle.GLOW,
                                        actor.getX(),
                                        actor.getY() + 1,
                                        actor.getZ(),
                                        12,
                                        .4,
                                        .5,
                                        .4,
                                        0);
                        }
                });
    }
}
