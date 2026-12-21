package wiki.creeper.harbor.mahjong;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static org.bukkit.Material.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FlagService;

final class Bakery implements Listener {
    private static final List<Material> BREADS =
            List.of(
                    BREAD,
                    COOKIE,
                    WHEAT,
                    LEAD,
                    BEETROOT,
                    EGG,
                    SWEET_BERRIES,
                    COCOA_BEANS,
                    COOKED_BEEF,
                    GOLDEN_CARROT,
                    BAKED_POTATO,
                    CAKE);
    private static final List<Build> CATALOG =
            List.of(
                    Build.SHELF,
                    Build.WALL,
                    Build.POT,
                    Build.BOOK,
                    Build.TREE,
                    Build.LAMP,
                    Build.LOTUS,
                    Build.CHAIR,
                    Build.PAPER);
    private static final List<Material> FURNITURE =
            List.of(
                    BARREL,
                    BRICKS,
                    FLOWER_POT,
                    BOOKSHELF,
                    SPRUCE_SAPLING,
                    LANTERN,
                    PINK_TULIP,
                    OAK_STAIRS,
                    LECTERN);
    private final Map<UUID, View> views = new HashMap<>();
    private final Map<Integer, BakeryGame> games = new LinkedHashMap<>();
    private final Plugin plugin;

    private final FlagService flags;
    private final NamespacedKey scaleKey, wideKey;
    private final Board board;
    private final Tables tables;
    private final Seating seating;
    private final Map<UUID, Camera> cameras = new HashMap<>();
    private int serial, ticks, generation;

    Bakery(Plugin plugin, Board board, Tables tables, Seating seating, FlagService flags) {
        this.flags = flags;
        scaleKey = new NamespacedKey(plugin, "boutique_scale");
        wideKey = new NamespacedKey(plugin, "boutique_wide");
        this.plugin = plugin;
        this.board = board;
        this.tables = tables;
        this.seating = seating;
    }

    private static final class Camera extends CameraSeat {
        final TideCamera link = new TideCamera();
        final BoutiqueFrame frame = new BoutiqueFrame();
        byte @Nullable [] shown;
        boolean ready, attaching;

        Camera(int slot) {
            super(slot, Key.key("harbor", "boutique"));
        }
    }

    enum Tab {
        SHOP,
        BUILD,
        RACK,
        OVEN,
        RESEARCH,
        OFFICE,
        REPORT,
        RANK,
        EXIT
    }

    private record Entry(Material icon, Component label, Component tooltip) {}

    private static final class View {
        final UUID owner;
        int scale, token;
        boolean wide;
        boolean menu = true;
        final Map<Integer, Entry> items = new TreeMap<>();
        final Set<Integer> actions = new HashSet<>();
        int room;
        Tab tab = Tab.SHOP;
        int rack, slot;
        Build brush = Build.SHELF;
        boolean erase, confirmWaste;
        Phase drawn = Phase.WAIT;
        final Map<Integer, Integer> invites = new HashMap<>();

        View(UUID owner) {
            this.owner = owner;
        }

        void item(int k, Material icon, String name, NamedTextColor color, String... lines) {
            Component tip = Component.text(name, color);
            for (String line : lines) tip = tip.appendNewline().append(Component.text(line, GRAY));
            items.put(k, new Entry(icon, Component.text(name, color), tip));
        }
    }

    void register(Commands commands) {
        var root =
                Commands.literal("부띠끄")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission("harbor.bakery"))
                        .executes(
                                c -> {
                                    if (c.getSource().getExecutor() instanceof Player p) open(p);
                                    return 1;
                                })
                        .then(
                                Commands.literal("나가기")
                                        .executes(
                                                c -> {
                                                    if (c.getSource().getExecutor()
                                                            instanceof Player p) leave(p);
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("이름")
                                        .then(
                                                Commands.argument(
                                                                "name",
                                                                StringArgumentType.greedyString())
                                                        .executes(
                                                                c -> {
                                                                    if (c.getSource().getExecutor()
                                                                            instanceof Player p) {
                                                                        View v =
                                                                                views.get(
                                                                                        p
                                                                                                .getUniqueId());
                                                                        String name =
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                c,
                                                                                                "name")
                                                                                        .strip();
                                                                        if (v != null
                                                                                && name.matches(
                                                                                        "[가-힣a-zA-Z0-9 _-]{1,14}")) {
                                                                            BakeryGame g =
                                                                                    games.get(
                                                                                            v.room);
                                                                            if (g != null
                                                                                    && g.phase
                                                                                            == Phase
                                                                                                    .WAIT) {
                                                                                shop(g, v).name =
                                                                                        name;
                                                                                p.sendMessage(
                                                                                        Component
                                                                                                .text(
                                                                                                        "가게 이름을 "
                                                                                                                + name
                                                                                                                + "으로 변경했습니다.",
                                                                                                        AQUA));
                                                                                return 1;
                                                                            }
                                                                        }
                                                                        p.sendMessage(
                                                                                Component.text(
                                                                                        "모집 중인 방에서 한글·영문·숫자 등 1~14자로 지정하세요.",
                                                                                        YELLOW));
                                                                    }
                                                                    return 1;
                                                                })));
        commands.register(root.build(), "크리퍼 부띠끄", List.of("bakery", "빵집", "부티크"));
    }

    private static Shop shop(BakeryGame game, View v) {
        return Objects.requireNonNull(game.shops.get(v.owner));
    }

    private static boolean host(BakeryGame g, View v) {
        return g.shops.keySet().iterator().next().equals(v.owner);
    }

