package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestServices;

/** Five rows share the question board layout, with navigation in the last row. */
public final class QuestBook {

    /** Tab. */
    public enum Tab {
        ACTIVE,
        AVAILABLE,
        COMPLETED
    }

    private static final int ROWS = 6;

    private static final int COLUMNS = 9;
    private static final int PER_PAGE = ROWS - 1;
    private static final int NAV = 45;

    private final HarborApi api;
    private final QuestServices q;
    private final QuestDialogs dialogs;
    private final QuestBookIcons icons;

    public QuestBook(HarborApi api, QuestServices q, QuestDialogs dialogs) {
        this.api = api;
        this.q = q;
        this.dialogs = dialogs;
        this.icons = new QuestBookIcons(api, q);
    }

    private MessageService msg() {
        return api.messages();
    }

    private QuestEngine engine() {
        return q.engine();
    }

    public void open(Player player) {
        open(player, Tab.ACTIVE, 0);
    }

    public void open(Player player, Tab tab, int page) {
        HarborPlayer hp = api.players().get(player);
        if (engine().isViewOnly()) {
            // Nothing clears the availability cache on a view-only server (no quest listener), and
            // the player's progress changes on the main server in between
            engine().invalidate(hp.uuid());
        }
        List<QuestDef> quests = quests(hp, tab);
        int pages = Math.max(1, (quests.size() + PER_PAGE - 1) / PER_PAGE);
        int shownPage = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg().get(
                                        "quest.book.title",
                                        Placeholder.component(
                                                "tab", msg().get("quest.book.tab." + key(tab))),
                                        Placeholder.unparsed("page", String.valueOf(shownPage + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        ROWS);
        menu.design(wiki.creeper.harbor.core.gui.InventoryPage.QUESTS);
        menu.selected(slot(tab), true);
        tabs(menu, player, hp, tab);
        shortcuts(menu, player, tab, shownPage);
        int start = shownPage * PER_PAGE;
        menu.caption(
                0,
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                                .serialize(msg().get("quest.book.tab." + key(tab)))
                        + "  ·  "
                        + (shownPage + 1)
                        + "/"
                        + pages);
        for (int i = 0; i < PER_PAGE && start + i < quests.size(); i++) {
            QuestDef def = quests.get(start + i);
            int first = i * COLUMNS;
            var row = icons.icon(player, hp, def);
            menu.caption(first + 1, listName(def));
            menu.caption(first + 2, row.status());
            menu.button(
                    first,
                    row.item(),
                    e -> {
                        ClickType click = e.getClick();
                        if (click.isLeftClick() || click.isRightClick())
                            menu.afterClick(
                                    player, () -> click(player, def, tab, shownPage, click));
                    });
        }
        if (quests.isEmpty()) {
            menu.button(
                    18,
                    MenuIcons.icon(
                            Material.PAPER,
                            msg().get("quest.book.empty." + key(tab)),
                            List.of(msg().get("quest.book.empty_hint")),
                            false),
                    null);
        }
        if (shownPage > 0) {
            menu.button(
                    NAV,
                    MenuIcons.icon(Material.ARROW, msg().get("quest.menu.previous")),
                    e -> open(player, tab, shownPage - 1));
        }
        if (shownPage < pages - 1) {
            menu.button(
                    NAV + 8,
                    MenuIcons.icon(Material.ARROW, msg().get("quest.menu.next")),
                    e -> open(player, tab, shownPage + 1));
        }
        menu.guide(GuideTopic.QUESTS).open(player);
    }

    static String listName(QuestDef def) {
        return (def.main() ? "[메인] " : def.type().board() ? "[의뢰] " : "[일반] ") + def.name();
    }

    private void tabs(Menu menu, Player player, HarborPlayer hp, Tab current) {
        tab(menu, player, hp, Tab.ACTIVE, current, Material.WRITABLE_BOOK);
        tab(menu, player, hp, Tab.AVAILABLE, current, Material.SPYGLASS);
        tab(menu, player, hp, Tab.COMPLETED, current, Material.MAP);
    }

    // ------------------------------------------------------------------ Bottom row

    private void shortcuts(Menu menu, Player player, Tab current, int page) {

        if (engine().isViewOnly()) {
            chronicle(menu, player);
            return;
        }
        var board =
                MenuIcons.icon(
                        Material.CHEST,
                        msg().get("quest.book.board"),
                        List.of(msg().get("quest.book.board_hint")),
                        false);
        wiki.creeper.harbor.core.api.ItemModels.apply(board, "harbor:ui/reef_chest");
        menu.button(
                NAV + 5,
                board,
                e -> {
                    player.closeInventory();
                    dialogs.boardRoot(player);
                });
        chronicle(menu, player);
        boolean barOn = q.trackerBar().alwaysOn(player.getUniqueId());
        menu.selected(NAV + 7, barOn);
        menu.button(
                NAV + 7,
                MenuIcons.icon(
                        Material.BELL,
                        msg().get(barOn ? "quest.book.tracker_on" : "quest.book.tracker_off"),
                        List.of(msg().get("quest.book.tracker_hint")),
                        barOn),
                e -> {
                    var _ =
                            q.trackerBar()
                                    .toggle(player)
                                    .thenAccept(
                                            on -> {
                                                if (Menu.anyOpen(player)) {
                                                    open(player, current, page);
                                                }
                                            });
                });
    }

    private void chronicle(Menu menu, Player player) {
        menu.button(
                NAV + 6,
                MenuIcons.icon(
                        Material.CLOCK,
                        msg().get("quest.book.chronicle"),
                        List.of(msg().get("quest.book.chronicle_hint")),
                        false),
                e -> {
                    player.closeInventory();
                    q.chronicle().open(player);
                });
    }

    private void tab(
            Menu menu, Player player, HarborPlayer hp, Tab tab, Tab current, Material icon) {
        var hints = new ArrayList<net.kyori.adventure.text.Component>();
        hints.add(msg().get("quest.book.tab_hint." + key(tab)));
        if (tab == Tab.AVAILABLE) {
            var local = q.open(hp);
            for (var type : QuestType.values()) {
                int count = engine().activeCount(hp, type);
                if (count >= engine().activeLimit()) {
                    hints.add(
                            msg().get(
                                            "quest.error.active_limit",
                                            Placeholder.component(
                                                    "type", msg().get("quest.type." + type.key())),
                                            Placeholder.unparsed(
                                                    "limit",
                                                    String.valueOf(engine().activeLimit()))));
                    long elsewhere =
                            count - local.stream().filter(e -> e.getKey().type() == type).count();
                    if (elsewhere > 0)
                        hints.add(
                                msg().get(
                                                "quest.read.elsewhere",
                                                Placeholder.unparsed(
                                                        "count", Long.toString(elsewhere))));
                }
            }
        }
        menu.button(
                slot(tab),
                MenuIcons.icon(
                        icon,
                        msg().get(
                                        tab == current
                                                ? "quest.book.tab_selected"
                                                : "quest.book.tab_other",
                                        Placeholder.component(
                                                "tab", msg().get("quest.book.tab." + key(tab))),
                                        Placeholder.unparsed(
                                                "count", String.valueOf(quests(hp, tab).size()))),
                        hints,
                        tab == current),
                tab == current ? null : e -> open(player, tab, 0));
    }

    static int slot(Tab tab) {
        return switch (tab) {
            case COMPLETED -> NAV + 2;
            case ACTIVE -> NAV + 3;
            case AVAILABLE -> NAV + 4;
        };
    }

    private static String key(Tab tab) {
        return tab.name().toLowerCase(java.util.Locale.ROOT);
    }

    // ------------------------------------------------------------------ List

    /**
     * Quests of the tab. In progress: main → ready to turn in → the rest; other tabs in ID order.
     * Board requests only while in progress.
     */
    List<QuestDef> quests(HarborPlayer hp, Tab tab) {
        List<QuestDef> found = new ArrayList<>();
        if (tab == Tab.ACTIVE) {
            for (Map.Entry<QuestDef, QuestEntry> e : q.open(hp)) {
                found.add(e.getKey());
            }
            found.sort(
                    Comparator.comparing((QuestDef d) -> !d.main())
                            .thenComparing(d -> engine().avail(hp, d).state() != QuestState.READY)
                            .thenComparing(d -> d.id().id().toString()));
            return found;
        }
        QuestState want = tab == Tab.AVAILABLE ? QuestState.AVAILABLE : QuestState.COMPLETED;
        for (QuestDef def : engine().defs()) {
            if (def.type().board()
                    || (def.type() == QuestType.HIDDEN && want == QuestState.AVAILABLE)) {
                continue;
            }
            if (engine().avail(hp, def).state() == want) {
                found.add(def);
            }
        }
        if (tab == Tab.AVAILABLE) found.sort(wiki.creeper.harbor.quest.service.Lessons.ORDER);
        else
            found.sort(
                    Comparator.comparing((QuestDef d) -> !d.main())
                            .thenComparing(d -> d.id().id()));
        return found;
    }

    // ------------------------------------------------------------------ Clicks

    private void click(Player player, QuestDef def, Tab tab, int page, @Nullable ClickType click) {
        HarborPlayer hp = api.players().get(player);
        Runnable back = () -> open(player, tab, page);
        if (engine().def(def.id()).filter(def::equals).isEmpty()) {
            back.run();
            return;
        }
        var stored = engine().avail(hp, def).state();
        if (switch (tab) {
            case ACTIVE -> !stored.open();
            case AVAILABLE -> stored != QuestState.AVAILABLE;
            case COMPLETED -> stored != QuestState.COMPLETED;
        }) {
            back.run();
            return;
        }
        QuestState state = engine().visibleState(player, def, stored);
        if (tab == Tab.COMPLETED
                || (tab == Tab.AVAILABLE
                        && (!engine().runsHere(def) || (click != null && click.isRightClick())))) {
            player.closeInventory();
            dialogs.info(player, def, tab == Tab.COMPLETED, back);
            return;
        }
        if (!engine().runsHere(def)) {
            player.closeInventory();
            dialogs.detail(player, def, back);
            return;
        }
        boolean right = click != null && click.isRightClick();
        boolean shift = click != null && click.isShiftClick();
        switch (tab) {
            case ACTIVE -> {
                if (right && shift) {
                    if (QuestDisplay.capture(api, q, player, def, stored).abandonable()) {
                        player.closeInventory();
                        dialogs.confirmAbandon(player, def);
                    }
                } else if (right) {
                    player.closeInventory();
                    dialogs.detail(player, def, back);
                } else if (state == QuestState.READY && def.turnInNpc().isEmpty()) {
                    player.closeInventory();
                    var _ = engine().turnIn(player, def.id());
                } else if (state != QuestState.COMPLETING) {
                    if (engine().track(player, def.id()) && def.lobby()) {
                        // Lobby objectives often have no waypoint. Reveal the action bar
                        // immediately.
                        player.closeInventory();
                    } else {
                        open(player, tab, page);
                    }
                }
            }
            case AVAILABLE -> {
                NpcId start = def.startNpc();
                if (start == null) {
                    player.closeInventory();
                    dialogs.offer(player, def);
                } else {
                    player.closeInventory();
                    engine().guideOffer(player, def);
                }
            }
            case COMPLETED -> {}
        }
    }
}
