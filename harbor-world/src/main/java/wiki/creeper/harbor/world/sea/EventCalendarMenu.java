package wiki.creeper.harbor.world.sea;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.AQUA;
import static net.kyori.adventure.text.format.NamedTextColor.GOLD;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;
import static net.kyori.adventure.text.format.NamedTextColor.GREEN;
import static net.kyori.adventure.text.format.NamedTextColor.WHITE;
import static net.kyori.adventure.text.format.NamedTextColor.YELLOW;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletionException;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.gui.UiIcons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.sea.EventCalendar.Entry;

public final class EventCalendarMenu {
    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final WorldKit kit;

    public EventCalendarMenu(WorldKit kit) {
        this.kit = kit;
    }

    public void open(Player player) {
        ZoneId zone = kit.api().time().zone();
        LocalDate today = LocalDate.now(zone);
        LocalDate first = today.withDayOfMonth(1);
        LocalDate until = first.plusMonths(2);
        int season = kit.season();
        Menu loading = new Menu(text("항구 달력 · 일정 불러오는 중"), 1).detached();
        loading.button(4, MenuIcons.of(Material.CLOCK, text("일정 확인 중", GOLD), List.of()), null);
        loading.open(player);
        var _ =
                kit.tasks()
                        .supplyAsync(
                                () -> {
                                    try {
                                        return kit.api()
                                                .database()
                                                .tx(
                                                        c ->
                                                                new EventCalendar.History(
                                                                        SeaEventRepository.calendar(
                                                                                c,
                                                                                first.minusMonths(1)
                                                                                        .atStartOfDay(
                                                                                                zone)
                                                                                        .toInstant(),
                                                                                until.atStartOfDay(
                                                                                                zone)
                                                                                        .toInstant()),
                                                                        SeaEventRepository
                                                                                .lastStarts(c),
                                                                        SeaEventRepository
                                                                                .seasonCounts(
                                                                                        c,
                                                                                        season)));
                                    } catch (SQLException ex) {
                                        throw new CompletionException(ex);
                                    }
                                })
                        .whenCompleteAsync(
                                (history, error) -> {
                                    if (!loading.showing(player)) return;
                                    if (error != null) {
                                        kit.log().warn("이벤트 일정 조회 실패", error);
                                        player.closeInventory();
                                        player.sendMessage(
                                                text(
                                                        "일정을 불러오지 못했습니다. 잠시 후 /달력 으로 다시 시도해 주세요.",
                                                        YELLOW));
                                        return;
                                    }
                                    var defs = new HashMap<String, SeaEventDef>();
                                    var enabled = new HashSet<String>();
                                    for (var def :
                                            kit.api()
                                                    .content()
                                                    .snapshot()
                                                    .all(SeaEventDef.TYPE)
                                                    .values()) {
                                        String id = def.id().toString();
                                        defs.put(id, def);
                                        var flag = def.requiresFlag();
                                        if (flag == null || kit.api().flags().hasServer(flag))
                                            enabled.add(id);
                                    }
                                    var entries =
                                            EventCalendar.schedule(
                                                    defs,
                                                    enabled,
                                                    history,
                                                    Instant.now(),
                                                    until,
                                                    zone);
                                    new View(player, today, zone, entries)
                                            .month(YearMonth.from(today));
                                },
                                kit.tasks().main());
    }

    private final class View {
        private final Map<LocalDate, String> holidays = new TreeMap<>();
        private final Player player;
        private final LocalDate today;
        private final ZoneId zone;
        private final List<Entry> entries;

        View(Player player, LocalDate today, ZoneId zone, List<Entry> entries) {
            this.player = player;
            this.today = today;
            this.zone = zone;
            this.entries = entries;
            Balance balance = kit.api().content().snapshot().single(Balance.TYPE);
            for (int year = today.minusMonths(1).getYear();
                    year <= today.plusMonths(1).getYear();
                    year++) holidays.putAll(KoreanHolidays.year(year, balance));
        }

        void button(
                Menu menu,
                int slot,
                Material icon,
                String label,
                List<Component> lore,
                Runnable action) {
            menu.button(
                    slot,
                    MenuIcons.of(icon, text(label, GOLD), lore),
                    e -> menu.afterClick(player, action));
        }

        TextColor tint(LocalDate date, boolean event) {
            if (date.equals(today)) return TextColor.color(0xffdc72);
            if (holidays.containsKey(date)) return TextColor.color(0xff8187);
            if (event) return TextColor.color(0x67f5db);
            if (date.getDayOfWeek() == DayOfWeek.SUNDAY) return TextColor.color(0xffafb0);
            if (date.getDayOfWeek() == DayOfWeek.SATURDAY) return TextColor.color(0x90caff);
            return TextColor.color(0xd7e6f4);
        }

