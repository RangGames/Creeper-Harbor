package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.gui.PortMenu;
import wiki.creeper.harbor.core.gui.PortMenu.Frame;

final class FleetViews {
    private FleetViews() {}

    static final Set<String> READ =
            Set.of(
                    "", "정보", "목록", "가입 검토", "순위", "초대장", "신청", "보낸초대", "내신청", "조회", "명단", "대화",
                    "기록", "수족관", "혜택", "기여도", "증표", "의뢰", "깃발", "문양", "원정대", "보급고");

    static final Set<String> FORMS =
            Set.of(
                    "초대", "버프", "모집", "공개", "탈퇴", "승계", "해산", "원정 모집", "공지", "소개", "채팅", "축제 확인",
                    "운영");

    sealed interface Entry permits Person, Listing, FleetRequests.Request {
        String name();
    }

    record Person(UUID id, String name, int grade, long credit, long since) implements Entry {
        FleetManagement management(Crew actor) {
            return new FleetManagement(
                    actor.id(),
                    id,
                    actor.rank(),
                    grade,
                    since,
                    actor.closing() != 0,
                    actor.since());
        }
    }

    record Listing(
            UUID id,
            String name,
            String policy,
            boolean visitors,
            boolean festival,
            String intro,
            long invitation)
            implements Entry {
        // An "apply" button may not become an instant join after a policy change or a new invite.
        boolean canApply(String target, String currentPolicy, boolean invited) {
            return target.equals(name)
                    && currentPolicy.equals(policy)
                    && (policy.equals("자유") || (policy.equals("승인") && !invited));
        }

        void verify(Connection c, Action a) throws SQLException {
            String mode =
                    one(
                            c,
                            "SELECT admission FROM social_fleet WHERE id=? AND name=? AND NOT closed AND dissolve_at=0 FOR UPDATE",
                            id,
                            name);
            boolean invited =
                    policy.equals("승인") && FleetRequests.expiry(c, id, a.who(), true) > a.now();
            require(canApply(a.arg(), mode, invited), FleetText.text("ui_listing_changed"));
        }
    }

    record View(
            @Nullable Crew crew,
            List<String> rows,
            boolean more,
            Map<String, String> tickets,
            List<Entry> entries) {
        View(@Nullable Crew crew, List<String> rows, boolean more, Map<String, String> tickets) {
            this(crew, rows, more, tickets, List.of());
        }

        View(@Nullable Crew crew, List<String> rows, boolean more) {
            this(crew, rows, more, Map.of());
        }

        View(@Nullable Crew crew, List<String> rows) {
            this(crew, rows, false);
        }

        static View page(@Nullable Crew crew, List<String> rows, boolean reverse) {
            var first = List.copyOf(rows.subList(0, Math.min(10, rows.size())));
            return new View(crew, reverse ? first.reversed() : first, rows.size() > 10);
        }

        static View choices(@Nullable Crew crew, List<Entry> entries) {
            var first = List.copyOf(entries.subList(0, Math.min(10, entries.size())));
            Map<String, String> tickets = new HashMap<>();
            for (Entry entry : first)
                if (entry instanceof FleetRequests.Request r) tickets.put(r.name(), r.ticket());
            return new View(
                    crew,
                    first.stream().map(Entry::name).toList(),
                    entries.size() > 10,
                    Map.copyOf(tickets),
                    first);
        }
    }

