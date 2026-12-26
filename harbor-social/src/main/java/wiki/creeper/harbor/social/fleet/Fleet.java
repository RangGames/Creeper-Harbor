package wiki.creeper.harbor.social.fleet;

import static wiki.creeper.harbor.social.fleet.FleetRules.*;
import static wiki.creeper.harbor.social.fleet.FleetStore.*;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.*;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.relay.CommandRelay;
import wiki.creeper.harbor.social.Social;

public final class Fleet implements Listener {
    public record Post(List<String> targets, String text, @Nullable String rich) {
        Component message() {
            if (rich != null) {
                try {
                    return GsonComponentSerializer.gson().deserialize(rich);
                } catch (RuntimeException ignored) {
                    /* Fall back to the plain message during rolling upgrades. */
                }
            }
            return Component.text(text, net.kyori.adventure.text.format.TextColor.color(0xD3D3D3));
        }
    }

    private static final Channel<Post> CHANNEL = new Channel<>("harbor:social", Post.class);
    private final Social social;
    private final HarborApi api;
    private final Map<UUID, FleetBadge> drafts = new HashMap<>();
    private final Map<UUID, Long> lastChat = new HashMap<>();
    private final boolean world;
    private final boolean lobby;

    private static boolean enabled(String name) {
        return Bukkit.getPluginManager().isPluginEnabled("Harbor-" + name);
    }

    public Fleet(ModuleContext ctx, Social social) {
        this.social = social;
        api = social.api();
        world = enabled("World");
        lobby = api.infra().role() == ServerRole.LOBBY;
        ctx.listen(this);
        if (world && enabled("Fishing")) ctx.listen(new FleetEvents.Fishing(this));
        if (world && enabled("Economy")) ctx.listen(new FleetEvents.Cooking(this));
        if (world && enabled("Boss")) ctx.listen(new FleetEvents.Boss(this));
        if (world && enabled("Collection")) ctx.listen(new FleetEvents.Collection(this));
        var _ =
                ctx.tasks()
                        .timer(
                                20,
                                12000,
                                () -> Bukkit.getOnlinePlayers().forEach(p -> active(p, false)));
        api.bus()
                .subscribe(
                        CHANNEL,
                        env ->
                                ctx.tasks()
                                        .sync(
                                                () -> {
                                                    Component message = env.payload().message();
                                                    for (String target : env.payload().targets()) {
                                                        Player player =
                                                                Bukkit.getPlayer(
                                                                        UUID.fromString(target));
                                                        if (player != null)
                                                            player.sendMessage(message);
                                                    }
                                                }));
    }

    private @Nullable FleetDock dock() {
        return world ? FleetDock.Housing.connect() : null;
    }

    private static int day() {
        return Math.toIntExact(LocalDate.now(ZoneId.of("Asia/Seoul")).toEpochDay());
    }

    private int setting(String key, int fallback) {
        return Math.max(
                0, api.content().snapshot().single(Balance.TYPE).integer("fleet." + key, fallback));
    }

    private Params rules() {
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
        String button = key.value().substring(FleetBadge.PREFIX.length());
        if (!button.matches("[0-9]{1,2}")) return;
        String operation = FleetBadge.action(Integer.parseInt(button));
        if (operation.isEmpty()) return;
        Player p = game.getPlayer();
        social.main()
                .execute(
                        () -> {
                            if (p.isOnline()
                                    && p.hasPermission("harbor.social")
                                    && drafts.containsKey(p.getUniqueId())) run(p, operation);
                        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        drafts.remove(e.getPlayer().getUniqueId());
        lastChat.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        active(e.getPlayer(), true);
    }

    private void active(Player p, boolean notify) {
        UUID u = p.getUniqueId();
        int today = day();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    update(
                                            c,
                                            "UPDATE social_crew SET active_day=? WHERE uuid=? AND active_day<?",
                                            today,
                                            u,
                                            today);
                                    if (!notify) return "";
                                    Crew m = get(c, u, false);
                                    return m != null && !m.notice().isBlank()
                                            ? FleetText.text("notice", m.name(), m.notice())
                                            : "";
                                })
                        .thenAcceptAsync(
                                msg -> {
                                    if (p.isOnline() && !msg.isEmpty())
                                        p.sendMessage(
                                                Component.text(
                                                        msg,
                                                        net.kyori.adventure.text.format.TextColor
                                                                .color(0xD3D3D3)));
                                },
                                social.main())
                        .exceptionally(this::report);
    }

