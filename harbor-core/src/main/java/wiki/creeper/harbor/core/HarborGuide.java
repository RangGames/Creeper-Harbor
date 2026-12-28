package wiki.creeper.harbor.core;

import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.core.gui.HarborPanel;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;

/** A shared guide for the main server and the lobby. All actions use player permissions. */
final class HarborGuide {
    private record Link(Material icon, String label, String hint, String command) {}

    private record Page(
            int slot,
            HarborPanel panel,
            String title,
            Material icon,
            NamedTextColor color,
            List<Link> links) {}

    private static final List<Page> PAGES =
            List.of(
                    new Page(
                            2,
                            HarborPanel.CATCH,
                            "어획과 수집",
                            Material.FISHING_ROD,
                            NamedTextColor.AQUA,
                            List.of(
                                    new Link(Material.BOOK, "물고기 도감", "아직 못 만난 어종을 찾아봐요", "도감"),
                                    new Link(
                                            Material.NAME_TAG,
                                            "최대어 기록",
                                            "어종별로 가장 큰 물고기를 비교해요",
                                            "기록"),
                                    new Link(
                                            Material.TROPICAL_FISH_BUCKET,
                                            "항구 수족관",
                                            "항구에 기부한 물고기를 살펴봐요",
                                            "수족관"),
                                    new Link(
                                            Material.WRITABLE_BOOK, "퀘스트", "진행 중인 목표를 확인해요", "퀘스트"),
                                    new Link(
                                            Material.KNOWLEDGE_BOOK,
                                            "항구 연대기",
                                            "지나온 이야기를 다시 읽어요",
                                            "연대기"),
                                    new Link(
                                            Material.FIREWORK_STAR,
                                            "스킬 트리",
                                            "직업에 맞는 낚시 기술을 살펴봐요",
                                            "스킬"))),
                    new Page(
                            4,
                            HarborPanel.MARKET,
                            "항구 시장",
                            Material.EMERALD,
                            NamedTextColor.GOLD,
                            List.of(
                                    new Link(Material.SPYGLASS, "시세표", "팔기 전에 어종별 가격을 확인해요", "시세"),
                                    new Link(Material.COD, "어획물 판매", "팔 물고기를 골라 판매해요", "판매"),
                                    new Link(
                                            Material.GOLD_INGOT, "경매장", "다른 선원이 올린 물건을 찾아봐요", "경매"),
                                    new Link(Material.CHEST, "우편함", "도착한 우편과 보상을 확인해요", "우편함"),
                                    new Link(Material.PAPER, "거래 내역", "골드가 오간 기록을 살펴봐요", "거래내역"),
                                    new Link(Material.ANVIL, "장비 수리", "다음 출항을 위해 장비를 손봐요", "수리"))),
                    new Page(
                            6,
                            HarborPanel.SOCIAL,
                            "친구와 교류",
                            Material.NAUTILUS_SHELL,
                            NamedTextColor.GREEN,
                            List.of(
                                    new Link(
                                            Material.PLAYER_HEAD,
                                            "내 프로필",
                                            "내 정보가 어떻게 보이는지 확인해요",
                                            "정보"),
                                    new Link(
                                            Material.TOTEM_OF_UNDYING,
                                            "친구 목록",
                                            "친구를 찾거나 새 친구를 추가해요",
                                            "친구"),
                                    new Link(Material.NAME_TAG, "칭호", "이름과 함께 보여 줄 칭호를 골라요", "칭호"),
                                    new Link(
                                            Material.NAUTILUS_SHELL,
                                            "소라톡",
                                            "대화 목록을 열어 이야기를 이어가요",
                                            "톡"),
                                    new Link(
                                            Material.OAK_SIGN, "오픈 채팅", "함께 이야기할 대화방을 찾아요", "톡 오픈"),
                                    new Link(
                                            Material.GLASS_BOTTLE,
                                            "병편지",
                                            "바다에 편지를 띄우거나 읽어 봐요",
                                            "병편지"))));

    private static final List<Link> LOBBY_MARKET =
            List.of(
                    new Link(Material.SPYGLASS, "시세표", "어종별 가격을 비교해요", "시세"),
                    new Link(Material.GOLD_INGOT, "경매 둘러보기", "가격과 남은 시간, 판매자를 확인해요", "경매"),
                    new Link(Material.COD, "내 출품 목록", "내가 올린 매물을 모아 봐요", "경매 내목록"),
                    new Link(Material.CHEST, "우편함", "편지를 읽고 선물을 받아요", "우편함"),
                    new Link(Material.WRITABLE_BOOK, "경매 기록", "팔거나 산 물건과 낙찰가를 확인해요", "경매 기록"),
                    new Link(Material.PAPER, "거래 내역", "골드와 물비늘이 오간 기록을 살펴봐요", "거래내역"));
    private final Plugin plugin;
    private final ServerRole role;