    private static View listings(Connection c, Action a, @Nullable Crew crew, int offset)
            throws SQLException {
        List<Entry> entries = new ArrayList<>();
        boolean named = a.cmd().equals("가입 검토");
        try (var ps =
                        prepare(
                                c,
                                """
                SELECT f.id,f.name,f.admission,f.visitors,f.festival_end>?,f.intro,COALESCE(r.expiry,0)
                FROM social_fleet f LEFT JOIN social_fleet_request r
                  ON r.fleet=f.id AND r.uuid=? AND r.invite AND r.expiry>?
                WHERE NOT f.closed AND f.dissolve_at=0 AND (? OR f.name=?)
                ORDER BY f.festival_end>? DESC,f.xp DESC,f.name LIMIT 11 OFFSET ?
                """,
                                a.now(),
                                a.who(),
                                a.now(),
                                !named,
                                a.arg(),
                                a.now(),
                                offset);
                var row = ps.executeQuery()) {
            while (row.next())
                entries.add(
                        new Listing(
                                row.getObject(1, UUID.class),
                                row.getString(2),
                                row.getString(3),
                                row.getBoolean(4),
                                row.getBoolean(5),
                                row.getString(6),
                                row.getLong(7)));
        }
        if (named) {
            require(crew == null, FleetText.text("member"));
            require(!entries.isEmpty(), FleetText.text("no_name", a.arg()));
        }
        return View.choices(crew, entries);
    }

    private static @Nullable Crew lookup(Connection c, Action a) throws SQLException {
        return get(c, a.target() != null ? a.target() : a.who(), a.cmd().equals("의뢰"));
    }

    static View load(Connection c, Action a) throws SQLException {
        return load(c, a, lookup(c, a));
    }

    static View menu(Connection c, Action a) throws SQLException {
        Crew m = lookup(c, a);
        // Only show the destination controls when there is no crew. Do not load history.
        if (a.cmd().equals("대화") && m == null) return new View(null, List.of());
        return load(c, a, m);
    }