    private @Nullable Void report(Throwable e) {
        social.log().warn("Fleet operation failed", e);
        return null;
    }

    public void earn(UUID u, String task, int n) {
        earn(u, task, n, null);
    }

    void earn(UUID u, String task, int n, FleetPlay.@Nullable Catch fish) {
        if (n <= 0) return;
        FleetDock port = dock();
        Params cfg = rules();
        int today = day();
        long now = System.currentTimeMillis();
        if (port == null) return;
        var _ =
                api.database()
                        .async(c -> FleetPlay.earn(c, u, task, n, today, now, cfg, fish, port))
                        .thenAcceptAsync(
                                id -> {
                                    if (id >= 0) port.refresh(id);
                                },
                                social.main())
                        .exceptionally(this::report);
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("선단")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission("harbor.social"))
                        .executes(
                                ctx ->
                                        run(
                                                (Player)
                                                        Objects.requireNonNull(
                                                                ctx.getSource().getExecutor()),
                                                ""))
                        .then(
                                Commands.argument("작업", StringArgumentType.greedyString())
                                        .suggests(
                                                (ctx, b) -> {
                                                    var input = b.getRemaining();
                                                    var at =
                                                            b.createOffset(
                                                                    b.getStart()
                                                                            + input.lastIndexOf(' ')
                                                                            + 1);
                                                    FleetText.suggestions(input)
                                                            .forEach(at::suggest);
                                                    return at.buildFuture();
                                                })
                                        .executes(
                                                ctx ->
                                                        run(
                                                                (Player)
                                                                        Objects.requireNonNull(
                                                                                ctx.getSource()
                                                                                        .getExecutor()),
                                                                StringArgumentType.getString(
                                                                        ctx, "작업"))))
                        .build(),
                "선단과 선단 부두",
                List.of("길드"));
    }

    private <T> void finish(Player p, CompletableFuture<T> future, Consumer<T> success) {
        var _ =
                future.whenCompleteAsync(
                        (result, error) -> {
                            if (error == null) {
                                success.accept(result);
                                return;
                            }
                            Throwable cause = error;
                            while (cause.getCause() != null) cause = cause.getCause();
                            String msg;
                            if (cause instanceof Denied)
                                msg =
                                        Objects.requireNonNullElseGet(
                                                cause.getMessage(), () -> FleetText.text("failed"));
                            else if (cause instanceof java.sql.SQLException sql
                                    && sql.getErrorCode() == 1062)
                                msg = FleetText.text("duplicate");
                            else {
                                msg = FleetText.text("failed");
                                report(error);
                            }
                            if (p.isOnline())
                                p.sendMessage(
                                        Component.text(
                                                msg,
                                                net.kyori.adventure.text.format.TextColor.color(
                                                        0xD3D3D3)));
                        },
                        social.main());
    }

    private int run(Player p, String text) {
        if (api.players().frozen(p.getUniqueId())) {
            p.sendMessage(FleetText.line("frozen"));
            return 0;
        }
        if (text.length() > 155 || text.chars().anyMatch(Character::isISOControl)) {
            p.sendMessage(FleetText.line("bad_input"));
            return 0;
        }
        String[] parts = text.strip().split("\\s+", 3);
        String cmd = parts[0],
                s = parts.length > 1 ? parts[1] : "",
                d = parts.length > 2 ? parts[2] : "";
        UUID u = p.getUniqueId();
        if (!cmd.isEmpty() && !FleetText.COMMANDS.contains(cmd)) {
            p.sendMessage(FleetText.line("unknown"));
            return 0;
        }
        if (FleetText.PAGES.contains(cmd)
                && (!d.isEmpty() || (!s.isEmpty() && FleetPlay.quantity(s) == 0))) {
            p.sendMessage(FleetText.line("invalid_page", cmd));
            return 0;
        }
        if (s.isBlank()
                && List.of("생성", "가입", "방문", "응원", "채팅", "소개", "공지", "직책", "추방", "모집", "공개")
                        .contains(cmd)) {
            FleetText.usage(p, cmd);
            return 0;
        }
        if (((cmd.equals("가입") || cmd.equals("방문") || cmd.equals("응원")) && !d.isEmpty())
                || (cmd.equals("생성") && !d.isEmpty() && !d.equals("확인"))) {
            p.sendMessage(FleetText.line("name"));
            return 0;
        }
        if (!lobby && cmd.equals("원정") && s.equals("모집")) {
            var party = api.parties().orElse(null);
            if (party == null
                    || party.partyOf(u).filter(team -> !team.leader().equals(u)).isPresent()) {
                p.sendMessage(FleetText.line("trip_leader"));
                return 0;
            }
        }
        if (cmd.equals("도움말")) {
            FleetText.help(p, s);
        } else if (List.of("추출", "지우개", "칸", "색", "초기화", "되돌리기", "저장").contains(cmd)) {
            FleetBadge badge = drafts.get(u);
            if (badge == null) p.sendMessage(FleetText.line("open_badge"));
            else if (cmd.equals("저장")) execute(p, "문양저장", badge.grid, badge.id.toString(), null);
            else badge.edit(p, cmd, (s + " " + d).trim());
        } else if (List.of("조회", "초대", "승인", "거절", "추방", "위임", "직책").contains(cmd)) {
            if (s.isBlank()) FleetText.usage(p, cmd);
            else social.resolve(p, s, ref -> execute(p, cmd, ref.name(), d, ref.uuid()));
        } else if (cmd.equals("상점") && s.isEmpty()) {
            p.sendMessage(FleetText.line("shop"));
            option(p, "미끼", "상점", "bait");
            option(p, "깃발", "상점", "flag");
            option(p, "액자", "상점", "frame");
        } else if (cmd.equals("버프") && s.isEmpty()) {
            p.sendMessage(FleetText.line("boost", rules().cost(), rules().duration()));
            option(p, "순풍", "버프", "xp");
            option(p, "만선", "버프", "coins");
            option(p, "보급", "버프", "supplies");
        } else if (cmd.equals("창고") && s.isEmpty()) execute(p, "보급고", "", "", null);
        else if (cmd.equals("원정") && s.isEmpty()) execute(p, "원정대", "", "", null);
        else execute(p, cmd, s, d, null);
        return 1;
    }

    private static void option(Player p, String item, String category, String description) {
        p.sendMessage(
                FleetBadge.link("[" + item + "]  ", category + " " + item, true)
                        .append(FleetText.line(description)));
    }

    static boolean localAction(String cmd, String arg) {
        return switch (cmd) {
            case "채팅",
                    "문양저장",
                    "응원",
                    "초대",
                    "거절",
                    "공지",
                    "소개",
                    "모집",
                    "버프",
                    "축제",
                    "상점",
                    "창고",
                    "부두",
                    "방문" ->
                    true;
            case "원정" -> arg.equals("종료");
            default -> false;
        };
    }

    private void depart(Player p, String line) {
        if (!p.isOnline()) return;
        if (api.players().frozen(p.getUniqueId())) {
            p.sendMessage(FleetText.line("frozen"));
            return;
        }
        CommandRelay relay = Bukkit.getServicesManager().load(CommandRelay.class);
        if (relay == null) p.sendMessage(FleetText.line("harbor"));
        else relay.fromLobbyToFleet(p, line);
    }

    private void execute(Player p, String cmd, String s, String d, @Nullable UUID target) {
        if (!p.isOnline()) return;
        UUID u = p.getUniqueId();
        Action a = new Action(u, cmd, s, d, target, day(), System.currentTimeMillis(), rules());
        if (FleetViews.READ.contains(cmd)) {
            finish(
                    p,
                    api.database().async(c -> FleetViews.load(c, a)),
                    view -> display(p, a, view));
            return;
        }
        FleetDock port = dock();
        if (lobby && !localAction(cmd, s)) {
            if (cmd.equals("생성") && !validName(s)) {
                p.sendMessage(FleetText.line("name"));
                return;
            }
            String line = ("선단 " + cmd + " " + s + " " + (cmd.equals("생성") ? "" : d)).strip();
            p.sendMessage(
                    FleetText.line("depart", cmd)
                            .clickEvent(
                                    ClickEvent.callback(
                                            audience -> {
                                                if (audience instanceof Player clicker
                                                        && clicker.getUniqueId().equals(u))
                                                    social.main()
                                                            .execute(() -> depart(clicker, line));
                                            })));
            return;
        }
        if (!lobby && port == null && !cmd.equals("채팅")) {
            p.sendMessage(FleetText.line("harbor"));
            return;
        }
        if (cmd.equals("생성") && port != null) {
            int min = setting("found_level", 15), amount = setting("found_gold", 20000);
            if (!validName(s)) {
                p.sendMessage(FleetText.line("name"));
                return;
            }
            if (api.players().get(p).level() < min) {
                p.sendMessage(FleetText.line("level", min, api.players().get(p).level()));
                return;
            }
            if (!d.equals("확인")) {
                p.sendMessage(
                        FleetBadge.link(
                                FleetText.text(
                                        "confirm", s, String.format(Locale.ROOT, "%,d", amount)),
                                "생성 " + s + " 확인",
                                true));
                return;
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
            finish(
                    p,
                    paid,
                    ok -> {
                        if (ok) port.refresh(plot.get());
                        if (p.isOnline())
                            p.sendMessage(
                                    ok
                                            ? FleetText.line("created", s)
                                            : FleetText.line("create_fail", amount));
                    });
            return;
        }
        if (cmd.equals("채팅")) {
            if (a.now() - lastChat.getOrDefault(u, 0L) < 900) {
                p.sendMessage(FleetText.line("slow"));
                return;
            }
            lastChat.put(u, a.now());
        }
        int n =
                cmd.equals("창고") && s.equals("출고")
                        ? FleetPlay.quantity(d)
                        : cmd.equals("상점") && s.equals("미끼") ? 1 : 0;
        SqlConsumer mail =
                n > 0 && n <= 64
                        ? api.mail()
                                .flatMap(
                                        service ->
                                                api.content()
                                                        .snapshot()
                                                        .get(
                                                                ItemDef.TYPE,
                                                                HarborId.parse(
                                                                        "item/bait/earthworm"))
                                                        .map(
                                                                def ->
                                                                        service.sendItemInTx(
                                                                                u,
                                                                                api.items()
                                                                                        .create(
                                                                                                def,
                                                                                                n),
                                                                                "fleet",
                                                                                "fleet:"
                                                                                        + UUID
                                                                                                .randomUUID())))
                                .orElse(null)
                        : null;
        String sender = p.getName();
        Component head = cmd.equals("채팅") ? api.chatTags().head(p) : Component.empty();
        FleetBadge draft = drafts.get(u);
        finish(
                p,
                api.database()
                        .async(
                                c -> {
                                    if (cmd.equals("문양저장")) {
                                        Crew m = get(c, u, true);
                                        require(
                                                m != null
                                                        && draft != null
                                                        && draft.original.equals(m.badge()),
                                                FleetText.text("draft_changed"));
                                    }
                                    Reply reply = act(c, a, port, mail);
                                    Post post = null;
                                    if (List.of("채팅", "공지", "초대", "버프", "원정", "축제").contains(cmd)
                                            && reply.leader() == null) {
                                        Crew m = Objects.requireNonNull(get(c, u, false));
                                        boolean invite = cmd.equals("초대");
                                        List<String> targets =
                                                invite
                                                        ? List.of(
                                                                Objects.requireNonNull(target)
                                                                        .toString())
                                                        : lines(
                                                                c,
                                                                "SELECT uuid FROM social_crew t WHERE fleet=? AND NOT EXISTS (SELECT 1 FROM social_block b WHERE (b.owner=t.uuid AND b.target=?) OR (b.target=t.uuid AND b.owner=?))",
                                                                m.id(),
                                                                u,
                                                                u);
                                        String body =
                                                invite
                                                        ? FleetText.text("invited", m.name())
                                                        : cmd.equals("채팅") || cmd.equals("공지")
                                                                ? (s + " " + d).trim()
                                                                : reply.text();
                                        post =
                                                new Post(
                                                        targets,
                                                        FleetText.text(
                                                                "broadcast",
                                                                m.name(),
                                                                cmd,
                                                                sender,
                                                                body),
                                                        cmd.equals("채팅")
                                                                ? chatLine(m, head, sender, body)
                                                                : null);
                                    }
                                    return new Done(reply, post);
                                }),
                done -> {
                    Reply reply = done.reply();
                    if (port != null && reply.refresh() >= 0) port.refresh(reply.refresh());
                    if (List.of("가입", "승인", "탈퇴", "추방", "문양저장", "해산").contains(cmd))
                        api.bus().publish(FleetPixels.CHANGES, new FleetPixels.FleetBadgeChanged());
                    if (done.post() != null) api.bus().publish(CHANNEL, done.post());
                    if (mail != null) api.mail().ifPresent(service -> service.notifyArrived(u));
                    if (!p.isOnline()) return;
                    if (cmd.equals("문양저장")) drafts.remove(u, draft);
                    if (reply.visit() != null) {
                        if (lobby) depart(p, cmd.equals("부두") ? "선단 부두" : "선단 방문 " + s);
                        else if (port != null) port.visit(p, reply.visit());
                    }
                    if (reply.leader() != null) joinTrip(p, reply.leader());
                    if (!reply.text().isEmpty()
                            && (done.post() == null || cmd.equals("초대") || cmd.equals("공지")))
                        p.sendMessage(
                                Component.text(
                                        reply.text(),
                                        net.kyori.adventure.text.format.TextColor.color(0xD3D3D3)));
                });
    }

    private static String chatLine(Crew m, Component head, String sender, String body) {
        return GsonComponentSerializer.gson()
                .serialize(
                        FleetText.line("chat_prefix", m.name())
                                .append(FleetPixels.render(m.badge()))
                                .append(head)
                                .append(Component.text(sender, NamedTextColor.WHITE))
                                .append(Component.text(": " + body)));
    }

    private record Done(Reply reply, @Nullable Post post) {}

    private void joinTrip(Player p, UUID leader) {
        var parties = api.parties().orElse(null);
        UUID u = p.getUniqueId();
        if (parties == null || Bukkit.getPlayer(leader) == null) {
            p.sendMessage(FleetText.line("same_port"));
            return;
        }
        if (leader.equals(u) || parties.partyOf(u).isPresent()) {
            p.sendMessage(FleetText.line(leader.equals(u) ? "own_trip" : "in_party"));
            return;
        }
        var result = parties.invite(leader, u);
        if (result == PartyService.Result.OK
                && parties.pendingInvite(u).filter(leader::equals).isPresent())
            result = parties.accept(u);
        if (result == PartyService.Result.OK) {
            p.sendMessage(
                    FleetText.line(
                            parties.partyOf(u).isPresent() ? "party_join" : "party_pending"));
        } else {
            String key = "boss.party.error." + result.name().toLowerCase(Locale.ROOT);
            p.sendMessage(
                    api.messages().has(key)
                            ? api.messages().get(key)
                            : FleetText.line("party_fail"));
        }
    }

    private void display(Player p, Action a, FleetViews.View view) {
        if (!p.isOnline()) return;
        Crew m = view.crew();
        String cmd = a.cmd();
        if (cmd.isEmpty() || cmd.equals("정보")) {
            if (m != null)
                wiki.creeper.harbor.social.QuestActivities.signal(api, p, "activity/fleet");
            FleetViews.open(
                    p, m, a.rules(), setting("found_level", 15), setting("found_gold", 20000));
            return;
        }
        if (cmd.equals("목록") || (m != null && (cmd.equals("깃발") || cmd.equals("문양")))) {
            if (!api.flags().hasPlayer(p.getUniqueId(), "journey/crew")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        p.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/crew");
            }
        }
        if (m != null && (cmd.equals("문양") || cmd.equals("깃발"))) {
            FleetBadge badge = new FleetBadge(m);
            boolean edit = cmd.equals("문양");
            if (edit) {
                drafts.put(p.getUniqueId(), badge);
                p.sendMessage(FleetText.line("badge_help"));
            }
            badge.show(p, edit, view.rows().contains("깃발"), view.rows().contains("액자"));
            return;
        }

        int page = FleetText.PAGES.contains(cmd) ? Math.max(1, FleetPlay.quantity(a.arg())) : 1;
        p.sendMessage(
                Component.text(
                        FleetText.PAGES.contains(cmd)
                                ? FleetText.text("page", cmd, page)
                                : FleetText.text("heading", cmd),
                        NamedTextColor.AQUA));
        if (view.rows().isEmpty())
            p.sendMessage(FleetText.line(page > 1 ? "no_page" : FleetText.empty(cmd)));
        for (String row : view.rows()) {
            Component entry =
                    Component.text(row, net.kyori.adventure.text.format.TextColor.color(0xD3D3D3));
            if (cmd.equals("목록") && m == null) {
                String name = row.split(" ", 2)[0];
                if (validName(name))
                    entry =
                            entry.append(
                                    FleetBadge.link(
                                            FleetText.text("apply_btn"), "가입 " + name, true));
            }
            if (cmd.equals("초대장"))
                entry =
                        entry.append(
                                FleetBadge.link(FleetText.text("join_button"), "가입 " + row, true));
            if (cmd.equals("신청"))
                entry =
                        entry.append(FleetBadge.link(FleetText.text("accept"), "승인 " + row, true))
                                .append(
                                        FleetBadge.link(
                                                FleetText.text("decline"), "거절 " + row, true));
            p.sendMessage(entry);
        }
        if (page > 1)
            p.sendMessage(
                    FleetBadge.link(
                            "[" + FleetText.text("back") + "]", cmd + " " + (page - 1), false));
        if (view.more() && page < 99)
            p.sendMessage(
                    FleetBadge.link(
                            "[" + FleetText.text("arrow") + "]", cmd + " " + (page + 1), false));
        switch (cmd) {
            case "목록" -> p.sendMessage(FleetText.line("policy"));
            case "초대장", "신청" -> {
                if (!view.rows().isEmpty())
                    p.sendMessage(
                            FleetText.line(cmd.equals("신청") ? "review_tip" : "invitation_tip"));
            }
            case "보급고" -> {
                p.sendMessage(FleetText.line("storage_help", a.rules().daily()));
                p.sendMessage(
                        FleetBadge.link(FleetText.text("deposit_btn"), "창고 입고 ", true)
                                .append(
                                        FleetBadge.link(
                                                FleetText.text("take_btn"), "창고 출고 ", true)));
            }
            case "대화" -> p.sendMessage(FleetBadge.link(FleetText.text("write"), "채팅 ", true));
            case "원정대" ->
                    p.sendMessage(
                            view.rows().isEmpty()
                                    ? FleetBadge.link(FleetText.text("recruit_btn"), "원정 모집 ", true)
                                    : FleetBadge.link(
                                            FleetText.text("join_trip_btn"), "원정 참가", true));
            case "조회" -> {
                if (Objects.requireNonNull(m).visitors())
                    p.sendMessage(
                            FleetBadge.link(
                                    FleetText.text("visit"),
                                    "방문 " + Objects.requireNonNull(m).name(),
                                    false));
                else p.sendMessage(FleetText.line("private_dock"));
            }
            default -> {}
        }
    }
}