    private static String won(long n) {
        return String.format(Locale.ROOT, "%,d원", n);
    }

    boolean playing(Player p) {
        return cameras.containsKey(p.getUniqueId());
    }

    private void open(Player p) {
        UUID id = p.getUniqueId();
        if (playing(p)) {
            show(p, Objects.requireNonNull(views.get(id)));
            return;
        }
        if (tables.seated(id) || seating.pending(p)) {
            p.sendMessage(Component.text("기존 미니게임을 먼저 끝내 주세요.", YELLOW));
            return;
        }
        int slot = cameras.size() >= 16 ? -1 : board.claim();
        if (slot < 0) {
            p.sendMessage(Component.text("지금은 매장에 들어갈 수 없습니다.", RED));
            return;
        }
        View v = views.computeIfAbsent(id, View::new);
        v.scale =
                p.getPersistentDataContainer()
                        .getOrDefault(scaleKey, PersistentDataType.INTEGER, 0);
        v.wide = p.getPersistentDataContainer().has(wideKey, PersistentDataType.BYTE);
        Camera cam = new Camera(slot);
        cameras.put(id, cam);
        tables.puzzleSeat(id, true);
        try {
            seating.enter(p, cam);
            if (cam.camera == null) {
                detach(p, true);
                return;
            }
            v.menu = true;
            draw(v);
            render(v, cam);
        } catch (RuntimeException ex) {
            detach(p, true);
            throw ex;
        }
    }

    private void detach(Player p, boolean teleport) {
        UUID id = p.getUniqueId();
        Camera cam = cameras.remove(id);
        if (cam == null) return;
        tables.puzzleSeat(id, false);
        try {
            seating.exit(p, cam, teleport);
        } finally {
            board.release(cam.slot);
        }
    }

    private void render(View v, Camera cam) {
        int scale = v.scale;
        if (scale == 0) {
            scale =
                    BoutiqueMouse.sharedScale(
                            flags.playerValue(v.owner, "fx/settings/gui_scale").orElse("0"));
        }
        byte[] data =
                cam.frame.encode(
                        games.get(v.room),
                        v.owner,
                        BoutiqueMouse.frameScale(scale, v.wide),
                        v.menu);
        if (!Arrays.equals(cam.shown, data)) {
            board.write(cam.slot, cam.shown, data);
            cam.shown = data;
        }
    }

    private void leave(Player p) {
        View v = views.remove(p.getUniqueId());
        if (v == null) return;
        detach(p, true);
        BakeryGame g = games.get(v.room);
        if (g != null) {
            if (g.phase != Phase.END) g.shops.remove(v.owner);
            release(v.room, g);
        }
        p.sendMessage(Component.text("크리퍼 부띠끄에서 나왔습니다.", GRAY));
    }

    private void release(int room, BakeryGame g) {
        if (g.shops.keySet().stream()
                .noneMatch(
                        id -> {
                            View member = views.get(id);
                            return member != null && member.room == room;
                        })) games.remove(room);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        detach(p, true);
        View v = views.get(p.getUniqueId());
        if (v != null) {
            BakeryGame g = games.get(v.room);
            if (g == null || g.phase == Phase.WAIT || g.phase == Phase.END) leave(p);
        }
    }

    private void choose(Player p, View v, int k, boolean right) {
        if (k == 95) {
            v.wide = !v.wide;
            if (v.wide)
                p.getPersistentDataContainer().set(wideKey, PersistentDataType.BYTE, (byte) 1);
            else p.getPersistentDataContainer().remove(wideKey);
            BakeryGame game = games.get(v.room);
            if (game != null && active(game, v)) floorMode(p, v);
            else show(p, v);
            return;
        }
        if ((k >= 80 && k <= 88) || k == 94) {
            v.scale = k == 94 ? 9 : k - 80;
            if (v.scale == 0) p.getPersistentDataContainer().remove(scaleKey);
            else p.getPersistentDataContainer().set(scaleKey, PersistentDataType.INTEGER, v.scale);
            BakeryGame game = games.get(v.room);
            if (game != null && active(game, v)) floorMode(p, v);
            else show(p, v);
            return;
        }
        if (k == 89) {
            settings(p, v);
            return;
        }
        if (k != 35) v.confirmWaste = false;
        if (k == 53 && v.tab == Tab.EXIT) {
            leave(p);
            return;
        }
        if (k == 53) {
            v.tab = Tab.EXIT;
            show(p, v);
            return;
        }
        if (v.tab == Tab.EXIT) {
            v.tab = Tab.SHOP;
            show(p, v);
            return;
        }
        if (k == 90) {
            show(p, v);
            return;
        }
        if (k == 91) {
            detach(p, true);
            if (v.room == 0) views.remove(v.owner);
            return;
        }
        if (k == 92) {
            floorMode(p, v);
            return;
        }
        BakeryGame g = games.get(v.room);
        if (g != null && g.phase != v.drawn) {
            show(p, v);
            return;
        }
        if (g == null) {
            if (k == 22) {
                g = new BakeryGame(ThreadLocalRandom.current());
                games.put(++serial, g);
                v.room = serial;
                g.add(v.owner, p.getName());
            } else {
                int id = v.invites.getOrDefault(k, 0);
                g = games.get(id);
                if (g != null && g.add(v.owner, p.getName())) v.room = id;
                else g = null;
            }
        } else if (v.drawn == g.phase) {
            if (!v.menu && (k == 45 || k == 9 + DOOR)) {
                show(p, v);
                return;
            }
            Shop current = shop(g, v);
            if (!v.menu && k >= 9 && k < 45 && (!g.canEdit() || current.ready)) {
                if (current.racks.containsKey(k - 9)) {
                    v.rack = k - 9;
                    v.slot = 0;
                    v.tab = Tab.RACK;
                    show(p, v);
                }
                return;
            }
            act(v, g, k, right);
        }

        if (g != null
                && active(g, v)
                && v.tab == Tab.SHOP
                && (k == 45 || k == 52 || !v.menu || (k >= 9 && k < 45))) {
            floorMode(p, v);
            return;
        }
        show(p, v);
    }