    private static View load(Connection c, Action a, @Nullable Crew m) throws SQLException {
        String cmd = a.cmd();
        int week = week(a.day());
        int offset = Math.max(0, FleetPlay.quantity(a.arg()) - 1) * 10;
        if (cmd.equals("목록")) return listings(c, a, m, offset);
        if (cmd.equals("가입 검토")) return listings(c, a, m, 0);
        if (cmd.equals("순위"))
            return View.page(
                    m,
                    lines(
                            c,
                            "SELECT CONCAT(f.name,' · 활동 ',SUM(t.amount),' · 응원 ',(SELECT COUNT(*) FROM social_fleet_like l WHERE l.fleet=f.id AND week_id=?)) FROM social_fleet f JOIN social_fleet_count t ON t.fleet=f.id WHERE NOT f.closed AND t.day_id BETWEEN ? AND ? AND t.task NOT IN ('출고','주간성장') GROUP BY f.id,f.name ORDER BY SUM(t.amount) DESC,f.name LIMIT 11 OFFSET ?",
                            week,
                            week,
                            week + 6,
                            offset),
                    false);
        if (FleetRequests.INBOX.contains(cmd)) return FleetRequests.inbox(c, a, m, offset);
        if (cmd.isEmpty() || cmd.equals("정보")) return new View(m, List.of());
        if (m == null)
            throw new Denied(
                    a.target() != null
                            ? FleetText.text("no_target", a.arg())
                            : FleetText.text("not_member"));
        UUID id = m.id();
        if (FORMS.contains(cmd)) return new View(m, List.of());
        if (cmd.equals("명단")) {
            List<Entry> entries = new ArrayList<>();
            try (var ps =
                            prepare(
                                    c,
                                    "SELECT p.uuid,p.name,t.grade,t.credit,t.joined_at FROM social_crew t JOIN players p ON p.uuid=t.uuid WHERE fleet=? ORDER BY grade DESC,credit DESC,p.name LIMIT 11 OFFSET ?",
                                    id,
                                    offset);
                    var row = ps.executeQuery()) {
                while (row.next()) {
                    entries.add(
                            new Person(
                                    row.getObject(1, UUID.class),
                                    row.getString(2),
                                    row.getInt(3),
                                    row.getLong(4),
                                    row.getTimestamp(5).getTime()));
                }
            }
            return View.choices(m, entries);
        }
        if (cmd.equals("원정대")) {
            try (var ps =
                            prepare(
                                    c,
                                    "SELECT t.destination,p.name,t.expiry,t.leader FROM social_fleet_trip t JOIN players p ON p.uuid=t.leader JOIN social_crew m ON m.fleet=t.fleet AND m.uuid=t.leader WHERE t.fleet=? AND m.grade>=2 AND t.expiry>?",
                                    id,
                                    a.now());
                    var row = ps.executeQuery()) {
                if (!row.next()) return new View(m, List.of());
                long expiry = row.getLong(3);
                return new View(
                        m,
                        List.of(
                                FleetText.text(
                                        "trip_line",
                                        row.getString(1),
                                        row.getString(2),
                                        1 + (expiry - a.now() - 1) / 60000)),
                        false,
                        Map.of(
                                "trip",
                                FleetRequests.token(id, expiry),
                                "leader",
                                row.getString(4)));
            }
        }
        List<String> rows =
                switch (cmd) {
                    case "조회" ->
                            List.of(
                                    FleetText.text(
                                            "profile",
                                            a.arg(),
                                            m.name(),
                                            RANKS.get(m.rank()),
                                            m.policy()),
                                    m.intro().isBlank() ? FleetText.text("no_intro") : m.intro());
                    case "대화", "기록" -> {
                        boolean chat = cmd.equals("대화");
                        var list =
                                lines(
                                        c,
                                        "SELECT CONCAT(DATE_FORMAT(t.created_at,'%m/%d %H:%i'),' ',p.name,' · ',IF(t.kind='채팅','',CONCAT(t.kind,' ')),t.detail) FROM social_fleet_log t JOIN players p ON p.uuid=t.actor WHERE t.fleet=? AND (t.kind='채팅')=? AND (?=0 OR (t.created_at>=(SELECT joined_at FROM social_crew WHERE uuid=?) AND NOT EXISTS(SELECT 1 FROM social_block b WHERE (b.owner=? AND b.target=t.actor) OR (b.target=? AND b.owner=t.actor)))) ORDER BY t.id DESC LIMIT 11 OFFSET ?",
                                        id,
                                        chat,
                                        chat,
                                        a.who(),
                                        a.who(),
                                        a.who(),
                                        offset);
                        yield list;
                    }
                    case "보급고" -> {
                        long used = FleetPlay.earned(c, id, a.who(), a.day(), "출고");
                        yield List.of(
                                FleetText.text("stock_info", m.cargo(), m.stock()),
                                FleetText.text(
                                        "daily_info", used, Math.max(0, a.rules().daily() - used)));
                    }
                    case "수족관" -> {
                        require(
                                level(m.xp(), a.rules().step()) >= 4,
                                FleetText.text("tank_locked", level(m.xp(), a.rules().step())));
                        yield lines(
                                c,
                                "SELECT CONCAT(label,' · 최초 ',p.name,' · 최대 ',ROUND(cm,1),'cm ',b.name) FROM social_fleet_tank t JOIN players p ON p.uuid=t.first_owner JOIN players b ON b.uuid=t.best_owner WHERE fleet=? ORDER BY cm DESC,species LIMIT 11 OFFSET ?",
                                id,
                                offset);
                    }
                    case "의뢰", "증표", "혜택", "기여도" -> FleetRewards.info(c, m, a);
                    case "문양" -> {
                        require(m.rank() >= 3, FleetText.text("edit_rank"));
                        yield List.of();
                    }
                    default ->
                            lines(
                                    c,
                                    "SELECT feature FROM social_fleet_unlock WHERE fleet=? AND feature IN ('깃발','액자')",
                                    id);
                };
        return FleetText.PAGES.contains(cmd)
                ? View.page(m, rows, cmd.equals("대화") || cmd.equals("기록"))
                : new View(m, rows);
    }

    static void button(
            PortMenu menu,
            Player p,
            int slot,
            int width,
            int height,
            Material icon,
            String label,
            String hint,
            String cmd) {
        menu.area(
                slot,
                width,
                height,
                MenuIcons.of(
                        icon,
                        Component.text(label, NamedTextColor.AQUA),
                        List.of(Component.text(hint, NamedTextColor.GRAY))),
                e ->
                        menu.afterClick(
                                p,
                                () -> {
                                    p.closeInventory();
                                    FleetDecision.open(p, cmd);
                                }));
    }

