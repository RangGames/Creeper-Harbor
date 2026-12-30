package wiki.creeper.harbor.core.gui;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.HarborSounds;

/**
 * Chest GUI. Each slot holds an item and a click action. {@link MenuListener} blocks players from
 * taking out or putting in items. Main thread only.
 *
 * <p>For a "silhouette slot", such as an unregistered species in the collection book, add an item
 * using the silhouette model as the button.
 */
public class Menu implements InventoryHolder {

    /** Sound played when a button is pressed. */
    public static final String CLICK_SOUND = "harbor:ui.click";

    /** Button click. */
    @FunctionalInterface
    public interface ClickHandler extends Consumer<InventoryClickEvent> {}

    private final Component title;
    private @Nullable InventoryPage layout;
    private @Nullable Component illustration;
    // Selection belongs to the backing state. Enchanted items can glint even on inactive tabs.
    private final java.util.BitSet coveredSlots = new java.util.BitSet();
    private final java.util.BitSet selectedSlots = new java.util.BitSet();

    public void selected(int slot, boolean on) {
        selectedSlots.set(slot, on);
    }

    final boolean selected(int slot) {
        return selectedSlots.get(slot);
    }

    private final Map<Integer, String> panelValues = new HashMap<>();

    private @Nullable GuideTopic guide;

    /** Attribute real opens to an activity independently of artwork, inventory title and locale. */
    public Menu guide(GuideTopic topic) {
        guide = topic;
        return this;
    }

    final @Nullable GuideTopic guideTopic() {
        return guide != null ? guide : InventoryGuides.lookup(layout, artworkKey());
    }

    public Menu design(InventoryPage page) {
        this.layout = page;
        return this;
    }

    public void caption(int index, String text) {
        panelValues.put(index, text);
    }

    String panelValue(int index, String fallback) {
        return panelValues.getOrDefault(index, fallback);
    }

    final @Nullable InventoryPage layout() {
        return layout;
    }

    final void invalidatePanel() {
        illustration = null;
    }

    final Component illustratedTitle(InventoryPage page) {
        var cached = illustration;
        if (cached != null) return cached;
        var result = InventoryPanels.render(page, inventory, title);
        illustration = result;
        return result;
    }

    // Only synthetic menu items are replaced. Never modify a player's stack or a deposit box.
    final void cover(int slot, int left, int top, int width, int height) {
        artwork(slot, left, top, width, height, true);
    }

    final void artwork(int slot, int left, int top, int width, int height, boolean hide) {
        var original = inventory.getItem(slot);
        if (original == null) return;
        var label = original.clone();
        if (!wiki.creeper.harbor.core.api.ItemModels.apply(label, PanelCanvas.LABEL)) return;
        label.setAmount(1);
        if (hide) {
            coveredSlots.set(slot);
            inventory.setItem(slot, label);
        }
        var handler = handlers.get(slot);
        if (handler == null) return;
        for (int i = 0; i < size(); i++) {
            int x = PanelCanvas.x(i), y = PanelCanvas.y(i);
            if (x < left
                    || x >= left + width
                    || y < top
                    || y >= top + height
                    || handlers.containsKey(i)
                    || inventory.getItem(i) != null) continue;
            inventory.setItem(i, label);
            handlers.put(i, handler);
        }
    }

    // The leading item remains visible. Extend only into vacant slots on the same row.
    final void extendRow(int slot) {
        var original = inventory.getItem(slot);
        if (original == null) return;
        var label = original.clone();
        if (!wiki.creeper.harbor.core.api.ItemModels.apply(label, PanelCanvas.LABEL)) return;
        label.setAmount(1);
        var handler = handlers.get(slot);
        for (int i = slot + 1; i < slot + 9 && i < size(); i++) {
            if (handlers.containsKey(i) || inventory.getItem(i) != null) continue;
            inventory.setItem(i, label);
            if (handler != null) handlers.put(i, handler);
        }
    }

    private final Set<Integer> bands = new TreeSet<>();
    private Inventory inventory;
    private boolean opened;
    private final Map<Integer, ClickHandler> handlers = new HashMap<>();
    private @Nullable Consumer<Player> onClose;

    /** Which screen this is: the code that built it (see {@link #screenOf}). */
    private final String screen;

    /** The menu this one was opened from; closing with Esc goes back to it. */
    private @Nullable Menu parent;