        Component grid(YearMonth month) {
            // Start at column one. Each tile advances 17px plus a one-pixel spacer.
            var grid =
                    Component.text()
                            .font(Key.key("harbor", "calendar"))
                            .shadowColor(ShadowColor.none());
            grid.append(text("\ue000"));
            int first = month.atDay(1).getDayOfWeek().getValue() - 1;
            for (int row = 0; row < 6; row++) {
                for (int col = 0; col < 7; col++) {
                    int n = row * 7 + col - first + 1;
                    if (n < 1 || n > month.lengthOfMonth()) grid.append(text("\ue000"));
                    else {
                        LocalDate date = month.atDay(n);
                        boolean event = !events(date).isEmpty();
                        char glyph = (char) (0xe100 + row * 64 + (event ? 31 : 0) + n - 1);
                        grid.append(text(glyph + "\ue001", tint(date, event)));
                    }
                }
                grid.append(text("\ue002"));
            }
            return grid.append(text("\ue003")).build();
        }

        void month(YearMonth month) {
            boolean styled = ItemModels.available(kit.api().content().snapshot(), UiIcons.BLANK);
            Component caption =
                    text(month.getYear() + "년 " + month.getMonthValue() + "월  ·  항구 달력", WHITE);
            Menu menu =
                    new Menu(
                                    styled
                                            ? Component.empty().append(grid(month)).append(caption)
                                            : caption,
                                    6)
                            .detached();
            for (int half = 0; half < 2; half++) {
                List<Component> dates = new ArrayList<>();
                for (var entry : holidays.entrySet()) {
                    LocalDate date = entry.getKey();
                    if (date.getYear() == month.getYear() && (date.getMonthValue() - 1) / 6 == half)
                        dates.add(
                                text(DAY.format(date) + "  ", GRAY)
                                        .append(text(entry.getValue(), TextColor.color(0xff9494))));
                }
                menu.button(
                        half == 0 ? 17 : 35,
                        MenuIcons.of(
                                half == 0 ? Material.CHERRY_SAPLING : Material.MAP,
                                text(
                                        month.getYear()
                                                + "년 "
                                                + (half == 0 ? "상반기" : "하반기")
                                                + " 공휴일",
                                        GOLD),
                                dates),
                        null);
            }
            var current = YearMonth.from(today);
            if (!month.isBefore(current))
                button(
                        menu,
                        0,
                        Material.ARROW,
                        "이전 달",
                        List.of(),
                        () -> month(month.minusMonths(1)));
            if (!month.isAfter(current))
                button(
                        menu,
                        8,
                        Material.ARROW,
                        "다음 달",
                        List.of(),
                        () -> month(month.plusMonths(1)));
            button(
                    menu,
                    18,
                    Material.CLOCK,
                    "오늘 일정",
                    List.of(text(DAY.format(today), WHITE)),
                    () -> day(today, 0));
            button(
                    menu,
                    26,
                    Material.COMPASS,
                    "이번 달 · 새로고침",
                    List.of(text("서버 시간 · " + zone, GRAY)),
                    () -> open(player));
            menu.button(
                    36,
                    MenuIcons.of(
                            Material.BOOK,
                            text("달력 읽는 법", GOLD),
                            List.of(
                                    text("월   화   수   목   금   토   일", WHITE),
                                    text("금색 · 오늘", YELLOW),
                                    text("붉은색 · 공휴일", TextColor.color(0xff8187)),
                                    text("청록 · 이벤트가 있는 날", AQUA),
                                    text(
                                            styled ? "날짜 아래 표시 · 이벤트 있음" : "날짜에 마우스를 올려 일정을 확인하세요.",
                                            WHITE),
                                    text("토요일은 파랑, 일요일은 분홍", GRAY),
                                    text("날짜를 눌러 장소와 시간을 확인하세요.", WHITE),
                                    text("예상 일정은 서버 상황에 따라 바뀔 수 있어요.", GRAY))),
                    null);
            button(menu, 53, Material.BARRIER, "닫기", List.of(), player::closeInventory);
            for (int i = 1; i <= month.lengthOfMonth(); i++) {
                LocalDate date = month.atDay(i);
                List<Entry> list = events(date);
                boolean now = date.equals(today);
                Material icon =
                        now
                                ? Material.GOLD_BLOCK
                                : list.isEmpty()
                                        ? Material.LIGHT_GRAY_STAINED_GLASS
                                        : Material.CYAN_STAINED_GLASS;
                List<Component> lore = new ArrayList<>();
                String holiday = holidays.get(date);
                if (holiday != null) lore.add(text(holiday, TextColor.color(0xff9494)));
                for (Entry entry : list) lore.add(line(entry));
                if (list.isEmpty()) lore.add(text("등록된 일정이 없습니다.", GRAY));
                else lore.add(text("클릭하여 자세히 보기", YELLOW));
                var name =
                        text(
                                (now ? "오늘  ·  " : "") + DAY.format(date),
                                tint(date, !list.isEmpty()));
                var tile =
                        ItemStack.of(
                                holiday != null && !now ? Material.RED_STAINED_GLASS : icon, i);
                if (styled && ItemModels.apply(tile, UiIcons.BLANK)) tile.setAmount(1);
                menu.button(
                        EventCalendar.slot(date),
                        MenuIcons.of(tile, name, lore),
                        e -> menu.afterClick(player, () -> day(date, 0)));
            }
            menu.open(player);
        }