    private static boolean active(BakeryGame g, View v) {
        return g.phase != Phase.WAIT
                && g.phase != Phase.SITE
                && g.phase != Phase.END
                && !shop(g, v).out;
    }

    private static void act(View v, BakeryGame g, int k, boolean right) {
        Shop s = shop(g, v);
        if (g.phase == Phase.WAIT) {
            if (k == 22 && host(g, v)) g.start();
            else if (k >= 29 && k <= 33 && host(g, v)) g.last = 12 + (k - 29) * 6;
            return;
        }
        if (g.phase == Phase.END) {
            if (k == 50 || k == 51) v.tab = k == 50 ? Tab.REPORT : Tab.RANK;
            return;
        }
        if (s.out) return;
        if (g.phase == Phase.SITE) {
            if (k >= 18 && k < 30) g.choose(s, k - 18);
            return;
        }
        if (k >= 45) {
            v.tab =
                    switch (k) {
                        case 46 -> Tab.BUILD;
                        case 47 -> Tab.OVEN;
                        case 48 -> Tab.RESEARCH;
                        case 49 -> Tab.OFFICE;
                        case 50 -> Tab.REPORT;
                        case 51 -> Tab.RANK;
                        default -> Tab.SHOP;
                    };
            if (k == 52 && (g.phase == Phase.PREP || g.phase == Phase.REST)) {
                if (!s.stocked(false)) {
                    s.news = "진열대에 빵을 등록하세요";
                    return;
                }
                s.ready = !s.ready;
            }
            return;
        }
        if (k == 6) {
            v.tab = Tab.OVEN;
            return;
        }
        if (s.ready || k < 9) return;
        int index = k - 9;
        switch (v.tab) {
            case SHOP -> {
                if (!g.canEdit() || index == DOOR) return;
                if (v.erase) {
                    s.remove(index);
                    v.erase = false;
                } else if (s.racks.containsKey(index)) {
                    v.rack = index;
                    v.slot = 0;
                    v.tab = Tab.RACK;
                } else if (!s.floor.containsKey(index)) s.build(index, v.brush);
            }
            case BUILD -> {
                if (index < CATALOG.size() || k == 22) {
                    v.erase = k == 22;
                    if (!v.erase) v.brush = CATALOG.get(index);
                    v.tab = Tab.SHOP;
                }
            }
            case RACK -> {
                if (!g.canEdit()) return;
                if (k >= 27 && k < 27 + s.slots) {
                    v.slot = k - 27;
                    return;
                }
                if (k == 35 && right) {
                    if (!v.confirmWaste) {
                        v.confirmWaste = true;
                        return;
                    }
                    v.confirmWaste = false;
                    Tray t = Objects.requireNonNull(s.racks.get(v.rack)).trays.get(v.slot);
                    s.waste += t.stock;
                    t.stock = 0;
                    t.type = -1;
                    s.news = "판매 칸 비움";
                    return;
                }
                if (index < 12 && s.known[index] && s.register(v.rack, v.slot, index))
                    v.tab = Tab.SHOP;
            }
            case RESEARCH -> {
                if (index < 12 && g.canEdit()) s.study(index);
            }
            case OVEN -> {
                if (g.phase != Phase.PREP && g.phase != Phase.REST) {
                    s.news = "첫 제빵과 정비 중에만 직접 구울 수 있습니다";
                    return;
                }
                if (k == 31) {
                    s.oven = -1;
                    s.news = "제빵 중지";
                    return;
                }
                if (index < 12 && s.known[index]) {
                    s.oven = index;
                    s.news = MENU.get(index).name() + " 굽기 시작";
                }
            }
            case OFFICE -> {
                if (k == 27 || k == 28 || k == 29) {
                    int amount = k == 27 ? 10000 : k == 28 ? 100000 : 300000;
                    s.loan(right ? -amount : amount);
                }
                if (!g.canEdit()) return;
                if (k >= 9 && k <= 12) s.upgrade(k - 9);
                if ((k == 18 || k == 19) && right) s.upgrade(k - 14);
            }
            default -> {}
        }
    }