    /** Name entry is also available when the target is offline or not in the visible list. */
    static boolean prompt(Player p, String cmd, Consumer<String> submit) {
        String key =
                switch (cmd) {
                    case "생성" -> "name";
                    case "가입" -> "hint_4";
                    case "방문" -> "hint_3";
                    case "조회" -> "help_0_4";
                    case "응원" -> "help_0_6";
                    default -> "";
                };
        if (key.isEmpty()) return false;
        if (!FleetDecision.available(p)) return true;
        var dialogs = Harbor.api().dialogs().afterRegistration();
        String back = cmd.equals("가입") || cmd.equals("응원") ? "목록" : "";
        var title = FleetText.line("ui_title", cmd);
        boolean player = cmd.equals("조회");
        int limit = player ? 16 : 10;
        dialogs.input(
                p,
                title,
                List.of(FleetText.line(key)),
                FleetText.line(player ? "player_input" : "name_input"),
                "",
                limit,
                false,
                FleetText.line(cmd.equals("생성") ? "creation_review" : "dialog_confirm"),
                FleetText.line("dialog_cancel"),
                value -> {
                    if (!FleetDecision.available(p)) return;
                    if (!input(cmd, value, limit)) {
                        dialogs.notice(
                                p,
                                title,
                                List.of(FleetText.line(player ? "ui_bad_player" : "name")),
                                FleetText.line("ui_again"),
                                () -> prompt(p, cmd, submit));
                        return;
                    }
                    submit.accept(value);
                },
                () -> FleetDecision.open(p, back));
        return true;
    }

    static boolean input(String cmd, String value, int limit) {
        if (value.isBlank()
                || value.length() > limit
                || value.chars().anyMatch(Character::isISOControl)) return false;
        return switch (cmd) {
            case "공지", "소개", "원정 모집", "채팅" -> true;
            case "초대", "조회" -> value.matches("[A-Za-z0-9_]{1,16}");
            case "가입", "방문", "생성", "응원" -> validName(value);
            default -> false;
        };
    }