    private HarborGuide(Plugin plugin, ServerRole role) {
        this.plugin = plugin;
        this.role = role;
    }

    static void register(Commands commands, Plugin plugin, ServerRole role) {
        if (role != ServerRole.MAIN && role != ServerRole.LOBBY) return;
        HarborGuide guide = new HarborGuide(plugin, role);
        var root =
                Commands.literal("항구수첩")
                        .requires(src -> src.getExecutor() instanceof Player)
                        .executes(
                                ctx -> guide.open(ctx.getSource().getExecutor(), PAGES.getFirst()));
        for (Page page : PAGES) {
            root.then(
                    Commands.literal(page.title.replace(" ", ""))
                            .executes(ctx -> guide.open(ctx.getSource().getExecutor(), page)));
        }
        commands.register(root.build(), "어획과 수집 · 항구 시장 · 친구와 교류", List.of());
    }

    private int open(@Nullable Entity executor, Page selected) {
        if (!(executor instanceof Player player)) return 0;
        Menu menu =
                new Menu(selected.panel.title(Component.text("항구 수첩  ·  " + selected.title)), 5);
        for (Page page : PAGES) {
            boolean active = page.equals(selected);
            menu.button(
                    page.slot,
                    MenuIcons.of(
                            page.icon,
                            Component.text(
                                    (active ? "◆ " : "") + page.title,
                                    active ? page.color : NamedTextColor.WHITE),
                            List.of(
                                    Component.text(
                                            active ? "보고 있는 탭" : "클릭해서 이동", NamedTextColor.GRAY))),
                    active ? null : event -> later(player, menu, () -> open(player, page)));
        }
        boolean lobby = role == ServerRole.LOBBY;
        var links = lobby && selected.panel == HarborPanel.MARKET ? LOBBY_MARKET : selected.links;
        for (int i = 0; i < links.size(); i++) {
            Link link = links.get(i);
            if (lobby)
                link =
                        switch (link.command()) {
                            case "시세" ->
                                    wiki.creeper.harbor.core.api.Harbor.api()
                                                            .modifiers()
                                                            .value(
                                                                    player.getUniqueId(),
                                                                    wiki.creeper.harbor.core.api
                                                                            .StatKey.of(
                                                                            "market_info"))
                                                    < 1
                                            ? new Link(
                                                    Material.KNOWLEDGE_BOOK,
                                                    "시세 정보 스킬",
                                                    "경제 계열 ‘시세 정보’ 1랭크부터 시세표가 열려요",
                                                    "스킬")
                                            : link;
                            case "수족관" ->
                                    new Link(
                                            link.icon(),
                                            "수족관 둘러보기",
                                            "기부된 어종과 전시 현황을 확인해요",
                                            link.command());
                            case "퀘스트" ->
                                    new Link(
                                            link.icon(),
                                            "퀘스트",
                                            "로비 퀘스트와 항구에서 이어갈 목표를 확인해요",
                                            link.command());
                            default -> link;
                        };
            int slot = 11 + (i % 3) * 2 + (i / 3) * 18;
            String command = link.command();
            var icon = org.bukkit.inventory.ItemStack.of(link.icon());
            if (link.icon() == Material.PLAYER_HEAD) {
                icon.setData(
                        io.papermc.paper.datacomponent.DataComponentTypes.PROFILE,
                        io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile(
                                player.getPlayerProfile()));
            }
            menu.button(
                    slot,
                    MenuIcons.of(
                            icon,
                            Component.text(link.label(), selected.color),
                            List.of(
                                    Component.text(link.hint(), NamedTextColor.GRAY),
                                    Component.text("열기  ·  /" + command, selected.color))),
                    event -> later(player, menu, () -> player.performCommand(command)));
        }
        menu.button(
                40,
                MenuIcons.of(
                        Material.BARRIER,
                        Component.text("수첩 닫기", NamedTextColor.RED),
                        List.of(Component.text("G 키로 다시 열 수 있어요", NamedTextColor.GRAY))),
                event -> later(player, menu, player::closeInventory));
        menu.open(player);
        return 1;
    }

    private void later(Player player, Menu menu, Runnable action) {
        plugin.getServer()
                .getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (player.isOnline()
                                    && menu.equals(
                                            player.getOpenInventory()
                                                    .getTopInventory()
                                                    .getHolder(false))) {
                                action.run();
                            }
                        });
    }
}