    private void draw(View v) {
        v.items.clear();
        BakeryGame g = games.get(v.room);
        if (g != null && g.phase != v.drawn) {
            v.drawn = g.phase;
            v.tab = g.phase == Phase.END ? Tab.RANK : g.phase == Phase.REST ? Tab.REPORT : Tab.SHOP;
            v.erase = false;
        }
        if (v.tab == Tab.EXIT) {
            v.item(22, OAK_DOOR, "돌아가기", GREEN, "화면을 닫아도 영업은 진행됩니다", "/부띠끄 명령으로 다시 열 수 있습니다");
            v.item(53, BARRIER, "정말 나가기", RED, "내 가게와 이번 판 기록이 사라집니다");
        } else if (g == null) {
            v.item(
                    4,
                    WRITABLE_BOOK,
                    "크리퍼 부띠끄",
                    GOLD,
                    "1~12인 · 각자 매장 운영",
                    "마지막 날 보유 금액으로 순위 결정",
                    "시간은 접속을 끊어도 흐릅니다");
            v.item(22, CRAFTING_TABLE, "새 방 만들기", GREEN, "혼자 시작하거나 친구를 기다리세요");
            v.invites.clear();
            int i = 27;
            for (var entry : games.entrySet()) {
                BakeryGame room = entry.getValue();
                if (room.phase != Phase.WAIT || room.shops.size() >= 12 || i >= 53) continue;
                v.invites.put(i, entry.getKey());
                v.item(
                        i++,
                        OAK_SIGN,
                        "#" + entry.getKey() + " " + room.shops.values().iterator().next().name,
                        GOLD,
                        room.shops.size() + "/12명 · " + room.last + "일",
                        "클릭하여 참가");
            }
        } else {
            Shop s = shop(g, v);
            if (g.phase == Phase.WAIT) {
                int i = 0;
                for (Shop other : g.shops.values())
                    v.item(
                            i++,
                            PLAYER_HEAD,
                            other.name,
                            other == s ? GREEN : WHITE,
                            "가게 이름 변경  /부띠끄 이름 가게명");
                v.item(
                        22,
                        BELL,
                        "#" + v.room + " · " + (host(g, v) ? "영업 시작" : "방장 대기 중"),
                        GOLD,
                        "친구가 /부띠끄 에서 이 방에 참가할 수 있습니다",
                        "부지 → 진열대 → 빵 등록 → 오븐",
                        "영업과 정비 각 90초 · 최종 보유액 경쟁",
                        "게임 속 자금은 서버 재화와 분리됩니다");
                for (i = 0; i < 5; i++) {
                    int d = 12 + i * 6;
                    v.item(
                            29 + i,
                            d == g.last ? LIME_DYE : GRAY_DYE,
                            d + "일",
                            d == g.last ? GREEN : GRAY,
                            "방장이 기간을 선택합니다");
                }
            } else {
                int seconds = Math.max(0, (g.remaining + 9) / 10);
                v.item(
                        0,
                        CLOCK,
                        "#"
                                + v.room
                                + " · "
                                + g.day
                                + "/"
                                + g.last
                                + "일 · "
                                + g.phase.title
                                + " "
                                + seconds
                                + "초",
                        GOLD,
                        g.phase == Phase.OPEN ? g.headline() : "시작 자금 74,500원",
                        g.goal() > 0 ? "점검 목표 " + g.goal() + "점" : "3·6·9일 점검 통과 시 생산량 두 배");
                v.item(
                        1,
                        GOLD_INGOT,
                        won(s.money),
                        YELLOW,
                        "매출 " + won(s.sales),
                        "지출 " + won(s.spent),
                        "부채 " + won(s.debt));
                v.item(
                        2,
                        EMERALD,
                        "판매 " + s.sold + "개",
                        GREEN,
                        "방문 " + s.guests + "명 · 구매 " + s.buyers + "명",
                        "디자인 " + s.design() + "점 · 생산 " + s.inspection + "배");
                v.item(4, NAME_TAG, s.news, AQUA, "화면 복귀 · /부띠끄 명령으로 복귀", "창을 닫아도 시간은 흐릅니다");
                if (g.phase == Phase.END) {
                    if (v.tab == Tab.REPORT) reports(v, s);
                    else rank(v, g);
                    v.item(50, WRITABLE_BOOK, "일별 결산", GREEN);
                    v.item(51, NETHER_STAR, "최종 순위", YELLOW);
                } else if (s.out) rank(v, g);
                else if (g.phase == Phase.SITE) {
                    for (int i = 0; i < 12; i++) {
                        int pos = i;
                        String occupant =
                                g.shops.values().stream()
                                        .filter(a -> a.site == pos)
                                        .map(a -> a.name)
                                        .findFirst()
                                        .orElse("");
                        v.item(
                                18 + i,
                                occupant.isEmpty() ? GRASS_BLOCK : BRICKS,
                                (i + 1) + "번 부지 " + occupant,
                                occupant.isEmpty() ? GREEN : GOLD,
                                "위치에 따른 보너스 없음",
                                "90초 안에 클릭하지 않으면 탈락");
                    }
                } else main(v, g, s);
            }
        }
        if (v.tab != Tab.EXIT) v.item(53, BARRIER, "나가기", RED, "한 번 더 눌러 퇴장", "ESC로 닫으면 계속 진행됩니다");
    }

