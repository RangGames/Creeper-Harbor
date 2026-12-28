package wiki.creeper.harbor.core.gui;

import java.util.List;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Paged chest GUI. Fills the top (rows-1) rows with entries and puts previous/next buttons on the
 * last row.
 *
 * @param <T> entry data
 */
public final class PagedMenu<T> extends Menu {

    /** Turns one entry into a button. */
    public record Entry(ItemStack icon, Menu.ClickHandler onClick) {}

    private final List<T> items;
    private final Function<T, Entry> render;
    private final ItemStack previous;
    private final ItemStack next;
    private final int perPage;
    private final java.util.Map<Integer, Entry> extras = new java.util.HashMap<>();
    private int page;
    private final List<Tab> tabs;

    public record Tab(int column, ItemStack icon, boolean active, Menu.ClickHandler onClick) {}

    public PagedMenu(
            Component title,
            int rows,
            List<T> items,
            Function<T, Entry> render,
            ItemStack previous,
            ItemStack next) {
        this(title, rows, items, render, previous, next, List.of());
    }

    public PagedMenu(
            Component title,
            int rows,
            List<T> items,
            Function<T, Entry> render,
            ItemStack previous,
            ItemStack next,
            List<Tab> tabs) {
        super(title, rows);
        this.tabs = List.copyOf(tabs);
        if (!tabs.isEmpty() && (rows < 3 || layout() == InventoryPage.PICK_FISH)) {
            throw new IllegalArgumentException("Tabs require a header, contents and footer");
        }
        if (rows < 2) {
            throw new IllegalArgumentException("페이지 GUI는 2줄 이상이어야 합니다");
        }
        this.items = List.copyOf(items);
        this.render = render;
        this.previous = previous;
        this.next = next;
        this.perPage =
                layout() == InventoryPage.PICK_FISH
                        ? 36
                        : (rows - 1 - (tabs.isEmpty() ? 0 : 1)) * 9;
        band(rows - 1);
    }

    /**
     * A button in the navigation row that stays on every page (columns 1-7; the arrows use 0 and
     * 8). {@link #show} clears the menu, so a button added with {@link #button} after the first
     * show is gone once the page is turned.
     */
    public PagedMenu<T> extra(int column, ItemStack icon, Menu.ClickHandler onClick) {
        extras.put(column, new Entry(icon, onClick));
        return this;
    }

    public int pageCount() {
        return Math.max(1, (items.size() + perPage - 1) / perPage);
    }

    public int page() {
        return page;
    }

    public void show(Player player, int requestedPage) {
        page = Math.clamp(requestedPage, 0, pageCount() - 1);
        invalidatePanel();
        caption(0, (page + 1) + " / " + pageCount());
        for (int slot = 0; slot < size(); slot++) {
            clear(slot);
        }
        int firstRow = tabs.isEmpty() ? 0 : 1;
        for (Tab tab : tabs) {
            button(tab.column(), tab.icon(), tab.onClick());
            selected(tab.column(), tab.active());
        }
        int start = page * perPage;
        for (int i = 0; i < perPage && start + i < items.size(); i++) {
            Entry entry = render.apply(items.get(start + i));
            button(
                    layout() == InventoryPage.PICK_FISH
                            ? i
                            : MenuGrid.slot(
                                    i,
                                    items.size() - start,
                                    firstRow,
                                    size() / 9 - 1 - firstRow,
                                    9),
                    entry.icon(),
                    entry.onClick());
        }
        int navRow = size() - 9;
        if (page > 0) {
            button(navRow, previous, e -> show(player, page - 1));
        }
        if (page < pageCount() - 1) {
            button(navRow + 8, next, e -> show(player, page + 1));
        }
        extras.forEach((column, entry) -> button(navRow + column, entry.icon(), entry.onClick()));
        if (layout() != null
                || player.getOpenInventory().getTopInventory().getHolder(false) != this) {
            open(player);
        }
    }
}
