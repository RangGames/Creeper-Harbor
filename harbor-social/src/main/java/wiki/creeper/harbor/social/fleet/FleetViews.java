package wiki.creeper.harbor.social.fleet;

import static wiki.creeper.harbor.social.fleet.FleetRules.*;
import static wiki.creeper.harbor.social.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.gui.PortMenu;
import wiki.creeper.harbor.core.gui.PortMenu.Frame;

final class FleetViews {
    private FleetViews() {}

    static final Set<String> READ =
            Set.of(
                    "", "정보", "목록", "순위", "초대장", "신청", "조회", "명단", "대화", "기록", "수족관", "의뢰", "깃발",
                    "문양", "원정대", "보급고");

    record View(@Nullable Crew crew, List<String> rows) {}

    static View load(Connection c, Action a) throws SQLException {
        String cmd = a.cmd();
        int week = week(a.day());
        Crew m = get(c, a.target() != null ? a.target() : a.who(), false);
        int offset = Math.max(0, FleetPlay.quantity(a.arg()) - 1) * 10;
        if (cmd.equals("목록"))
            return new View(
                    m,
                    lines(
                            c,
                            "SELECT CONCAT(name,' · ',admission,IF(visitors,' · 공개',''),IF(festival_end>?,' · 축제',''),' ',intro) FROM social_fleet WHERE NOT closed AND dissolve_at=0 ORDER BY festival_end>? DESC,xp DESC,name LIMIT 10 OFFSET ?",
                            a.now(),
                            a.now(),
                            offset));
        if (cmd.equals("순위"))
            return new View(
                    m,
                    lines(
                            c,
                            "SELECT CONCAT(f.name,' · 활동 ',SUM(t.amount),' · 응원 ',(SELECT COUNT(*) FROM social_fleet_like l WHERE l.fleet=f.id AND week_id=?)) FROM social_fleet f JOIN social_fleet_count t ON t.fleet=f.id WHERE NOT f.closed AND t.day_id BETWEEN ? AND ? AND t.task<>'출고' GROUP BY f.id,f.name ORDER BY SUM(t.amount) DESC,f.name LIMIT 10 OFFSET ?",
                            week,
                            week,
                            week + 6,
                            offset));
        if (cmd.equals("초대장"))
            return new View(
                    m,
                    lines(
                            c,
                            "SELECT f.name FROM social_fleet_request r JOIN social_fleet f ON f.id=r.fleet WHERE r.uuid=? AND invite=1 AND expiry>? AND NOT f.closed",
                            a.who(),
                            a.now()));
        if (cmd.isEmpty() || cmd.equals("정보")) return new View(m, List.of());
        if (m == null) throw new Denied("소속된 선단이 없어요.");
        UUID id = m.id();
        List<String> rows =
                switch (cmd) {
                    case "조회" ->
                            List.of(m.name() + " · " + RANKS.get(m.rank()) + " · " + m.intro());
                    case "명단" ->
                            lines(
                                    c,
                                    "SELECT CONCAT(p.name,' · ',ELT(grade+1,'견습','선원','항해사','부선장','선장'),' · 기여 ',credit) FROM social_crew t JOIN players p ON p.uuid=t.uuid WHERE fleet=? ORDER BY grade DESC,credit DESC,p.name LIMIT 10 OFFSET ?",
                                    id,
                                    offset);
                    case "신청" -> {
                        require(m.rank() >= 3, "부선장 이상 전용입니다.");
                        yield lines(
                                c,
                                "SELECT p.name FROM social_fleet_request t JOIN players p ON p.uuid=t.uuid WHERE fleet=? AND invite=0 AND expiry>? LIMIT 10 OFFSET ?",
                                id,
                                a.now(),
                                offset);
                    }
                    case "대화", "기록" -> {
                        boolean chat = cmd.equals("대화");
                        var list =
                                lines(
                                        c,
                                        "SELECT CONCAT(DATE_FORMAT(t.created_at,'%m/%d %H:%i'),' ',p.name,' · ',t.kind,' ',t.detail) FROM social_fleet_log t JOIN players p ON p.uuid=t.actor WHERE t.fleet=? AND (t.kind='채팅')=? AND (?=0 OR (t.created_at>=(SELECT joined_at FROM social_crew WHERE uuid=?) AND NOT EXISTS(SELECT 1 FROM social_block b WHERE (b.owner=? AND b.target=t.actor) OR (b.target=? AND b.owner=t.actor)))) ORDER BY t.id DESC LIMIT 10 OFFSET ?",
                                        id,
                                        chat,
                                        chat,
                                        a.who(),
                                        a.who(),
                                        a.who(),
                                        offset);
                        yield list.reversed();
                    }
                    case "보급고" ->
                            List.of(
                                    "개인 보급품 "
                                            + m.cargo()
                                            + " · 공동 "
                                            + m.stock()
                                            + " · 오늘 출고 "
                                            + FleetPlay.earned(c, id, a.who(), a.day(), "출고")
                                            + "/"
                                            + a.rules().daily());
                    case "수족관" -> {
                        require(
                                level(m.xp(), a.rules().step()) >= 4,
                                "Lv.4부터 직접 낚은 어종이 자동으로 전시됩니다.");
                        yield lines(
                                c,
                                "SELECT CONCAT(label,' · 최초 ',p.name,' · 최대 ',ROUND(cm,1),'cm ',b.name) FROM social_fleet_tank t JOIN players p ON p.uuid=t.first_owner JOIN players b ON b.uuid=t.best_owner WHERE fleet=? ORDER BY cm DESC,species LIMIT 10 OFFSET ?",
                                id,
                                offset);
                    }
                    case "의뢰" -> {
                        List<String> list = new ArrayList<>();
                        for (String task : new TreeSet<>(TASKS.keySet()))
                            list.add(
                                    task
                                            + " "
                                            + FleetPlay.count(c, id, week, week + 6, task)
                                            + "/"
                                            + TASKS.get(task));
                        list.add(
                                "월요일 초기화 · 달성 시 경험치와 보급점 +25 · 개인 종목별 하루 " + a.rules().cap() + "회");
                        yield list;
                    }
                    case "원정대" ->
                            lines(
                                    c,
                                    "SELECT CONCAT(destination,' · ',p.name) FROM social_fleet_trip t JOIN players p ON p.uuid=t.leader WHERE fleet=? AND expiry>?",
                                    id,
                                    a.now());
                    case "문양" -> {
                        require(m.rank() >= 3, "부선장 이상만 편집할 수 있습니다.");
                        yield List.of();
                    }
                    default ->
                            lines(
                                    c,
                                    "SELECT feature FROM social_fleet_unlock WHERE fleet=? AND feature IN ('깃발','액자')",
                                    id);
                };
        return new View(m, rows);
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
                                    if (cmd.endsWith(" "))
                                        p.sendMessage(
                                                FleetBadge.link("[ " + label + " 입력 ]", cmd, true));
                                    else p.performCommand("선단 " + cmd);
                                }));
    }

    static void open(Player p, @Nullable Crew m, Params cfg, int min, int price) {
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
        button(menu, p, 46, 2, 1, Material.COMPASS, "선단 목록", "모집 중인 선단과 공개 부두", "목록");
        button(menu, p, 48, 2, 1, Material.GOLD_INGOT, "주간 순위", "월요일마다 초기화", "순위");
        button(menu, p, 50, 2, 1, Material.WRITABLE_BOOK, "사용 안내", "선단 명령어 모음", "도움말");
        button(menu, p, 52, 2, 1, Material.OAK_BOAT, "부두 방문", "공개 선단의 이름 입력", "방문 ");
        if (m == null) {
            button(menu, p, 9, 3, 2, Material.OAK_SIGN, "선단 창설", requirement, "생성 ");
            button(menu, p, 12, 3, 2, Material.MAP, "가입 신청", "선단 이름 입력", "가입 ");
            button(menu, p, 15, 3, 2, Material.PAPER, "초대장", "받은 초대 확인", "초대장");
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
            button(menu, p, 14, 2, 1, Material.NAUTILUS_SHELL, "선단 대화", "소라톡 · 최근 대화", "대화");
            button(menu, p, 16, 2, 1, Material.BOOK, "공동 의뢰", "내 기여도 " + m.credit(), "의뢰");
            button(menu, p, 19, 2, 1, Material.BARREL, "공동 창고", "Lv.2 · 재고 " + m.stock(), "보급고");
            button(
                    menu,
                    p,
                    21,
                    2,
                    1,
                    Material.TROPICAL_FISH_BUCKET,
                    "수족관",
                    "Lv.4 · 어종별 최고 기록",
                    "수족관");
            button(menu, p, 23, 2, 1, Material.EMERALD, "상점", m.coins() + "주화", "상점");
            button(menu, p, 25, 2, 1, Material.WHITE_BANNER, "선단 깃발", "8×8 RGB 문양", "깃발");
            button(menu, p, 28, 2, 1, Material.FILLED_MAP, "원정대", "파티 모집 · 참가", "원정대");
            button(
                    menu,
                    p,
                    30,
                    2,
                    1,
                    Material.BLAZE_POWDER,
                    "선단 버프",
                    "Lv.3 · " + buff + " · 보급점 " + m.supplies(),
                    "버프");
            button(menu, p, 32, 2, 1, Material.CLOCK, "선단 기록", "창고와 운영 내역", "기록");
            button(
                    menu,
                    p,
                    34,
                    2,
                    1,
                    Material.FIREWORK_ROCKET,
                    "부두 축제",
                    "Lv.5 · 주 1회 경험치 2배",
                    "축제 ");
            if (m.rank() >= 3) {
                button(menu, p, 37, 2, 1, Material.PAPER, "가입 신청서", "승인 또는 거절", "신청");
                button(menu, p, 39, 2, 1, Material.BRUSH, "문양 편집", "색상·추출·되돌리기", "문양");
                button(menu, p, 41, 2, 1, Material.FEATHER, "공지 작성", "60자 이내", "공지 ");
                button(menu, p, 43, 2, 1, Material.SPYGLASS, "선원 초대", "닉네임 입력", "초대 ");
            }
        }
        menu.open(p);
    }
}