    private static void main(View v, BakeryGame g, Shop s) {
        v.item(
                6,
                FURNACE,
                s.oven < 0 ? "오븐 대기" : MENU.get(s.oven).name() + " 굽는 중",
                GOLD,
                "진열대에 등록한 빵을 오븐에서 선택하세요",
                "가득 차면 자동으로 멈춥니다");
        v.item(
                8,
                PAPER,
                "진행 안내",
                YELLOW,
                "아래 메뉴로 이동합니다",
                "1. 매장 바닥 클릭으로 진열대 설치",
                "2. 설치한 진열대 클릭 → 빵 선택",
                "3. 오븐에서 같은 빵을 클릭",
                "4. 영업 중에는 손님이 직접 구매합니다",
                "5. 정비 때 확장·연구·재고 준비");
        v.item(
                45,
                OAK_DOOR,
                "매장 · " + s.name,
                AQUA,
                "현재 도구  " + (v.erase ? "철거" : v.brush.title),
                "위치  " + (s.site + 1) + "번 부지");
        v.item(46, BRICKS, "가구점", AQUA, "가구 선택 후 바닥을 클릭하세요");
        v.item(47, FURNACE, "오븐", GOLD, "첫 제빵과 정비 중 사용");
        v.item(48, BOOK, "레시피 연구", GOLD, "기본 빵 4종 · 추가 빵 8종");
        v.item(49, LECTERN, "인력·확장·대출", GREEN, "고용 및 확장은 준비 중에만 가능합니다");
        v.item(50, WRITABLE_BOOK, "일별 결산", GREEN, "매출 및 폐기 비용");
        v.item(51, NETHER_STAR, "보유 금액 순위", YELLOW, "최종일 보유 금액 기준");
        if (g.phase == Phase.PREP || g.phase == Phase.REST)
            v.item(
                    52,
                    s.ready ? LIME_DYE : CLOCK,
                    s.ready ? "준비 취소" : "준비 완료",
                    GREEN,
                    "전원이 준비하면 남은 시간을 건너뜁니다");
        switch (v.tab) {
            case SHOP -> floor(v, g, s);
            case BUILD -> {
                for (Build b : CATALOG)
                    v.item(
                            9 + CATALOG.indexOf(b),
                            FURNITURE.get(CATALOG.indexOf(b)),
                            b.title + " · " + won(s.cost(b)),
                            WHITE,
                            b == Build.SHELF
                                    ? "무료 " + s.freeRacks + "개 · 설치 후 클릭해서 빵 등록"
                                    : b == Build.WALL
                                            ? "무료 " + s.freeWalls + "개 · 동선 변경"
                                            : "디자인 +" + b.score() + " · 인근 구매 확률 증가",
                            "선택 후 매장 바닥 클릭");
                v.item(22, IRON_PICKAXE, "철거 도구", RED, "진열대와 벽은 회수됩니다", "장식은 환불되지 않습니다");
            }
            case RACK -> {
                if (g.canEdit() && !s.ready) breads(v, s);
                else {
                    Rack rack = Objects.requireNonNull(s.racks.get(v.rack));
                    for (int i = 0; i < s.slots; i++) {
                        Tray t = rack.trays.get(i);
                        v.item(
                                27 + i,
                                PAPER,
                                (i + 1)
                                        + "번 · "
                                        + (t.type < 0
                                                ? "빈 칸"
                                                : MENU.get(t.type).name()
                                                        + " "
                                                        + t.stock
                                                        + "/"
                                                        + s.capacity),
                                WHITE,
                                "정비 중에 변경할 수 있습니다");
                    }
                }
            }
            case RESEARCH, OVEN -> breads(v, s);
            case OFFICE -> office(v, s);
            case RANK -> rank(v, g);
            case REPORT -> reports(v, s);
            default -> {}
        }
    }

    private static void reports(View v, Shop s) {
        if (s.reports.isEmpty()) v.item(22, PAPER, "첫 영업 후 결산합니다", WHITE);
        for (Report r : s.reports)
            v.item(
                    8 + r.day(),
                    r.net() >= 0 ? EMERALD : REDSTONE,
                    r.day() + "일 순익 " + won(r.net()),
                    r.net() >= 0 ? GREEN : RED,
                    "방문 " + r.guests() + "명 · 구매 " + r.buyers() + "명",
                    "판매 " + r.sold() + "개 · 폐기 " + r.waste() + "개",
                    "매출 " + won(r.sales()),
                    "제빵·구입 " + won(r.costs()),
                    "급여·폐기·세금 " + won(r.fees()),
                    r.grade());
    }

    private static void rank(View v, BakeryGame g) {
        int i = 0;
        for (Shop shop : g.ranking()) {
            v.item(
                    9 + i,
                    i == 0 && !shop.out ? GOLD_BLOCK : PAPER,
                    (shop.out ? "탈락" : (i + 1) + "위") + "  " + shop.name,
                    shop.out ? RED : GOLD,
                    won(shop.money),
                    "부채 " + won(shop.debt),
                    "디자인 " + shop.design() + "점");
            i++;
        }
    }

    private static void floor(View v, BakeryGame g, Shop s) {
        for (int i = 0; i < 36; i++) {
            Build b = s.floor.get(i);
            if (i == DOOR) v.item(9 + i, OAK_DOOR, "출입구", YELLOW, "손님이 들어옵니다");
            else if (b == Build.SHELF) {
                Rack r = Objects.requireNonNull(s.racks.get(i));
                List<String> desc = new ArrayList<>();
                int stock = 0;
                for (int t = 0; t < s.slots; t++) {
                    Tray tray = r.trays.get(t);
                    stock += tray.stock;
                    desc.add(
                            tray.type < 0
                                    ? "빈 칸"
                                    : MENU.get(tray.type).name()
                                            + " "
                                            + tray.stock
                                            + "/"
                                            + s.capacity);
                }
                desc.add("클릭해서 판매할 빵 선택");
                v.item(
                        9 + i,
                        stock > 0 ? BARREL : CHEST,
                        "진열대 · " + stock + "개",
                        stock > 0 ? GREEN : YELLOW,
                        desc.toArray(String[]::new));
            } else if (b != null) v.item(i + 9, FURNITURE.get(CATALOG.indexOf(b)), b.title, WHITE);
            else
                v.item(
                        i + 9,
                        g.canEdit() ? BROWN_STAINED_GLASS_PANE : GRAY_STAINED_GLASS_PANE,
                        g.canEdit() && !s.ready ? "설치 · " + (v.erase ? "철거" : v.brush.title) : "통로",
                        GRAY);
        }
        for (Visitor guest : s.visitors)
            v.item(9 + guest.cell, PLAYER_HEAD, guest.kind, AQUA, "예산 " + won(guest.budget));
    }

