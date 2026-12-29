package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.*;

final class FleetRewards {
    private FleetRewards() {}

    record Good(int price, int level, String label, String key, int amount) {}

    static final Map<String, Good> GOODS =
            Map.of(
                    "야광미끼", new Good(50, 2, "야광 미끼 10개", "item/bait/glow", 10),
                    "수리키트", new Good(100, 2, "선박 수리 키트", "item/boat/repair_kit", 1),
                    "결정", new Good(200, 2, "심해 결정 5개", "item/material/deep_crystal", 5),
                    "조각상", new Good(500, 2, "닻 조각상", "furniture/anchor_statue", 1),
                    "칭호", new Good(1000, 2, "바다의 동료", "title/fleet_mate", 1),
                    "물결", new Good(2000, 2, "선단의 청록 물결", "cosmetic/fleet_glow", 1),
                    "가로등", new Good(0, 7, "부두 가로등", "furniture/dock_lamp", 1),
                    "전설보상", new Good(0, 10, "전설의 항해사 · 세로 깃발", "furniture/japanese_flag", 1));

    static List<String> options() {
        return List.of("야광미끼", "수리키트", "결정", "조각상", "칭호", "물결", "가로등", "전설보상", "미끼", "깃발", "액자");
    }

    static void apply(ModifierService service, UUID id, int lv) {
        String source = "fleet:level";
        service.removeSource(id, source);
        var end = Instant.now().plusSeconds(100);
        if (lv >= 2)
            service.add(
                    id,
                    Modifier.multiply(
                                    StatKey.of("fleet_fishing_exp"), lv >= 9 ? 1.05 : 1.02, source)
                            .until(end));
        if (lv >= 5)
            service.add(
                    id, Modifier.multiply(StatKey.of("fleet_ship_repair"), .95, source).until(end));
        if (lv >= 6)
            service.add(
                    id,
                    Modifier.add(StatKey.of("sell_price"), lv >= 10 ? .05 : .02, source)
                            .until(end));
        if (lv >= 7)
            service.add(id, Modifier.add(StatKey.of("bait_save_chance"), .03, source).until(end));
        if (lv >= 8)
            service.add(id, Modifier.multiply(StatKey.of("boat_damage"), .95, source).until(end));
    }

    static @Nullable SqlConsumer mail(HarborApi api, UUID u, String s) {
        Good g = Objects.requireNonNull(GOODS.get(s));
        var id = HarborId.parse(g.key);
        if (!physical(g)) return null;
        return api.mail()
                .flatMap(
                        service ->
                                (g.key.startsWith("furniture/")
                                                ? api.furniture().furnitureItem(id)
                                                : api.content()
                                                        .snapshot()
                                                        .get(ItemDef.TYPE, id)
                                                        .map(
                                                                def ->
                                                                        api.items()
                                                                                .create(
                                                                                        def,
                                                                                        g.amount)))
                                        .map(
                                                item ->
                                                        service.sendItemInTx(
                                                                u,
                                                                item,
                                                                "fleet",
                                                                "fleet:" + UUID.randomUUID())))
                .orElse(null);
    }

    static boolean physical(Good g) {
        return g.key.startsWith("item/") || g.key.startsWith("furniture/");
    }

    static Reply buy(Connection c, Action a, int lv, @Nullable SqlConsumer mail)
            throws SQLException {
        Good g = Objects.requireNonNull(GOODS.get(a.arg()));
        UUID u = a.who();
        require(lv >= g.level, "선단 레벨 " + g.level + "부터 교환할 수 있어요.");
        require(FleetContracts.mature(c, u, a.now()), "가입 후 24시간부터 교환할 수 있어요.");
        if (g.price == 0) {
            update(c, "INSERT IGNORE INTO social_fleet_wallet(uuid) VALUES(?)", u);
            require(
                    update(
                                    c,
                                    g.level == 7
                                            ? "UPDATE social_fleet_wallet SET lamp=1 WHERE uuid=? AND lamp=0"
                                            : "UPDATE social_fleet_wallet SET flag=1 WHERE uuid=? AND flag=0",
                                    u)
                            == 1,
                    "이미 받은 기념품이에요.");
        } else
            require(
                    update(
                                    c,
                                    "UPDATE social_fleet_wallet SET tokens=tokens-? WHERE uuid=? AND tokens>=?",
                                    g.price,
                                    u,
                                    g.price)
                            == 1,
                    "선단 증표가 부족해요.");
        String ref = "fleet:" + UUID.randomUUID();
        if (physical(g)) {
            require(mail != null, FleetText.text("mail_wait"));
            Objects.requireNonNull(mail).accept(c);
            if (g.level == 10)
                update(
                        c,
                        "INSERT IGNORE INTO titles(uuid,title_id,season,ref_id) VALUES(?,'harbor:title/fleet_legend',0,?)",
                        u,
                        ref);
        } else {
            int result =
                    update(
                            c,
                            g.key.startsWith("title/")
                                    ? "INSERT IGNORE INTO titles(uuid,title_id,season,ref_id) VALUES(?,?,0,?)"
                                    : "INSERT IGNORE INTO cosmetics_owned(uuid,cosmetic_id,source,ref_id) VALUES(?,?,'FLEET',?)",
                            u,
                            "harbor:" + g.key,
                            ref);
            require(result == 1, "이미 보유 중이에요.");
        }
        return new Reply(
                g.label + " 교환 완료 · " + (physical(g) ? "우편함을 확인하세요." : "목록에 안 보이면 재접속해 주세요."));
    }

