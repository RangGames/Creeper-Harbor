package wiki.creeper.harbor.quest.ui;

import io.papermc.paper.command.brigadier.Commands;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.service.QuestServices;

final class DayBook {
    private final HarborApi api;
    private final QuestServices q;
    private final boolean lobby;

    DayBook(HarborApi api, QuestServices q) {
        this.api = api;
        this.q = q;
        lobby = q.engine().isViewOnly();
    }

    void register(Commands commands) {
        commands.register(
                Commands.literal("오늘")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission("harbor.quest"))
                        .executes(
                                c -> {
                                    open((Player) c.getSource().getSender());
                                    return 1;
                                })
                        .build(),
                "오늘의 항구수첩",
                List.of());
    }

    private static void tile(
            Menu m, Player p, int slot, Material icon, String title, String hint, Runnable action) {
        var item =
                MenuIcons.of(
                        icon,
                        Component.text(title, NamedTextColor.GOLD),
                        Arrays.stream(hint.split("\\|"))
                                .map(line -> (Component) Component.text(line, NamedTextColor.GRAY))
                                .toList());
        // The journal owns complete three-slot buttons, including delayed count updates.
        int radius = m.size() == 45 && slot != 0 ? 1 : 0;
        for (int i = slot - radius; i <= slot + radius; i++)
            m.button(i, item.clone(), e -> m.afterClick(p, action));
    }

    private static void link(
            Menu m, Player p, int slot, Material icon, String title, String hint, String cmd) {
        tile(
                m,
                p,
                slot,
                icon,
                title,
                hint,
                () -> {
                    p.closeInventory();
                    p.performCommand(cmd);
                });
    }

    private void open(Player p) {
        var hp = api.players().get(p);
        UUID id = p.getUniqueId();
        var m = new Menu(Component.text("오늘의 항구수첩"), 5);
        m.caption(90, lobby ? "lobby" : "play");
        m.onBack(() -> open(p));
        boolean boss = org.bukkit.Bukkit.getPluginManager().isPluginEnabled("Harbor-Boss");
        var current =
                q.engine().active(id).stream().filter(v -> v.type().equals("main")).findFirst();
        String title =
                current.map(v -> v.name())
                        .orElseGet(
                                () ->
                                        q.engine().defs().stream()
                                                .filter(
                                                        d ->
                                                                d.type() == QuestType.MAIN
                                                                        && q.engine()
                                                                                        .avail(
                                                                                                hp,
                                                                                                d)
                                                                                        .state()
                                                                                == QuestState
                                                                                        .AVAILABLE)
                                                .map(d -> d.name())
                                                .findFirst()
                                                .orElse("다음 이야기 찾기"));
        String task =
                current.map(
                                v ->
                                        v.state() == QuestState.READY
                                                ? "보고할 준비가 됐어요."
                                                : "퀘스트에서 진행 상황을 확인해요.")
                        .orElse("진행 가능한 퀘스트를 확인해요.");
        var hint = wiki.creeper.harbor.quest.service.Lessons.next(q.engine(), p);
        if (hint.isPresent()) {
            var route = hint.get();
            tile(
                    m,
                    p,
                    10,
                    Material.WRITABLE_BOOK,
                    route.title(),
                    route.reason()
                            + "|추천 의뢰 · 경험치 "
                            + route.quest().rewards().exp()
                            + "|클릭하면 시작 NPC에게 길을 안내해요.",
                    () -> {
                        p.closeInventory();
                        q.engine().guideOffer(p, route.quest());
                    });
        } else
            link(
                    m,
                    p,
                    10,
                    Material.WRITABLE_BOOK,
                    "한솔  ·  " + title,
                    task + (lobby ? "|항구 이야기와 보상을 미리 읽어요." : ""),
                    "퀘스트");
        boolean rain = p.getWorld().hasStorm();
        boolean night = p.getWorld().getTime() >= 13800 && p.getWorld().getTime() < 23000;
        boolean harbor =
                q.worldId(p.getWorld()).equals("harbor_main")
                        && Math.abs(p.getX()) <= 512
                        && Math.abs(p.getZ()) <= 512;
        if (lobby) link(m, p, 13, Material.BOOK, "이슬  ·  도감 정리", "이름을 외우면 바다에서 또 만나게 돼요.", "도감");
        else if (harbor && (rain || night))
            link(
                    m,
                    p,
                    13,
                    Material.FISHING_ROD,
                    rain ? "소이  ·  비바람 농어" : "소이  ·  등대 갈치",
                    rain ? "비 오는 항구예요. 농어를 노려 봐요!" : "밤이네요. 등대 아래에서 줄을 내려 봐요.",
                    "도감");
        else link(m, p, 13, Material.PAPER, "석주  ·  오늘의 일감", "한 번 나가는 길에 두 가지 일을 해내 봐.", "의뢰");
        if (lobby) link(m, p, 16, Material.PLAYER_HEAD, "동행에게 인사하기", "출항하기 전에 친구와 시간을 맞춰요.", "친구");
        else if (boss) link(m, p, 16, Material.OAK_BOAT, "동행 구하기", "초행도 환영해요. 항구에서 일행을 찾아요.", "동행");
        tile(m, p, 19, Material.COMPASS, "해역별 준비물", "레벨 · 장비 · 첫 항해 조건", () -> routes(p));
        link(m, p, 22, Material.CHEST, "우편함", "편지와 선물 수를 확인하고 있어요.", "우편함");
        if (!lobby) {
            if (boss) link(m, p, 25, Material.SHIELD, "보스 연구 수첩", "전투 기록과 갑판 회피 연습", "보스수첩");
            link(m, p, 28, Material.COD, "물고기 사용처", "손에 든 어종의 요리와 납품처", "사용처");
            link(m, p, 31, Material.SPRUCE_SIGN, "부두 둘러보기", "이웃 부두 목록에서 방문할 곳을 골라요.", "부두 둘러보기");
            link(m, p, 34, Material.COOKED_COD, "여관의 한 끼", "배운 요리와 오늘의 주문을 확인해요.", "요리");
        } else link(m, p, 25, Material.SPYGLASS, "경매 둘러보기", "출항하기 전 가격을 비교해요.", "경매");
        if (!lobby) {
            link(m, p, 37, Material.GOLDEN_CARROT, "낚시 대회", "이번 시즌 개인 도전 확인", "대회기록");
            link(m, p, 43, Material.EMERALD, "재료 주문", "필요한 재료와 어종을 찾아요.", "경매 주문");
        }
        tile(
                m,
                p,
                0,
                Material.NAUTILUS_SHELL,
                "이슬의 주간 특별전",
                "이번 주 기증 명판 · 갯벌 표본첩",
                () -> HarborExhibit.show(api, q, p, m));
        reward(p, m, boss, "전투 보상 · 수량 확인 중");
        if (!lobby
                && api.messages().has("journey.title")
                && api.infra().role() == wiki.creeper.harbor.common.config.ServerRole.MAIN) {
            m.button(
                    8,
                    MenuIcons.of(
                            Material.COMPASS,
                            api.messages().get("journey.title"),
                            List.of(api.messages().get("journey.journal"))),
                    e ->
                            m.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        p.performCommand("여정");
                                    }));
        }
        m.open(p);
        counts(p, m, id, boss);
    }

    private void reward(Player p, Menu m, boolean boss, String title) {
        if (lobby || !boss)
            tile(
                    m,
                    p,
                    40,
                    Material.GOLD_INGOT,
                    title,
                    "항구에서 /보스 보상으로 받아요.|클릭해서 수량 새로 고침",
                    () -> open(p));
        else link(m, p, 40, Material.GOLD_INGOT, title, "클릭해서 보스·던전 보상 받기", "보스 보상");
    }

    private void counts(Player p, Menu m, UUID id, boolean boss) {
        var _ =
                api.database()
                        .async(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT COUNT(CASE WHEN letter_body IS NOT NULL AND read_at IS NULL THEN 1 END),COUNT(CASE WHEN state='UNCLAIMED' AND (expires_at IS NULL OR expires_at>CURRENT_TIMESTAMP(3)) THEN 1 END) FROM mailbox WHERE uuid=? AND (state='UNCLAIMED' OR (letter_body IS NOT NULL AND read_at IS NULL))")) {
                                        ps.setString(1, id.toString());
                                        try (var rs = ps.executeQuery()) {
                                            rs.next();
                                            int letters = rs.getInt(1), gifts = rs.getInt(2);
                                            int pending = 0;
                                            try (var pendingRewards =
                                                    c.prepareStatement(
                                                            "SELECT COUNT(*) FROM boss_reward_pending WHERE uuid=? AND delivered_at IS NULL")) {
                                                pendingRewards.setString(1, id.toString());
                                                try (var rewards = pendingRewards.executeQuery()) {
                                                    rewards.next();
                                                    pending = rewards.getInt(1);
                                                }
                                            }
                                            return new int[] {letters, gifts, pending};
                                        }
                                    }
                                })
                        .thenAcceptAsync(
                                a -> {
                                    if (!m.showing(p)) return;
                                    link(
                                            m,
                                            p,
                                            22,
                                            Material.CHEST,
                                            "새 편지 " + a[0] + "통 · 선물 " + a[1] + "개",
                                            lobby ? "편지를 읽고 선물을 미리 확인해요." : "편지를 읽거나 선물을 받아요.",
                                            "우편함");
                                    reward(p, m, boss, "전투 보상 " + a[2] + "건");
                                },
                                q.engine().mainExecutor())
                        .exceptionallyAsync(
                                err -> {
                                    if (m.showing(p)) {
                                        reward(p, m, boss, "전투 보상 · 수량 확인 실패");
                                        link(
                                                m,
                                                p,
                                                22,
                                                Material.CHEST,
                                                "우편함",
                                                "수량을 불러오지 못했어요. 우편함을 열어 봐요.",
                                                "우편함");
                                    }
                                    return null;
                                },
                                q.engine().mainExecutor());
    }

    private void routes(Player p) {
        var m = new Menu(Component.text("태석의 출항 준비표"), 4);
        var hp = api.players().get(p);
        var inventory = new HashSet<String>();
        if (!lobby)
            for (var stack : p.getInventory().getContents()) {
                if (stack != null
                        && api.items().read(stack).orElse(null) instanceof HarborItem.Plain item)
                    inventory.add(item.id().id().path());
            }
        int index = 0;
        for (var route : Route.all()) {
            var lines = new java.util.ArrayList<String>();
            boolean seen = api.flags().hasPlayer(p.getUniqueId(), "visited/" + route.key());
            lines.add(seen ? "이번 시즌에 다녀온 해역" : "첫 방문 준비");
            lines.add(check(hp.level() >= route.level(), "레벨 " + route.level() + " 이상"));
            if (route.tier() > 1)
                lines.add(check(hp.jobTier().level() >= route.tier(), route.tier() + "차 전직"));
            if (route.chapter() > 0)
                lines.add(
                        check(
                                api.flags()
                                        .hasPlayer(
                                                p.getUniqueId(),
                                                "story/ch" + route.chapter() + "_done"),
                                "메인 " + route.chapter() + "장 완료"));
            if (!seen && !route.ship().isBlank()) {
                String path =
                        route.key().equals("frost_fjord")
                                ? "ship/icebreaker"
                                : "ship/ocean_explorer";
                String label = "첫 진입 · " + route.ship();
                if (!lobby
                        && org.bukkit.Bukkit.getPluginManager().isPluginEnabled("Harbor-World")) {
                    var owned =
                            wiki.creeper.harbor.quest.bridge.WorldRegionProgress.ownsShip(
                                    p.getUniqueId(), path);
                    lines.add(owned.map(ok -> check(ok, label + " 보유")).orElse(label));
                } else lines.add(label);
                lines.add("조선소 근처에서 /조선소 · 해당 배로 입장");
            }
            for (var gear : route.gear())
                lines.add(
                        lobby
                                ? "준비물 · " + gear.label()
                                : check(inventory.contains(gear.key()), gear.label()));
            lines.add(route.hint());
            int gate =
                    switch (route.key()) {
                        case "frost_fjord" -> 2;
                        case "ash_trench" -> 4;
                        case "void_sea" -> 6;
                        default -> 0;
                    };
            if (gate > 0) {
                var engine = q.engine();
                int official = engine.officialWeek();
                int start = engine.balance().integer("quest.preview_start_day", 0);
                if (official == 0 && engine.season() == 1 && start > 0) {
                    int preview =
                            wiki.creeper.harbor.quest.logic.StoryLuck.previewWeek(
                                    engine.balance(), api.time().gameDay());
                    lines.add("공식 0주차 · 이야기 사전 진행 " + preview + "주차");
                    lines.add(
                            "사전 개방일 · "
                                    + java.time.LocalDate.ofEpochDay(start).plusWeeks(gate - 1L));
                    lines.add("공식 시작 후 미수락 퀘스트는 공식 주차 적용");
                } else lines.add("공식 시즌 " + official + "주차");
            }
            lines.add(lobby ? "클릭해서 이야기 확인" : "클릭해서 해도 열기");
            link(
                    m,
                    p,
                    10 + index++,
                    Material.MAP,
                    route.name(),
                    String.join("|", lines),
                    lobby ? "퀘스트" : "해도");
        }
        tile(m, p, 31, Material.ARROW, "수첩으로", "오늘 할 일 보기", () -> open(p));
        m.open(p);
    }

    private static String check(boolean ok, String label) {
        return (ok ? "✓ " : "○ ") + label;
    }

    private record Gear(String key, String label) {}

    private record Route(
            String key,
            String name,
            int level,
            int tier,
            int chapter,
            String ship,
            String hint,
            List<Gear> gear) {
        static List<Route> all() {
            return List.of(
                    new Route("harbor", "항구", 1, 1, 0, "", "한솔과 석주를 먼저 만나 봐.", List.of()),
                    new Route("swamp", "버섯 늪지", 1, 1, 1, "", "은둔자를 찾기 전에 등대부터 살펴.", List.of()),
                    new Route("coral_isles", "산호 군도", 20, 1, 0, "", "산호 사이에선 속도를 줄여.", List.of()),
                    new Route(
                            "lava_lake",
                            "용암 호수",
                            30,
                            2,
                            0,
                            "",
                            "4장 초입 보상 · 재제작은 길드에서",
                            List.of(
                                    new Gear("item/rod/heatproof", "내열 낚싯대"),
                                    new Gear("item/gear/heat_boots", "내열 장화 · 소이"))),
                    new Route(
                            "frost_fjord",
                            "서리 협만",
                            40,
                            1,
                            4,
                            "쇄빙선",
                            "5장 이야기 · 시즌 2주차부터",
                            List.of(new Gear("item/gear/cold_coat", "방한 외투 · 소이"))),
                    new Route(
                            "ash_trench",
                            "잿빛 해구",
                            50,
                            1,
                            5,
                            "원양 탐사선",
                            "6장 이야기 · 시즌 4주차부터",
                            List.of(new Gear("item/gear/diving_helmet", "잠수 헬멧 · 소이"))),
                    new Route(
                            "void_sea",
                            "공허의 바다",
                            60,
                            3,
                            0,
                            "",
                            "3차 전직 · 시즌 6주차부터",
                            List.of(new Gear("item/rod/void", "공허 낚싯대 · 7장 보상, 재제작은 작업대"))));
        }
    }
}