    private static void breads(View v, Shop s) {
        for (int i = 0; i < MENU.size(); i++) {
            Bread b = MENU.get(i);
            String action =
                    switch (v.tab) {
                        case RACK -> "클릭 · " + (v.slot + 1) + "번 칸에 진열";
                        case OVEN -> "클릭 · 계속 굽기";
                        default -> s.known[i] ? "습득 완료" : "연구 · " + won(b.research());
                    };
            String note =
                    switch (i) {
                        case 6, 7 -> "딸기와 초코 중 한 종류만 연구";
                        case 9, 10 -> "크로와상과 고로케 중 한 종류만 연구";
                        default -> "선호 손님 · " + b.preference();
                    };
            v.item(
                    9 + i,
                    s.known[i] ? BREADS.get(i) : GRAY_DYE,
                    b.name() + " · " + won(s.price(i)),
                    s.known[i] ? WHITE : GRAY,
                    s.known[i] || v.tab == Tab.RESEARCH ? action : "먼저 연구하세요",
                    note,
                    "숙련 " + s.xp[i] + "회 · 100/250회 승급",
                    "한 번에 최대 "
                            + (4 * s.inspection * b.yieldCount())
                            + "개 · 기본 재료비 "
                            + won((long) s.price(i) * s.inspection));
        }
        if (v.tab == Tab.OVEN) v.item(31, RED_DYE, "굽기 중지", RED);
        if (v.tab == Tab.RACK) {
            Rack r = Objects.requireNonNull(s.racks.get(v.rack));
            for (int i = 0; i < s.slots; i++) {
                Tray t = r.trays.get(i);
                v.item(
                        27 + i,
                        i == v.slot ? LIME_DYE : GRAY_DYE,
                        (i + 1)
                                + "번 · "
                                + (t.type < 0
                                        ? "비어 있음"
                                        : MENU.get(t.type).name() + " " + t.stock + "개"),
                        WHITE,
                        "칸을 먼저 고르고 위에서 빵 선택");
            }
            v.item(
                    35,
                    LAVA_BUCKET,
                    v.confirmWaste ? "다시 눌러 폐기 확정" : "선택한 칸 폐기",
                    RED,
                    "판매하지 않은 빵이 사라집니다");
        }
    }

    private static void office(View v, Shop s) {
        v.item(9, CHEST, "진열 슬롯 " + s.slots + "/4", GOLD, "+1칸 · 100만원");
        v.item(10, BARREL, "칸당 용량 " + s.capacity + "/500", GOLD, "+100개 · 50만원");
        v.item(
                11,
                COOKED_BEEF,
                s.chef ? "요리사 근무 중" : "요리사 고용",
                GREEN,
                "70만원 · 매출 20%",
                "영업 중 자동으로 굽습니다");
        v.item(12, BELL, s.tout ? "호객 직원 근무 중" : "호객 직원 고용", GREEN, "70만원 · 매출 10%", "방문 확률 증가");
        if (s.chef) v.item(18, RED_DYE, "요리사 해고", RED);
        if (s.tout) v.item(19, RED_DYE, "호객 직원 해고", RED);
        for (int i = 0; i < 3; i++)
            v.item(
                    27 + i,
                    GOLD_NUGGET,
                    List.of("1만", "10만", "30만").get(i) + "원 · 대출",
                    YELLOW,
                    "현재 부채 " + won(s.debt),
                    "하루 한도 30만원 · 총 100만원",
                    "개점마다 이자 27.9% · 150만원 이상 부도");
    }

    void tick() {
        ticks++;
        if (ticks % 2 == 0)
            for (var entry : games.entrySet()) {
                BakeryGame game = entry.getValue();
                Phase prev = game.phase;
                game.step();
                if (prev != game.phase) {
                    for (var member : game.shops.entrySet()) {
                        Player p = Bukkit.getPlayer(member.getKey());
                        if (p == null) continue;
                        Shop s = member.getValue();
                        String summary = s.news;
                        if (game.phase == Phase.END && !s.out)
                            summary = (game.ranking().indexOf(s) + 1) + "위 · " + won(s.money);
                        if (playing(p)) continue;
                        p.sendMessage(
                                Component.text(
                                        "[크리퍼 부띠끄 #"
                                                + entry.getKey()
                                                + "] "
                                                + game.phase.title
                                                + " · "
                                                + summary
                                                + "   /부띠끄",
                                        AQUA));
                    }
                }
            }

        for (var entry : List.copyOf(cameras.entrySet())) {
            UUID id = entry.getKey();
            Player p = Bukkit.getPlayer(id);
            Camera cam = entry.getValue();
            View v = views.get(id);
            if (p == null || v == null) continue;
            if (cam.camera == null || !cam.camera.isValid()) {
                detach(p, true);
                continue;
            }
            boolean was = cam.ready;
            if (!attach(p, cam)) continue;
            BakeryGame g = games.get(v.room);
            if (!was) {
                v.actions.clear();
                if (g != null && active(g, v) && v.tab == Tab.SHOP) floorMode(p, v);
                else show(p, v);
            } else if (g != null && g.phase != v.drawn) {
                draw(v);
                if (active(g, v)
                        && (g.phase == Phase.FIT
                                || g.phase == Phase.PREP
                                || g.phase == Phase.OPEN
                                || g.phase == Phase.COUNT)) floorMode(p, v);
                else show(p, v);
            }
            if (ticks % 2 == 0) render(v, cam);
        }
        if (ticks % 20 == 0)
            for (View v : List.copyOf(views.values())) {
                BakeryGame g = games.get(v.room);
                if (Bukkit.getPlayer(v.owner) == null && (g == null || g.phase == Phase.END)) {
                    views.remove(v.owner);
                    if (g != null) release(v.room, g);
                }
            }
    }