    static PortMenu open(Player p, @Nullable Crew m, Params cfg, int min, int price) {
        String requirement =
                "직업 Lv." + min + " 이상  ·  " + String.format(Locale.ROOT, "%,d", price) + "골드";
        PortMenu menu;
        if (m == null) {
            menu = new PortMenu(Frame.FLEET_GUEST, "", "창설 조건   " + requirement);
        } else {
            boolean officer = m.rank() >= 3;
            menu =
                    new PortMenu(
                            officer ? Frame.FLEET_OFFICER : Frame.FLEET_MEMBER,
                            PortMenu.heading(
                                    m.name(),
                                    "선단 Lv."
                                            + level(m.xp(), cfg.step())
                                            + "  ·  "
                                            + RANKS.get(m.rank())),
                            officer ? "" : "내 기여도  " + m.credit() + "    ·    선단 주화  " + m.coins());
        }
        button(menu, p, 46, 2, 1, Material.COMPASS, "선단 목록", FleetText.text("hint_0"), "목록");
        button(menu, p, 48, 2, 1, Material.GOLD_INGOT, "주간 순위", FleetText.text("hint_1"), "순위");
        button(menu, p, 50, 2, 1, Material.WRITABLE_BOOK, "사용 안내", FleetText.text("hint_2"), "도움말");
        button(menu, p, 52, 2, 1, Material.OAK_BOAT, "부두 방문", FleetText.text("hint_3"), "방문");
        if (m == null) {
            button(menu, p, 9, 3, 2, Material.OAK_SIGN, "선단 창설", requirement, "생성");
            button(menu, p, 12, 3, 2, Material.MAP, "가입 신청", FleetText.text("hint_4"), "목록");
            button(menu, p, 15, 3, 2, Material.PAPER, "초대장", FleetText.text("hint_5"), "초대장");
        } else {
            int lv = level(m.xp(), cfg.step());
            long now = System.currentTimeMillis();
            String buff = m.festival() > now ? "축제" : m.until() > now ? m.buff() : "없음";
            button(
                    menu,
                    p,
                    0,
                    9,
                    1,
                    Material.BELL,
                    "Lv." + lv + " " + LEVELS.get(lv - 1) + " · 경험치 " + m.xp(),
                    m.closing() > 0 ? "해산 예약 중" : m.notice().isBlank() ? "공지 없음" : m.notice(),
                    "명단");
            button(
                    menu,
                    p,
                    10,
                    2,
                    1,
                    Material.OAK_BOAT,
                    "선단 부두",
                    size(lv) + "×" + size(lv) + " · " + (m.visitors() ? "공개" : "선단 전용"),
                    "부두");
            button(
                    menu,
                    p,
                    12,
                    2,
                    1,
                    Material.PLAYER_HEAD,
                    "선원 명단",
                    LIMITS.get(lv - 1) + "명 정원 · " + m.policy(),
                    "명단");
            button(
                    menu,
                    p,
                    14,
                    2,
                    1,
                    Material.NAUTILUS_SHELL,
                    "선단 대화",
                    FleetText.text("hint_6"),
                    "대화");
            button(menu, p, 16, 2, 1, Material.BOOK, "공동 의뢰", "내 기여도 " + m.credit(), "의뢰");
            button(
                    menu,
                    p,
                    19,
                    2,
                    1,
                    Material.BARREL,
                    "공동 창고",
                    FleetText.text("store_hint", m.stock(), m.cargo()),
                    "보급고");
            button(
                    menu,
                    p,
                    21,
                    2,
                    1,
                    Material.TROPICAL_FISH_BUCKET,
                    "수족관",
                    FleetText.text("hint_7"),
                    "수족관");
            button(
                    menu,
                    p,
                    23,
                    2,
                    1,
                    Material.EMERALD,
                    "상점",
                    FleetText.text("coins_hint", m.coins()),
                    "상점");
            button(
                    menu,
                    p,
                    25,
                    2,
                    1,
                    Material.WHITE_BANNER,
                    "선단 깃발",
                    FleetText.text("hint_8"),
                    "깃발");
            button(menu, p, 28, 2, 1, Material.FILLED_MAP, "원정대", FleetText.text("hint_9"), "원정대");
            button(
                    menu,
                    p,
                    30,
                    2,
                    1,
                    Material.BLAZE_POWDER,
                    "선단 버프",
                    FleetText.text("buff_hint", buff, m.supplies(), cfg.cost()),
                    "버프");
            button(menu, p, 32, 2, 1, Material.CLOCK, "선단 기록", FleetText.text("hint_10"), "기록");
            button(
                    menu,
                    p,
                    34,
                    2,
                    1,
                    Material.FIREWORK_ROCKET,
                    "부두 축제",
                    FleetText.text("hint_11"),
                    "축제 확인");
            if (m.rank() >= 3) {
                button(
                        menu,
                        p,
                        37,
                        2,
                        1,
                        Material.PAPER,
                        "가입 신청서",
                        FleetText.text("hint_12"),
                        "신청");
                button(menu, p, 39, 2, 1, Material.BRUSH, "문양 편집", FleetText.text("hint_13"), "문양");
                button(
                        menu,
                        p,
                        41,
                        2,
                        1,
                        Material.FEATHER,
                        "공지 작성",
                        FleetText.text("hint_14"),
                        "공지");
                button(
                        menu,
                        p,
                        43,
                        2,
                        1,
                        Material.SPYGLASS,
                        "선원 초대",
                        FleetText.text("hint_15"),
                        "초대");
            }
        }
        menu.guide(GuideTopic.FLEET).open(p);
        return menu;
    }
}
