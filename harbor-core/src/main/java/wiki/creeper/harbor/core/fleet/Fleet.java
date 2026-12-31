package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import io.papermc.paper.command.brigadier.Commands;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.*;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.group.*;
import wiki.creeper.harbor.core.relay.CommandRelay;
import wiki.creeper.harbor.core.task.Tasks;

/** Shared fleet actions; physical travel alone requires a World backend. */
public final class Fleet implements Listener, FleetService {
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger logger;
    private final FleetFeed feed;
    private final FleetScreen screen;
    private final PartyNetwork parties;
    final FleetCommands commands;
    final FleetChannel channel;
    final Map<UUID, FleetBadge> drafts = new HashMap<>();
    private final Map<UUID, Long> lastChat = new HashMap<>();
    private wiki.creeper.harbor.common.chat.WordFilter words =
            wiki.creeper.harbor.common.chat.WordFilter.EMPTY;

    public Fleet(
            HarborApi api,
            Tasks tasks,
            Logger logger,
            NetworkRoster roster,
            GroupQueue queue,
            PartyNetwork parties) {
        this.api = api;
        this.tasks = tasks;
        this.logger = logger;
        this.parties = parties;
        channel = new FleetChannel(api, tasks, queue, this);
        var suggestions = new FleetSuggestions(api.database(), roster);
        screen = new FleetScreen(api, tasks, roster, this);
        feed = new FleetFeed(api, tasks, logger, screen, suggestions);
        commands = new FleetCommands(this, api, tasks, queue, roster, suggestions);
        var _ =
                tasks.timer(
                        1,
                        1200,
                        () -> {
                            var _ =
                                    tasks.supplyAsync(
                                                    () ->
                                                            wiki.creeper.harbor.common.chat
                                                                    .WordFilter.load(api.redis()))
                                            .thenAcceptAsync(filter -> words = filter, tasks.main())
                                            .exceptionally(this::report);
                        });
        var _ =
                tasks.timer(
                        20, 1200, () -> Bukkit.getOnlinePlayers().forEach(p -> active(p, false)));
    }

    public boolean chatSelected(UUID id) {
        return channel.selected(id);
    }

    public boolean chatPending(UUID id) {
        return channel.pending(id);
    }

    public int enableChat(Player player) {
        return channel.command(player, "켜기");
    }

    public void releaseChat(Player player, Runnable next) {
        channel.release(player, next);
    }

    public void register(Commands registrar) {
        commands.register(registrar);
        channel.register(registrar);
    }

    boolean canInvite(UUID actor, UUID guest) {
        return parties.partyOf(actor)
                        .map(
                                p ->
                                        p.leader().equals(actor)
                                                && p.members().size() < PartyService.MAX_MEMBERS)
                        .orElse(true)
                && parties.partyOf(guest).isEmpty()
                && parties.pendingInvite(guest).isEmpty();
    }

    private FleetDock dock() {
        var b = api.content().snapshot().single(Balance.TYPE);
        return new FleetDock(
                b.integer("world.housing.cell", 512), b.integer("world.housing.floor_y", 64) + 1);
    }

    private void refresh(long plot) {
        if (plot < 0) return;
        api.service(FleetPort.class)
                .ifPresentOrElse(
                        port -> port.refresh(plot),
                        () ->
                                api.bus()
                                        .publish(
                                                FleetPort.CHANGED,
                                                new FleetPort.PlotChanged(plot, false)));
    }

    private static int day() {
        return Math.toIntExact(LocalDate.now(ZoneId.of("Asia/Seoul")).toEpochDay());
    }

    int setting(String key, int fallback) {
        return Math.max(
                0, api.content().snapshot().single(Balance.TYPE).integer("fleet." + key, fallback));
    }

    Params rules() {
        return new Params(
                Math.max(1, setting("level_step", 250)),
                setting("cooldown_hours", 24),
                setting("activity_cap", 40),
                setting("withdraw_limit", 5),
                setting("buff_minutes", 20),
                setting("buff_price", 20));
    }