    private boolean detached;
    private boolean oneShot;

    /** How to draw this screen again with current data; used when going back to it. */
    private @Nullable Runnable redraw;

    /** A parent handed on to the menu that {@link #redraw} is about to open. */
    private record Handover(String screen, @Nullable Menu parent, long until) {}

    private static final Map<UUID, Handover> HANDOVERS = new HashMap<>();

    public Menu(Component title, int rows) {
        if (rows < 1 || rows > 6) {
            throw new IllegalArgumentException("상자 GUI는 1~6줄입니다: " + rows);
        }
        this.title = title;
        this.screen = screenOf();
        this.layout = InventoryPage.lookup(screen.substring(screen.lastIndexOf('.') + 1));
        this.inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    String artworkKey() {
        return screen.substring(screen.lastIndexOf('.') + 1);
    }

    /** Open another inventory after the click transaction, only if this menu is still visible. */
    public void afterClick(Player player, Runnable action) {
        var _ =
                Bukkit.getScheduler()
                        .runTask(
                                org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(Menu.class),
                                ifOpen(player, action));
    }

    public int size() {
        return inventory.getSize();
    }

    /** Puts a button in a slot. If handler is null, it is display-only. */
    public Menu button(int slot, ItemStack item, @Nullable ClickHandler handler) {
        var button = MenuLore.wrap(UiIcons.style(item, slot));
        // Late mail/boss counters replace the tooltip but must not obscure the caption.
        if (coveredSlots.get(slot)) {
            button = button.clone();
            wiki.creeper.harbor.core.api.ItemModels.apply(button, PanelCanvas.LABEL);
            button.setAmount(1);
        }
        inventory.setItem(slot, button);
        if (handler == null) {
            handlers.remove(slot);
        } else {
            handlers.put(slot, handler);
        }
        return this;
    }

    public Menu clear(int slot) {
        selectedSlots.clear(slot);
        coveredSlots.clear(slot);
        inventory.setItem(slot, null);
        handlers.remove(slot);
        return this;
    }

    public Menu onClose(Consumer<Player> action) {
        this.onClose = action;
        return this;
    }

    /**
     * Draws this row (0-based) as a control bar: a tinted band behind it. The first and last rows
     * of menus with three or more rows get one on their own when they hold only controls. Call
     * before the menu is first opened.
     */
    public Menu band(int row) {
        bands.add(row);
        return this;
    }

    /**
     * A menu that appears on its own (a prompt the server shows, such as a vote or a check) and so
     * never goes back to whatever the player happened to be looking at.
     */
    public Menu detached() {
        detached = true;
        return this;
    }

    /**
     * A menu that is used once (a picker whose choice is applied on click): a menu opened from it
     * goes back to this menu's parent instead, so the choice cannot be made a second time from a
     * stale copy.
     */
    public Menu oneShot() {
        oneShot = true;
        return this;
    }

    /**
     * How to draw this screen again from current data. Without it, going back shows this menu as it
     * was when it was left; with it, going back runs this instead (the menu it opens takes this
     * menu's place and keeps its parent). Use it where a stale copy would mislead, e.g. buttons
     * that cycle from the value they were drawn with.
     */
    public Menu onBack(Runnable redraw) {
        this.redraw = redraw;
        return this;
    }

    /**
     * For redraws that happen later (after a delay or a database call): runs the action only if the
     * player is still looking at this menu, so a menu does not pop up over whatever the player
     * moved on to in the meantime.
     */
    public Runnable ifOpen(Player player, Runnable action) {
        return () -> {
            if (showing(player)) {
                action.run();
            }
        };
    }

    /** Whether the player is looking at this menu right now. */
    public boolean showing(Player player) {
        return player.isOnline()
                && player.getOpenInventory().getTopInventory().getHolder(false)
                        instanceof Menu shown
                && shown.equals(this);
    }

    /** Whether the player is looking at any Harbor menu right now. */
    public static boolean anyOpen(Player player) {
        return player.isOnline()
                && player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu;
    }

    public void open(Player player) {
        if (!opened) {
            opened = true;
            applyBands();
            Handover handover = HANDOVERS.remove(player.getUniqueId());
            parent =
                    handover != null
                                    && handover.screen().equals(screen)
                                    && System.currentTimeMillis() < handover.until()
                            ? handover.parent()
                            : parentFor(player);
        }
        player.openInventory(inventory);
    }

    /**
     * Shows the menu this one was opened from again (proposed): called when the player closes the
     * menu themselves. The earlier menu comes back as it was; its buttons redraw it as usual.
     *
     * @return false if this menu was not opened from another one
     */
    boolean back(Player player) {
        Menu to = parent;
        if (to == null) {
            return false;
        }
        Runnable again = to.redraw;
        if (again == null) {
            player.openInventory(to.inventory);
            return true;
        }
        // The fresh menu replaces the stale one in the chain (it may open a moment later)
        HANDOVERS.put(
                player.getUniqueId(),
                new Handover(to.screen, to.parent, System.currentTimeMillis() + 5000));
        again.run();
        return true;
    }

    /**
     * The menu to go back to, decided when this menu first opens over the one the player is looking
     * at:
     *
     * <ul>
     *   <li>the same screen drawn again (another page, tab or filter): its parent is kept
     *   <li>a screen the player already came through (a back button): that screen's parent
     *   <li>any other screen: the menu being looked at
     * </ul>
     */
    private @Nullable Menu parentFor(Player player) {
        if (detached
                || !(player.getOpenInventory().getTopInventory().getHolder(false)
                        instanceof Menu shown)
                || shown.equals(this)) {
            return null;
        }
        Menu current = shown;
        while (current != null && current.oneShot) {
            current = current.parent;
        }
        for (Menu m = current; m != null; m = m.parent) {
            if (m.screen.equals(screen)) {
                return m.parent;
            }
        }
        return current;
    }

    /**
     * Class and method that created this menu, outside this package (a lambda counts as the method
     * it is written in). Menus are rebuilt on every redraw, so the instance cannot tell "the same
     * screen again" from "a screen opened from this one"; the place in the code can.
     */
    private static String screenOf() {
        return StackWalker.getInstance()
                .walk(
                        frames ->
                                frames.filter(
                                                f ->
                                                        !f.getClassName()
                                                                .startsWith(
                                                                        Menu.class
                                                                                .getPackageName()))
                                        .findFirst()
                                        .map(
                                                f ->
                                                        f.getClassName()
                                                                + "#"
                                                                + f.getMethodName()
                                                                        .replaceAll(
                                                                                "^lambda\\$(.+)\\$\\d+$",
                                                                                "$1"))
                                        .orElse(""));
    }

    /**
     * The bands are part of the title, which is fixed when an inventory is created; so the
     * inventory is made again with the same contents once the layout is known (first open).
     */
    private void applyBands() {
        // Illustrated screens already contain their own navigation wells and separators.
        if (this instanceof wiki.creeper.harbor.core.api.BareScreen
                || layout != null
                || this instanceof ChoiceMenu
                || MenuArt.illustrated(artworkKey())) return;
        int rows = size() / 9;
        Set<Integer> marked = new TreeSet<>(bands);
        if (rows >= 3) {
            if (controlRow(0)) {
                marked.add(0);
            }
            if (controlRow(rows - 1)) {
                marked.add(rows - 1);
            }
        }
        Component banded = UiIcons.banded(title, marked);
        if (banded.equals(title)) {
            return;
        }
        Inventory next = Bukkit.createInventory(this, size(), banded);
        next.setContents(inventory.getContents());
        inventory = next;
    }

    /** A row with at least one item, all of them menu icons or filler. */
    private boolean controlRow(int row) {
        boolean any = false;
        for (int i = row * 9; i < row * 9 + 9; i++) {
            ItemStack item = inventory.getItem(i);
            if (item == null || item.isEmpty()) {
                continue;
            }
            if (!UiIcons.isIcon(item)) {
                return false;
            }
            any = true;
        }
        return any;
    }

    void handleClick(InventoryClickEvent event) {
        ClickHandler handler = handlers.get(event.getRawSlot());
        if (handler != null) {
            if (event.getWhoClicked() instanceof Player player) {
                // Button click sound ('15. Sound' 4.5 ui.click). Display-only slots make no sound
                HarborSounds.play(player, CLICK_SOUND);
            }
            handler.accept(event);
        }
    }

    void handleClose(Player player) {
        Consumer<Player> action = onClose;
        if (action != null) {
            action.accept(player);
        }
    }
}