    private boolean attach(Player p, Camera v) {
        var camera = v.camera;
        if (camera == null) return false;
        var step =
                v.link.step(
                        camera.getTrackedBy().contains(p), camera.equals(p.getSpectatorTarget()));
        v.ready = step == TideCamera.Step.READY;
        switch (step) {
            case READY -> {
                return true;
            }
            case WAIT -> {
                return false;
            }
            case EXIT -> {
                plugin.getSLF4JLogger()
                        .warn("Boutique camera tracking timed out for {}", p.getName());
                detach(p, true);
                p.sendMessage(Component.text("카메라 연결 지연 · /부띠끄 로 다시 열어 주세요", YELLOW));
            }
            case ATTACH -> {
                // The server can retain a target that the client has already discarded.
                v.attaching = true;
                try {
                    if (p.getSpectatorTarget() != null) p.setSpectatorTarget(null);
                    p.setSpectatorTarget(camera);
                } finally {
                    v.attaching = false;
                }
            }
        }
        return false;
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        for (UUID id : cameras.keySet()) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer != null) seating.hideFrom(e.getPlayer(), viewer);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void stop(PlayerStopSpectatingEntityEvent e) {
        Camera v = cameras.get(e.getPlayer().getUniqueId());
        if (v != null && !v.attaching) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void teleport(PlayerTeleportEvent e) {
        Camera v = cameras.get(e.getPlayer().getUniqueId());
        if (v == null || v.attaching) return;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) e.setCancelled(true);
        else if (!Board.WORLD.equals(e.getTo().getWorld().getName())) detach(e.getPlayer(), false);
    }

    // A player controlling the camera sends key changes, not free-flight movement.
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void drift(PlayerMoveEvent e) {
        if (e instanceof PlayerTeleportEvent) return;
        Camera v = cameras.get(e.getPlayer().getUniqueId());
        if (v == null || v.attaching || !v.ready) return;
        var camera = v.camera;
        if (camera == null || !camera.getWorld().equals(e.getTo().getWorld())) return;
        if (camera.getLocation().distanceSquared(e.getTo()) > 0.25 || e.getTo().getPitch() > -89f) {
            v.link.refresh();
            v.ready = false;
        }
    }