    static final List<String> PERKS =
            List.of(
                    "공동 부두",
                    "증표 상점 · 낚시 직업 경험치 +2%",
                    "선단 버프 · 채집 선단 경험치 +3%",
                    "공동 수족관 · 요리 선단 경험치 +3%",
                    "축제 · 선박 수리비 -5%",
                    "판매가 +2%",
                    "부두 가로등 · 미끼 절약 +3%p",
                    "폭풍 선체 피해 -5%",
                    "낚시·채집 경험치 각각 추가 +3%",
                    "전설 칭호·깃발 · 부두 입장 연출 · 판매가 추가 +3%");

    static List<String> info(Connection c, Crew m, Action a) throws SQLException {
        List<String> list = new ArrayList<>();
        int lv = FleetRules.level(m.xp(), a.rules().step());
        list.add(
                "Lv."
                        + lv
                        + "  "
                        + m.name()
                        + "  ·  경험치 "
                        + m.xp()
                        + (lv == 10
                                ? " (최고)"
                                : " / " + ((long) a.rules().step() * lv * (lv + 1) / 2)));
        list.add(
                "내 기여도 "
                        + m.credit()
                        + "  ·  증표 "
                        + num(c, "SELECT tokens FROM social_fleet_wallet WHERE uuid=?", a.who())
                        + "  ·  주화 "
                        + m.coins());
        if (!FleetContracts.mature(c, a.who(), a.now()))
            list.add("증표 적립·교환과 개인 혜택은 가입 24시간 후 시작해요.");
        switch (a.cmd()) {
            case "의뢰" -> {
                list.add(FleetText.text("weekly", a.rules().cap()));
                int start = FleetRules.week(a.day());
                list.add(
                        "이번 주 일반 경험치 "
                                + FleetPlay.count(c, m.id(), start, start + 6, "주간성장")
                                + " / "
                                + FleetContracts.WEEK_LIMIT
                                + " · 특별 의뢰는 한도 제외");
                for (var row : FleetContracts.board(c, m.id(), a.day()))
                    list.add(
                            (row.period() > 0 ? "일일" : row.period() < 0 ? "주간" : "특별")
                                    + "  "
                                    + FleetContracts.label(row.code())
                                    + "  "
                                    + row.progress()
                                    + "/"
                                    + row.target()
                                    + (row.progress() >= row.target()
                                            ? "  완료"
                                            : "  +" + row.reward() + "점"));
                list.add("완료 시 참여자에게 증표 지급 · 기본 보상의 20% + 기여량(최대 20%)");
            }
            case "혜택" -> {
                for (int i = 0; i < 10; i++)
                    list.add((lv > i ? "✓ " : "· ") + "Lv." + (i + 1) + "  " + PERKS.get(i));
            }
            case "기여도" -> {
                list.add("누적 기여도 상위 10명");
                list.addAll(
                        lines(
                                c,
                                "SELECT CONCAT(p.name,'  ·  ',m.credit) FROM social_crew m JOIN players p ON m.uuid=p.uuid WHERE m.fleet=? ORDER BY m.credit DESC,p.name LIMIT 10",
                                m.id()));
            }
            default -> list.add("증표 상품은 Lv.2부터 · 레벨 기념품은 계정당 한 번");
        }
        return list;
    }

    static void show(
            HarborApi api,
            Player p,
            String cmd,
            List<String> rows,
            Crew crew,
            FleetCommands commands) {
        var menu = FleetDecision.menu(p);
        if (cmd.equals("증표")) {
            for (String name : options()) {
                Good g = GOODS.get(name);
                var label =
                        g == null
                                ? FleetText.line("ui_shop_coins", name, coins(name))
                                : g.price == 0
                                        ? FleetText.line("ui_shop_level", g.label, g.level)
                                        : FleetText.line("ui_shop_tokens", g.label, g.price);
                menu.add(
                        label,
                        label,
                        () ->
                                api.dialogs()
                                        .afterRegistration()
                                        .confirm(
                                                p,
                                                FleetText.line("ui_shop_review"),
                                                List.of(label),
                                                FleetText.line("ui_shop_redeem"),
                                                FleetText.line("dialog_cancel"),
                                                yes -> {
                                                    if (yes)
                                                        commands.submit(
                                                                p,
                                                                "상점",
                                                                name,
                                                                "",
                                                                null,
                                                                FleetDecision.member("상점", crew));
                                                    else FleetDecision.open(p, "상점");
                                                }));
            }
        }
        for (String name : List.of("의뢰", "혜택", "기여도", "증표")) {
            if (name.equals(cmd)) continue;
            menu.add(
                    FleetText.line("ui_name", name.equals("증표") ? "상점" : name),
                    () -> FleetDecision.open(p, name));
        }
        FleetDecision.home(menu, p);
        menu.show(
                FleetText.line("ui_title", cmd.equals("증표") ? "상점" : cmd),
                rows.stream().map(FleetText::plain).toList(),
                2);
    }

    static int coins(String name) {
        return name.equals("미끼") ? 5 : name.equals("깃발") ? 30 : 20;
    }
}