        List<Entry> events(LocalDate date) {
            return entries.stream().filter(e -> e.on(date, zone)).toList();
        }

        Component line(Entry e) {
            var start = e.start().atZone(zone);
            var end = e.end().atZone(zone);
            boolean next = !start.toLocalDate().equals(end.toLocalDate());
            String status =
                    switch (e.state()) {
                        case "WARN" -> "예고";
                        case "ACTIVE" -> "진행 중";
                        case "ENDED" -> "종료";
                        default -> "예상";
                    };
            return text(status + "  ", e.state().equals("ACTIVE") ? GREEN : GOLD)
                    .append(
                            text(
                                    (next ? start.getDayOfMonth() + "일 " : "")
                                            + TIME.format(start)
                                            + " ~ "
                                            + (next ? end.getDayOfMonth() + "일 " : "")
                                            + TIME.format(end)
                                            + "  ",
                                    WHITE))
                    .append(MiniMessage.miniMessage().deserialize(e.def().name()));
        }

        void day(LocalDate date, int page) {
            Menu menu = new Menu(text(DAY.format(date) + "  ·  항구 일정"), 3).detached();
            String holiday = holidays.get(date);
            if (holiday != null)
                menu.button(
                        4,
                        MenuIcons.of(
                                Material.FIREWORK_STAR,
                                text(holiday, TextColor.color(0xff9494)),
                                List.of(text("대한민국 공휴일", GRAY))),
                        null);
            var list = events(date);
            if (list.isEmpty())
                menu.button(
                        13,
                        MenuIcons.of(Material.PAPER, text("등록된 일정이 없습니다.", GRAY), List.of()),
                        null);
            int offset = page * 7;
            int size = Math.min(7, list.size() - offset);
            for (int i = 0; i < size; i++) {
                var e = list.get(offset + i);
                var def = e.def();
                var area = def.fx().zone();
                var region = e.region();
                if (region == null && area != null) region = area.region();
                String location =
                        region == null
                                ? "서버 전체"
                                : kit.index()
                                        .get(region)
                                        .map(r -> r.def().name())
                                        .orElse(region.toString());
                List<Component> lore = new ArrayList<>();
                lore.add(line(e));
                lore.add(
                        text("장소  ", GRAY).append(MiniMessage.miniMessage().deserialize(location)));
                if (area != null)
                    lore.add(text("경기장 중심  X " + (int) area.x() + "  Z " + (int) area.z(), AQUA));
                lore.add(
                        text(
                                switch (def.type()) {
                                    case STORM -> "번개와 선박 내구도 피해에 대비하세요.";
                                    case GHOST_SHIP -> "해골 해적과 싸울 장비를 준비하세요.";
                                    case MIGRATION -> "대이동 해역에서 낚시해 보세요.";
                                    case TOURNAMENT -> "낚시 점수로 순위를 겨루는 대회입니다.";
                                    case SPECIAL -> "특별한 물고기를 만날 기회입니다.";
                                },
                                WHITE));
                if (e.state().equals("FORECAST"))
                    lore.add(text("예상 일정 · 시작 " + def.warnMinutes() + "분 전 예고", YELLOW));
                Material icon =
                        switch (def.type()) {
                            case STORM -> Material.LIGHTNING_ROD;
                            case GHOST_SHIP -> Material.SKELETON_SKULL;
                            case MIGRATION -> Material.TROPICAL_FISH;
                            case TOURNAMENT -> Material.FISHING_ROD;
                            case SPECIAL -> Material.NETHER_STAR;
                        };
                menu.button(
                        9 + (9 - size) / 2 + i,
                        MenuIcons.of(icon, MiniMessage.miniMessage().deserialize(def.name()), lore),
                        null);
            }
            if (page > 0)
                button(menu, 18, Material.ARROW, "이전 일정", List.of(), () -> day(date, page - 1));
            if (offset + size < list.size())
                button(menu, 26, Material.ARROW, "다음 일정", List.of(), () -> day(date, page + 1));
            button(menu, 22, Material.BOOK, "월별 달력", List.of(), () -> month(YearMonth.from(date)));
            menu.open(player);
        }
    }
}
