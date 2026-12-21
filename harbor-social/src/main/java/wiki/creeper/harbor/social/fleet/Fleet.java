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
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.*;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.social.Social;

public final class Fleet implements Listener {
    public record Post(List<String> targets, String text) {}

    private static final Channel<Post> CHANNEL = new Channel<>("harbor:social", Post.class);
    private final Social social;
    private final HarborApi api;
    private final Map<UUID, FleetBadge> drafts = new HashMap<>();
    private final Map<UUID, Long> lastChat = new HashMap<>();
    private final boolean world;

    private static boolean enabled(String name) {
        return Bukkit.getPluginManager().isPluginEnabled("Harbor-" + name);
    }

    public Fleet(ModuleContext ctx, Social social) {
        this.social = social;
        api = social.api();
        world = enabled("World");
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
                                                    for (String target : env.payload().targets()) {
                                                        Player player =
                                                                Bukkit.getPlayer(
                                                                        UUID.fromString(target));
                                                        if (player != null)
                                                            player.sendMessage(
                                                                    Component.text(
                                                                            env.payload().text(),
                                                                            NamedTextColor.GRAY));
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
                                            ? "[" + m.name() + "] " + m.notice()
                                            : "";
                                })
                        .thenAcceptAsync(
                                msg -> {
                                    if (p.isOnline() && !msg.isEmpty()) p.sendMessage(msg);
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
                            if (cause instanceof Denied) msg = cause.getMessage();
                            else if (cause instanceof java.sql.SQLException sql
                                    && sql.getErrorCode() == 1062)
                                msg = "이미 사용 중인 이름이거나 처리한 요청입니다.";
                            else {
                                msg = "처리 중 오류가 발생했습니다.";
                                report(error);
                            }
                            if (p.isOnline()) p.sendMessage(msg);
                        },
                        social.main());
    }

    private int run(Player p, String text) {
        if (api.players().frozen(p.getUniqueId())
                || text.length() > 155
                || text.chars().anyMatch(Character::isISOControl)) return 0;
        String[] parts = text.strip().split("\\s+", 3);
        String cmd = parts[0],
                s = parts.length > 1 ? parts[1] : "",
                d = parts.length > 2 ? parts[2] : "";
        UUID u = p.getUniqueId();
        if (cmd.equals("문양저장")) return 0;
        if (cmd.equals("원정") && s.equals("모집")) {
            var party = api.parties().orElse(null);
            if (party == null
                    || party.partyOf(u).filter(team -> !team.leader().equals(u)).isPresent()) {
                p.sendMessage("출항 후 항구에서 파티장 또는 파티가 없는 선원만 모집할 수 있습니다.");
                return 0;
            }
        }
        if (cmd.equals("도움말")) {
            for (String line :
                    List.of(
                            "생성 이름 확인 · 목록 · 가입 이름 · 초대장 · 신청 · 승인/거절 닉네임",
                            "초대 닉네임 · 명단 · 직책 닉네임 견습|선원|항해사|부선장",
                            "모집 자유|승인|초대 · 소개/공지 내용 · 채팅 내용 · 대화",
                            "부두 · 공개 켜기|끄기 · 방문/응원 선단명 · 순위 · 축제",
                            "의뢰 · 수족관 · 보급고 · 창고 입고|출고 수량 · 기록",
                            "상점 · 버프 · 문양 · 색 #RRGGBB · 깃발 · 원정대",
                            "원정 모집 목적지 · 원정 참가|종료 · 위임 닉네임 확인",
                            "추방 닉네임 사유 · 승계 확인 · 탈퇴 · 해산 예약|취소|확정")) p.sendMessage("/선단 " + line);
        } else if (List.of("추출", "지우개", "칸", "색", "초기화", "되돌리기", "저장").contains(cmd)) {
            FleetBadge badge = drafts.get(u);
            if (badge == null) p.sendMessage("먼저 /선단 문양 을 열어 주세요.");
            else if (cmd.equals("저장")) execute(p, "문양저장", badge.grid, badge.id.toString(), null);
            else badge.edit(p, cmd, (s + " " + d).trim());
        } else if (List.of("조회", "초대", "승인", "거절", "추방", "위임", "직책").contains(cmd)) {
            if (s.isBlank()) p.sendMessage("닉네임을 입력해 주세요.");
            else social.resolve(p, s, ref -> execute(p, cmd, ref.name(), d, ref.uuid()));
        } else if (cmd.equals("상점") && s.isEmpty()) options(p, "상점 미끼 5", "상점 깃발 30", "상점 액자 20");
        else if (cmd.equals("버프") && s.isEmpty()) {
            p.sendMessage(
                    "Lv.3 · 항해사 이상 · 보급점 "
                            + rules().cost()
                            + "점 · "
                            + rules().duration()
                            + "분간 2배");
            options(p, "버프 순풍 경험치", "버프 만선 주화", "버프 보급 보급품");
        } else execute(p, cmd, s, d, null);
        return 1;
    }

    private void options(Player p, String... items) {
        Component line = Component.empty();
        for (String option : items)
            line =
                    line.append(
                            FleetBadge.link(
                                    "[" + option + "] ",
                                    option.substring(0, option.lastIndexOf(' ')),
                                    true));
        p.sendMessage(line);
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
        if (port == null && !cmd.equals("채팅")) {
            p.sendMessage("출항 후 항구에서 이용해 주세요.");
            return;
        }
        if (cmd.equals("생성") && port != null) {
            int min = setting("found_level", 15), amount = setting("found_gold", 20000);
            if (!validName(s)) {
                p.sendMessage("한글·영문·숫자·밑줄 2~10자 /선단 생성 이름");
                return;
            }
            if (api.players().get(p).level() < min) {
                p.sendMessage("직업 Lv." + min + "부터 창설할 수 있습니다. /직업 명령어로 확인하세요.");
                return;
            }
            if (!d.equals("확인")) {
                p.sendMessage(
                        FleetBadge.link(
                                "[" + amount + "골드로 " + s + " 창설 확인]", "생성 " + s + " 확인", true));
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
                                            ? s + " 선단을 창설했습니다. /선단 부두"
                                            : "창설 실패 · 골드, 이름 중복, 가입 상태를 확인하세요.");
                    });
            return;
        }
        if (cmd.equals("채팅")) {
            if (a.now() - lastChat.getOrDefault(u, 0L) < 900) return;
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
                                                "다른 선원이 문양을 바꿨어요. 편집기를 다시 여세요.");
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
                                                        ? "초대를 받았어요. /선단 가입 " + m.name()
                                                        : cmd.equals("채팅") || cmd.equals("공지")
                                                                ? (s + " " + d).trim()
                                                                : reply.text();
                                        post =
                                                new Post(
                                                        targets,
                                                        "[" + m.name() + " · " + cmd + "] " + sender
                                                                + "  " + body);
                                    }
                                    return new Done(reply, post);
                                }),
                done -> {
                    Reply reply = done.reply();
                    if (port != null && reply.refresh() >= 0) port.refresh(reply.refresh());
                    if (done.post() != null) api.bus().publish(CHANNEL, done.post());
                    if (mail != null) api.mail().ifPresent(service -> service.notifyArrived(u));
                    if (!p.isOnline()) return;
                    if (cmd.equals("문양저장")) drafts.remove(u, draft);
                    if (port != null && reply.visit() != null) port.visit(p, reply.visit());
                    if (reply.leader() != null) joinTrip(p, reply.leader());
                    if (!reply.text().isEmpty()
                            && (done.post() == null || cmd.equals("초대") || cmd.equals("공지")))
                        p.sendMessage(Component.text(reply.text(), NamedTextColor.GRAY));
                });
    }

    private record Done(Reply reply, @Nullable Post post) {}

    private void joinTrip(Player p, UUID leader) {
        var parties = api.parties().orElse(null);
        UUID u = p.getUniqueId();
        if (parties == null
                || Bukkit.getPlayer(leader) == null
                || leader.equals(u)
                || parties.partyOf(u).isPresent()) {
            p.sendMessage("같은 항구에서 파티가 없는 선원이 참가할 수 있습니다.");
            return;
        }
        var result = parties.invite(leader, u);
        if (result == PartyService.Result.OK
                && parties.pendingInvite(u).filter(leader::equals).isPresent())
            result = parties.accept(u);
        p.sendMessage(
                result == PartyService.Result.OK
                        ? "원정 초대를 처리했습니다. /파티 로 확인하세요."
                        : "파티장과 인원, 전투 상태를 확인해 주세요.");
    }

    private void display(Player p, Action a, FleetViews.View view) {
        if (!p.isOnline()) return;
        Crew m = view.crew();
        String cmd = a.cmd();
        if (cmd.isEmpty() || cmd.equals("정보")) {
            FleetViews.open(
                    p, m, a.rules(), setting("found_level", 15), setting("found_gold", 20000));
            return;
        }
        if (m != null && (cmd.equals("문양") || cmd.equals("깃발"))) {
            FleetBadge badge = new FleetBadge(m);
            boolean edit = cmd.equals("문양");
            if (edit) drafts.put(p.getUniqueId(), badge);
            badge.show(p, edit, view.rows().contains("깃발"), view.rows().contains("액자"));
            return;
        }
        p.sendMessage(Component.text("선단 · " + cmd, NamedTextColor.AQUA));
        if (view.rows().isEmpty()) p.sendMessage("표시할 내용이 없습니다.");
        for (String row : view.rows()) p.sendMessage(Component.text(row, NamedTextColor.GRAY));
        if (view.rows().size() == 10)
            p.sendMessage(
                    FleetBadge.link(
                            "[다음]",
                            cmd + " " + (Math.max(1, FleetPlay.quantity(a.arg())) + 1),
                            false));
        switch (cmd) {
            case "대화" -> p.sendMessage(FleetBadge.link("[글쓰기]", "채팅 ", true));
            case "원정대" ->
                    p.sendMessage(
                            FleetBadge.link("[모집] ", "원정 모집 ", true)
                                    .append(FleetBadge.link("[참가]", "원정 참가", false)));
            case "조회" ->
                    p.sendMessage(
                            FleetBadge.link(
                                    "[부두 방문]", "방문 " + Objects.requireNonNull(m).name(), false));
            case "보급고" ->
                    p.sendMessage(
                            FleetBadge.link("[입고] ", "창고 입고 ", true)
                                    .append(
                                            FleetBadge.link(
                                                    "[출고 · 보급품 1개당 지렁이 1개]", "창고 출고 ", true)));
            default -> {}
        }
    }
}