    void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) detach(p, true);
        views.clear();
        games.clear();
    }

    private void floorMode(Player p, View v) {
        BakeryGame g = games.get(v.room);
        Camera cam = cameras.get(v.owner);
        if (cam == null) return;
        if (g == null || !active(g, v)) {
            show(p, v);
            return;
        }
        v.tab = Tab.SHOP;
        if (!v.menu && v.actions.contains(45)) {
            render(v, cam);
            return;
        }
        v.menu = false;
        v.token = ++generation;
        v.actions.clear();
        v.confirmWaste = false;
        draw(v);
        render(v, cam);
        p.showDialog(BoutiqueMouse.dialog(v.wide, k -> key(v, k)));
    }

    private static Key key(View v, int id) {
        v.actions.add(id);
        return Key.key("boutique", v.token + "/" + id);
    }

    @EventHandler
    public void click(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!id.namespace().equals("boutique")
                || !(event.getCommonConnection() instanceof PlayerGameConnection connection))
            return;
        Player p = connection.getPlayer();
        String[] parts = id.value().split("/", -1);
        if (parts.length != 2) return;
        final int token, code;
        try {
            token = Integer.parseInt(parts[0]);
            code = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return;
        }
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            View v = views.get(p.getUniqueId());
                            if (!p.isOnline()
                                    || v == null
                                    || !playing(p)
                                    || v.token != token
                                    || !v.actions.contains(code)) return;
                            choose(p, v, code % 100, code >= 100);
                        });
    }

    private static ActionButton button(View v, int code, Component label, Component tooltip) {
        // The pack suppresses non-black glyphs with all RGB channels <= 63 as shadows.
        TextColor ink =
                GREEN.equals(label.color())
                        ? TextColor.color(0x06483e)
                        : RED.equals(label.color())
                                ? TextColor.color(0x791c13)
                                : TextColor.color(0x42190f);
        return ActionButton.builder(label.color(ink).shadowColor(ShadowColor.none()))
                .tooltip(tooltip)
                .width(136)
                .action(DialogAction.customClick(key(v, code), null))
                .build();
    }

    private static ActionButton simple(View v, int code, String label) {
        return button(v, code, Component.text(label, GOLD), Component.text(label));
    }

    private static String scaleName(int value) {
        return switch (value) {
            case 0 -> "항구 설정";
            case 9 -> "자동 추정";
            default -> Integer.toString(value);
        };
    }

    private static final TextColor CREAM = TextColor.color(0xfff5da);
    private static final TextColor HONEY = TextColor.color(0xffda91);

    private void settings(Player p, View v) {
        Camera cam = cameras.get(v.owner);
        if (cam == null) return;
        v.menu = true;
        v.token = ++generation;
        v.actions.clear();
        List<ActionButton> buttons = new ArrayList<>();
        for (int i = 0; i <= 9; i++)
            buttons.add(
                    button(
                            v,
                            i == 9 ? 94 : 80 + i,
                            Component.text(
                                    (v.scale == i ? "✓ " : "") + scaleName(i),
                                    v.scale == i ? GREEN : GOLD),
                            Component.text(scaleName(i))));
        cam.frame.dialog(1, 3, buttons.size());
        render(v, cam);
        var base =
                DialogBase.builder(Component.text("크리퍼 부띠끄 · GUI 크기", HONEY))
                        .body(
                                List.of(
                                        DialogBody.plainMessage(
                                                Component.text(
                                                        "항구 설정은 /설정 배율을 따릅니다.\n클릭이 어긋나면 게임의 GUI 크기와 맞춰 주세요.\n선택한 배율은 다음 접속에도 유지됩니다.",
                                                        CREAM))))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .build();
        var back = simple(v, 90, "돌아가기");
        p.showDialog(
                Dialog.create(
                        f ->
                                f.empty()
                                        .base(base)
                                        .type(
                                                DialogType.multiAction(buttons)
                                                        .columns(2)
                                                        .exitAction(back)
                                                        .build())));
    }

    private void show(Player p, View v) {
        Camera cam = cameras.get(v.owner);
        if (cam == null) return;
        v.menu = true;
        v.token = ++generation;
        v.actions.clear();
        draw(v);
        if (!cam.ready) {
            render(v, cam);
            return;
        }
        BakeryGame g = games.get(v.room);
        boolean play = g != null && active(g, v);
        boolean map = play && v.tab == Tab.SHOP;
        List<DialogBody> body = new ArrayList<>();
        List<ActionButton> buttons = new ArrayList<>();
        if (g == null || g.phase == Phase.WAIT)
            body.add(
                    DialogBody.plainMessage(
                            Component.text("항구에서 나만의 매장을 운영하세요", CREAM)
                                    .appendNewline()
                                    .append(
                                            Component.text(
                                                    "부지 선택  ›  진열대 배치  ›  빵 등록  ›  오븐", HONEY))));
        else {
            Shop s = shop(g, v);
            body.add(
                    DialogBody.plainMessage(
                            Component.text(
                                            g.day
                                                    + "/"
                                                    + g.last
                                                    + "일 · "
                                                    + g.phase.title
                                                    + "   "
                                                    + won(s.money)
                                                    + "   판매 "
                                                    + s.sold
                                                    + "개",
                                            HONEY)
                                    .appendNewline()
                                    .append(Component.text(s.news, CREAM))));
        }
        if (play && g != null && v.tab != Tab.EXIT) {
            Shop current = shop(g, v);
            Component info =
                    Component.text(
                            g.headline()
                                    + " · "
                                    + (current.oven < 0
                                            ? "오븐 대기"
                                            : MENU.get(current.oven).name() + " 굽는 중"),
                            CREAM);
            Entry balance = v.items.get(1), sales = v.items.get(2);
            if (balance != null && sales != null)
                info =
                        info.appendNewline()
                                .append(balance.label().color(HONEY).hoverEvent(balance.tooltip()))
                                .append(Component.text("    "))
                                .append(sales.label().color(HONEY).hoverEvent(sales.tooltip()));
            body.add(DialogBody.plainMessage(info));
        }
        if (map) {
            buttons.add(simple(v, 92, "매장으로"));
            body.add(DialogBody.plainMessage(Component.text("매장에서 진열대와 하단 메뉴를 직접 클릭하세요", CREAM)));
        }
        for (var pair : v.items.entrySet()) {
            int k = pair.getKey();
            Entry e = pair.getValue();
            if (v.tab != Tab.EXIT && g != null && g.phase != Phase.WAIT && k < 9) continue;
            if (map && k >= 9 && k < 45) continue;
            if (g == null && k == 4) continue;
            if (k == 53 && g == null && v.tab != Tab.EXIT) continue;
            if (k == 53 && v.tab != Tab.EXIT) {
                buttons.add(simple(v, 53, "판 나가기"));
                continue;
            }
            if (k == 45 && play) {
                if (!map) buttons.add(simple(v, 45, "매장으로"));
                continue;
            }
            boolean alternate =
                    (v.tab == Tab.OFFICE && (k == 18 || k == 19)) || (v.tab == Tab.RACK && k == 35);
            buttons.add(button(v, alternate ? k + 100 : k, e.label(), e.tooltip()));
            if (v.tab == Tab.OFFICE && k >= 27 && k <= 29)
                buttons.add(simple(v, k + 100, List.of("1만원", "10만원", "30만원").get(k - 27) + " 상환"));
        }
        if (v.tab != Tab.EXIT) {
            buttons.add(
                    button(
                            v,
                            95,
                            Component.text(v.wide ? "매장 크기 · 150%" : "매장 크기 · 100%", GOLD),
                            Component.text("클릭하면 화면과 클릭 영역을 함께 확대하거나 축소합니다. 화면이 잘리면 ESC로 돌아오세요.")));
            buttons.add(simple(v, 89, "GUI 크기 · " + scaleName(v.scale)));
            buttons.add(simple(v, 90, "새로고침"));
            if (play) buttons.add(simple(v, 91, "화면만 닫기"));
        }
        var exit = simple(v, play ? 92 : 91, play ? "매장 보기" : "화면 닫기");
        // Reserve an extra line for wrapping status messages during play.
        cam.frame.dialog(body.size(), play ? (map ? 6 : 5) : 2, buttons.size());
        render(v, cam);
        var base =
                DialogBase.builder(Component.text("크리퍼 부띠끄", HONEY))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(body)
                        .build();
        p.showDialog(
                Dialog.create(
                        f ->
                                f.empty()
                                        .base(base)
                                        .type(
                                                DialogType.multiAction(buttons)
                                                        .columns(2)
                                                        .exitAction(exit)
                                                        .build())));
    }
}