    @EventHandler
    public void onBadgeClick(io.papermc.paper.event.player.PlayerCustomClickEvent event) {
        var key = event.getIdentifier();
        if (!key.namespace().equals("harbor")
                || !key.value().startsWith(FleetBadge.PREFIX)
                || !(event.getCommonConnection()
                        instanceof io.papermc.paper.connection.PlayerGameConnection game)) return;
        Player p = game.getPlayer();
        tasks.main()
                .execute(
                        () -> {
                            FleetBadge badge = drafts.get(p.getUniqueId());
                            if (badge != null) badge.click(p, key.value(), commands);
                        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        screen.quit(e.getPlayer().getUniqueId());
        api.modifiers().removeSource(e.getPlayer().getUniqueId(), "fleet:level");
        drafts.remove(e.getPlayer().getUniqueId());
        lastChat.remove(e.getPlayer().getUniqueId());
        channel.quit(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFleetChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        String raw =
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(event.originalMessage());
        channel.intercept(event, raw);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        channel.join(e.getPlayer());
        active(e.getPlayer(), true);
    }

    private record Greeting(
            int level,
            String notice,
            FleetRequests.@Nullable Incoming pending,
            @Nullable UUID crew) {}

    private void active(Player p, boolean notify) {
        var cfg = rules();
        UUID id = p.getUniqueId();
        int today = day();
        long now = System.currentTimeMillis();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    update(
                                            c,
                                            "UPDATE social_crew SET active_day=? WHERE uuid=? AND active_day<?",
                                            today,
                                            id,
                                            today);

                                    Crew m = get(c, id, false);
                                    int level =
                                            m != null
                                                            && m.closing() == 0
                                                            && FleetContracts.mature(c, id, now)
                                                    ? FleetRules.level(m.xp(), cfg.step())
                                                    : 0;
                                    if (!notify) return new Greeting(level, "", null, null);
                                    String notice =
                                            m == null || m.notice().isBlank()
                                                    ? ""
                                                    : FleetText.text(
                                                            "notice", m.name(), m.notice());
                                    return new Greeting(
                                            level,
                                            notice,
                                            FleetRequests.pending(c, id, m, now),
                                            m == null ? null : m.id());
                                })
                        .thenAcceptAsync(
                                g -> {
                                    if (!p.isOnline() || api.players().frozen(id)) return;
                                    if (notify) channel.restored(p, g.crew());
                                    FleetRewards.apply(api.modifiers(), id, g.level());
                                    if (!g.notice().isEmpty())
                                        p.sendMessage(FleetText.plain(g.notice()));
                                    var incoming = g.pending();
                                    if (incoming != null) p.sendMessage(incoming.message());
                                },
                                tasks.main())
                        .exceptionally(this::report);
    }

    private @Nullable Void report(Throwable error) {
        logger.warn("Fleet operation failed", error);
        return null;
    }

    void error(Player p, Throwable error) {
        error(p, error, null);
    }

    void error(Player p, Throwable error, @Nullable FleetDecision decision) {
        Throwable cause = error;
        while (cause.getCause() != null) cause = Objects.requireNonNull(cause.getCause());
        String message;
        if (cause instanceof Denied)
            message =
                    Objects.requireNonNullElseGet(
                            cause.getMessage(), () -> FleetText.text("failed"));
        else if (cause instanceof java.sql.SQLException sql && sql.getErrorCode() == 1062)
            message = FleetText.text("duplicate");
        else {
            message = FleetText.text("failed");
            report(error);
        }
        if (decision != null) decision.result(p, FleetText.plain(message), false);
        else if (p.isOnline()) p.sendMessage(FleetText.plain(message));
    }

    @Override
    public void earn(UUID player, String task, int n, FleetService.@Nullable Catch fish) {
        activity(player, task, n, fish, "");
    }

    @Override
    public void entered(UUID player, String region) {
        activity(player, "해역", 1, null, region);
    }

    private void activity(
            UUID player, String task, int n, FleetService.@Nullable Catch fish, String region) {
        if (n <= 0) return;
        var port = dock();
        var cfg = rules();
        int today = day();
        long now = System.currentTimeMillis();
        var _ =
                api.database()
                        .async(
                                c ->
                                        FleetPlay.earn(
                                                c, player, task, n, today, now, cfg, fish, port,
                                                region))
                        .thenAcceptAsync(this::refresh, tasks.main())
                        .exceptionally(this::report);
    }

    private static CompletableFuture<Void> hint(
            Player p, @Nullable FleetDecision decision, String key, Object... values) {
        var message = FleetText.line(key, values);
        if (decision == null) p.sendMessage(message);
        else decision.result(p, message, false);
        return CompletableFuture.completedFuture(null);
    }

    CompletableFuture<Void> execute(
            Player p, String cmd, String s, String d, @Nullable UUID target) {
        return execute(p, cmd, s, d, target, null);
    }

    CompletableFuture<Void> execute(
            Player p,
            String cmd,
            String s,
            String d,
            @Nullable UUID target,
            @Nullable FleetDecision decision) {
        if (!p.isOnline() || !p.hasPermission("harbor.social"))
            return CompletableFuture.completedFuture(null);
        UUID u = p.getUniqueId();
        if (api.players().frozen(u)) return hint(p, decision, "frozen");
        var a = new Action(u, cmd, s, d, target, day(), System.currentTimeMillis(), rules());
        if (FleetViews.READ.contains(cmd) || (s.isEmpty() && FleetViews.FORMS.contains(cmd))) {
            var pending = api.dialogs().reserve(p);
            return api.database()
                    .async(c -> FleetViews.menu(c, a))
                    .handleAsync(
                            (view, failure) -> {
                                if (!pending.getAsBoolean() || !FleetDecision.available(p))
                                    return null;
                                if (failure != null) {
                                    error(
                                            p,
                                            failure,
                                            new FleetDecision(
                                                    decision == null ? "" : decision.back()));
                                    return null;
                                }
                                screen.display(p, a, view);
                                if ((cmd.isEmpty() || cmd.equals("정보")) && view.crew() != null)
                                    new wiki.creeper.harbor.core.api.event.FleetMenuOpenedEvent(p)
                                            .callEvent();
                                return null;
                            },
                            tasks.main());
        }
        if (cmd.equals("원정")) {
            if (s.equals("모집")
                    && (parties.busy(u)
                            || parties.partyOf(u)
                                    .filter(team -> !team.leader().equals(u))
                                    .isPresent())) return hint(p, decision, "trip_leader");
            if (s.equals("참가") && parties.partyOf(u).isPresent())
                return hint(p, decision, "in_party");
        }
        var port = dock();
        if (cmd.equals("생성")) return foundFleet(p, a, port, decision);
        if (cmd.equals("채팅")) {
            if (a.now() - lastChat.getOrDefault(u, 0L) < 900) return hint(p, decision, "slow");
            lastChat.put(u, a.now());
        }
        String sender = p.getName();
        Component head = cmd.equals("채팅") ? api.chatTags().head(p) : Component.empty();
        FleetBadge draft = drafts.get(u);
        SqlConsumer mail = mail(a);
        var checked = filtered(a, words);
        return api.database()
                .async(
                        c -> {
                            if (decision != null) decision.check().verify(c, checked);
                            if (cmd.equals("문양저장")) {
                                Crew m = get(c, u, true);
                                require(
                                        m != null && draft != null && draft.matches(m),
                                        FleetText.text("draft_changed"));
                            }
                            return FleetFeed.execute(c, checked, port, mail, sender, head);
                        })
                .thenComposeAsync(
                        done -> {
                            Reply reply = done.reply();
                            refresh(reply.refresh());
                            feed.send(p, done);
                            if (p.isOnline()) active(p, false);
                            Player other =
                                    target == null || cmd.equals("채팅")
                                            ? null
                                            : Bukkit.getPlayer(target);
                            if (other != null) active(other, false);
                            if (mail != null)
                                api.mail().ifPresent(service -> service.notifyArrived(u));
                            if (!p.isOnline() || api.players().frozen(u))
                                return CompletableFuture.completedFuture(null);
                            if (cmd.equals("문양저장")) drafts.remove(u, draft);
                            UUID owner = reply.visit();
                            if (owner != null) return travel(p, owner, cmd, s);
                            UUID leader = reply.leader();
                            if (leader != null) return joinTrip(p, leader, decision);
                            if (!reply.text().isEmpty()) {
                                var message = FleetText.plain(reply.text());
                                if (decision == null) p.sendMessage(message);
                                else decision.result(p, message, true);
                            } else if (decision != null
                                    && decision.current().getAsBoolean()
                                    && cmd.equals("채팅")) {
                                FleetDecision.open(p, "대화");
                            }
                            return CompletableFuture.completedFuture(null);
                        },
                        tasks.main());
    }

    static Action filtered(Action a, wiki.creeper.harbor.common.chat.WordFilter words) {
        String cmd = a.cmd();
        if (cmd.equals("공지") || cmd.equals("소개") || cmd.equals("채팅")) {
            String text = words.mask((a.arg() + " " + a.detail()).trim());
            return new Action(a.who(), cmd, text, "", a.target(), a.day(), a.now(), a.rules());
        }
        if (cmd.equals("추방") || (cmd.equals("원정") && a.arg().equals("모집")))
            return new Action(
                    a.who(),
                    cmd,
                    a.arg(),
                    words.mask(a.detail()),
                    a.target(),
                    a.day(),
                    a.now(),
                    a.rules());
        return a;
    }

    private CompletableFuture<Void> travel(Player p, UUID owner, String cmd, String arg) {
        var port = api.service(FleetPort.class);
        if (port.isPresent())
            return port.get()
                    .visit(p, owner)
                    .thenAccept(
                            ok -> {
                                if (!ok && p.isOnline())
                                    p.sendMessage(FleetText.line("port_unavailable"));
                            });
        if (api.infra().role() == ServerRole.LOBBY) {
            var relay = api.service(CommandRelay.class);
            if (relay.isPresent()) {
                relay.get().fromLobbyToFleet(p, cmd.equals("부두") ? "선단 부두" : "선단 방문 " + arg);
                return CompletableFuture.completedFuture(null);
            }
        }
        return hint(p, null, "travel_after");
    }

    private CompletableFuture<Void> joinTrip(
            Player p, UUID leader, @Nullable FleetDecision decision) {
        return parties.joinExpedition(p.getUniqueId(), leader)
                .thenAcceptAsync(
                        result -> {
                            if (!p.isOnline()) return;
                            Component message =
                                    switch (result) {
                                        case OK -> FleetText.line("party_join");
                                        case UNSUPPORTED -> FleetText.line("trip_unavailable");
                                        default ->
                                                api.messages()
                                                        .get(
                                                                "boss.party.error."
                                                                        + result.name()
                                                                                .toLowerCase(
                                                                                        Locale
                                                                                                .ROOT));
                                    };
                            if (decision == null) p.sendMessage(message);
                            else decision.result(p, message, result == PartyService.Result.OK);
                        },
                        tasks.main());
    }

    private CompletableFuture<Void> foundFleet(
            Player p, Action a, FleetDock port, @Nullable FleetDecision decision) {
        String s = a.arg();
        UUID u = a.who();
        int min = setting("found_level", 15), amount = setting("found_gold", 20000);
        if (!validName(s)) return hint(p, decision, "name");
        if (words.matches(s)) return hint(p, decision, "restricted_name");
        if (api.players().get(p).level() < min)
            return hint(p, decision, "level", min, api.players().get(p).level());
        if (!a.detail().equals("확인")) {
            new FleetForms(api, p, this).found(s, amount);
            return CompletableFuture.completedFuture(null);
        }
        UUID id = UUID.randomUUID();
        AtomicLong plot = new AtomicLong(-1);
        SqlConsumer create = c -> plot.set(found(c, a, id, port));
        CompletableFuture<Boolean> paid =
                amount == 0
                        ? api.database().asyncVoid(create).thenApply(v -> true)
                        : api.currency()
                                .atomic(
                                        List.of(
                                                new LedgerEntry(
                                                        u,
                                                        Currency.GOLD,
                                                        -amount,
                                                        LedgerReason.FLEET_FOUND,
                                                        "fleet:" + id)),
                                        create)
                                .thenApply(r -> r.isOk());
        return paid.thenAcceptAsync(
                ok -> {
                    if (ok) {
                        refresh(plot.get());
                        feed.refresh(new FleetFeed.Refresh(List.of(u.toString()), true));
                    }
                    var message =
                            ok
                                    ? FleetText.line("created", s)
                                    : FleetText.line("create_fail", amount);
                    if (decision != null) decision.result(p, message, ok);
                    else if (p.isOnline()) p.sendMessage(message);
                },
                tasks.main());
    }

    private @Nullable SqlConsumer mail(Action a) {
        UUID u = a.who();
        String cmd = a.cmd(), s = a.arg(), d = a.detail();
        if (cmd.equals("상점") && FleetRewards.GOODS.containsKey(s))
            return FleetRewards.mail(api, u, s);
        int n =
                cmd.equals("창고") && s.equals("출고")
                        ? FleetPlay.quantity(d)
                        : cmd.equals("상점") && s.equals("미끼") ? 1 : 0;
        return n > 0 && n <= 64
                ? api.mail()
                        .flatMap(
                                service ->
                                        api.content()
                                                .snapshot()
                                                .get(
                                                        ItemDef.TYPE,
                                                        HarborId.parse("item/bait/earthworm"))
                                                .map(
                                                        def ->
                                                                service.sendItemInTx(
                                                                        u,
                                                                        api.items().create(def, n),
                                                                        "fleet",
                                                                        "fleet:"
                                                                                + UUID
                                                                                        .randomUUID())))
                        .orElse(null)
                : null;
    }
}
