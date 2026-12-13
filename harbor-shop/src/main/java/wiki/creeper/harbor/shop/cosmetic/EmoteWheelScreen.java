package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.data.EmoteWheel;
import wiki.creeper.harbor.shop.data.ShopProfile;

/**
 * The emote wheel (proposed), opened with Shift+F (shop.yml emote.quick_key): nine cells over the
 * open world, the main emote (the equipped one, {@code /이모트}) in the bigger middle cell. Left click
 * plays a cell's emote, right click (or a click on an empty cell) opens the list of owned emotes to
 * put one there; an emote already in another cell swaps places with it.
 *
 * <p>The screen is a six row chest screen held by a {@link BareScreen}, so the pack draws no window
 * and the world shows through. The boxes and the pose pictures are glyphs of the {@code
 * harbor:emote} font in the title. Cells are three slot columns wide; the top two cell rows are the
 * chest's rows 0-2 and 3-5 and the bottom one the player's three inventory rows (the drawn boxes
 * keep the design's even grid, so the bottom row's slots sit 14 px lower than its box). The slots
 * show {@link EmoteWheelPackets} items: an invisible model with the emote's name as the tooltip;
 * the player's own items stay off the screen until it closes. Main thread only.
 */
public final class EmoteWheelScreen implements Listener {

    private static final Key FONT = Key.key("harbor", "emote");

    /** Glyph order of the pack's sheets (emote_small.png, emote_large.png). */
    private static final List<String> PICTURES =
            List.of(
                    "empty",
                    "idle",
                    "wave",
                    "big_catch",
                    "cheer",
                    "clap",
                    "dance",
                    "heart",
                    "think",
                    "shiver",
                    "sit",
                    "nap",
                    "fart",
                    "angry",
                    "taunt",
                    "salute",
                    "bow",
                    "jacks",
                    "flex",
                    "shrug",
                    "facepalm",
                    "laugh",
                    "spin",
                    "robot",
                    "cry",
                    "point",
                    "disco",
                    "hooray",
                    "cancan");

    private static final char PANEL = '';

    /**
     * First of the nine panel-sized glyphs holding one cell's plus each (an empty cell), drawn
     * where the panel is so the plus sits on its box to the pixel.
     */
    private static final char PLUS = '';

    /** First small picture glyph of each cell row (each row its own height), and the large one. */
    private static final char[] SMALL_ROW = {'', '', ''};

    private static final char LARGE = '';

    private static final int PANEL_WIDTH = 162;
    private static final int SMALL_WIDTH = 36;
    private static final int LARGE_WIDTH = 70;

    /**
     * Left edge of each cell's picture, in panel pixels (the panel's left edge is 1 px left of
     * where the title starts). The middle row's outer pictures are centred in the part of their box
     * the middle box leaves showing.
     */
    private static final int[] PICTURE_X = {9, 63, 117, 3, 46, 122, 9, 63, 117};

    private static final String BLANK_MODEL = "harbor:ui/blank";

    private final ShopRuntime rt;
    private final EmoteManager emotes;
    private final CosmeticManager cosmetics;
    private final Set<UUID> open = new HashSet<>();

    public EmoteWheelScreen(ShopRuntime rt, EmoteManager emotes, CosmeticManager cosmetics) {
        this.rt = rt;
        this.emotes = emotes;
        this.cosmetics = cosmetics;
    }

    private MessageService msg() {
        return rt.api().messages();
    }

    /** Holder of the wheel's chest screen. */
    private static final class Holder implements BareScreen {
        private @Nullable Inventory inventory;

        @Override
        public Inventory getInventory() {
            Inventory inv = inventory;
            if (inv == null) {
                throw new IllegalStateException("emote wheel inventory not created yet");
            }
            return inv;
        }
    }

    // ------------------------------------------------------------------ cells

    /** The emote in each of the nine cells (null = empty). */
    private CosmeticDef[] cells(Player player) {
        UUID uuid = player.getUniqueId();
        ShopProfile profile = rt.profile(uuid);
        EmoteWheel wheel = wheel(uuid).ownedOnly(profile.owned());
        CosmeticDef[] cells = new CosmeticDef[EmoteWheel.CELLS];
        for (int i = 0; i < cells.length; i++) {
            HarborId id =
                    i == EmoteWheel.MAIN
                            ? profile.equipped().get(CosmeticDef.Category.EMOTE)
                            : wheel.at(i);
            cells[i] = id == null ? null : emote(id, profile).orElse(null);
        }
        return cells;
    }

    private java.util.Optional<CosmeticDef> emote(HarborId id, ShopProfile profile) {
        return rt.cosmetic(id)
                .filter(d -> d.category() == CosmeticDef.Category.EMOTE && profile.owns(id));
    }

    private EmoteWheel wheel(UUID uuid) {
        return rt.online(uuid).map(p -> p.get(EmoteWheel.COMPONENT)).orElse(EmoteWheel.EMPTY);
    }

    /**
     * Cell under a raw slot of the six row screen: chest rows 0-2 and 3-5, then the player's three
     * inventory rows; the hotbar is no cell (-1).
     */
    static int cellOf(int rawSlot) {
        int row;
        int column;
        if (rawSlot >= 0 && rawSlot < 54) {
            row = rawSlot / 9 / 3;
            column = rawSlot % 9;
        } else if (rawSlot >= 54 && rawSlot < 81) {
            row = 2;
            column = (rawSlot - 54) % 9;
        } else {
            return -1;
        }
        return row * 3 + column / 3;
    }

    // ------------------------------------------------------------------ the wheel

    public void open(Player player) {
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder) {
            // Closed first: its close would otherwise take away the new screen's packet filter
            player.closeInventory();
        }
        CosmeticDef[] cells = cells(player);
        Holder holder = new Holder();
        Inventory inventory = Bukkit.createInventory(holder, 54, title(cells));
        holder.inventory = inventory;
        List<ItemStack> view = new ArrayList<>(90);
        for (int raw = 0; raw < 90; raw++) {
            int cell = cellOf(raw);
            view.add(cell < 0 ? ItemStack.empty() : slotItem(cells[cell], cell));
        }
        // In place before the open packets go out, so the player's items never show
        EmoteWheelPackets.listen(player, view);
        player.openInventory(inventory);
        open.add(player.getUniqueId());
        player.sendActionBar(msg().get("shop.emote.wheel.hint"));
    }

    private Component title(CosmeticDef[] cells) {
        StringBuilder s = new StringBuilder();
        // The title starts 1 px right of the panel's left edge
        int pen = 1;
        pen = move(s, pen, 0);
        s.append(PANEL);
        pen += PANEL_WIDTH + 1;
        for (int i = 0; i < cells.length; i++) {
            if (cells[i] == null) {
                pen = move(s, pen, 0);
                s.append((char) (PLUS + i));
                pen += PANEL_WIDTH + 1;
                continue;
            }
            pen = move(s, pen, PICTURE_X[i]);
            int picture = picture(cells[i]);
            if (i == EmoteWheel.MAIN) {
                s.append((char) (LARGE + picture));
                pen += LARGE_WIDTH + 1;
            } else {
                s.append((char) (SMALL_ROW[i / 3] + picture));
                pen += SMALL_WIDTH + 1;
            }
        }
        return Component.text(s.toString(), NamedTextColor.WHITE)
                .font(FONT)
                .shadowColor(ShadowColor.none());
    }

    /** Index of a cell's picture in the sheets (unknown motion = standing). */
    private static int picture(CosmeticDef def) {
        int i = PICTURES.indexOf(def.emote());
        return i < 0 ? 1 : i;
    }

    /**
     * Appends spaces moving the pen from {@code from} to {@code to}: the font has ±1, 2, 4 … 256 px
     * spaces (U+E001-E009 forward, U+E011-E019 back).
     */
    private static int move(StringBuilder s, int from, int to) {
        int d = to - from;
        char base = d < 0 ? '' : '';
        int left = Math.abs(d);
        for (int bit = 0; left != 0; bit++, left >>= 1) {
            if ((left & 1) != 0) {
                s.append((char) (base + bit));
            }
        }
        return to;
    }

    /** What a cell's slots show: nothing visible, the emote's name and the clicks as tooltip. */
    private ItemStack slotItem(@Nullable CosmeticDef def, int cell) {
        ItemStack stack = ItemStack.of(Material.PAPER);
        stack.setData(DataComponentTypes.ITEM_MODEL, Key.key(BLANK_MODEL));
        List<Component> lore = new ArrayList<>();
        Component name;
        if (def == null) {
            name = msg().get("shop.emote.wheel.empty");
            lore.add(msg().get("shop.emote.wheel.empty_click"));
        } else {
            name =
                    msg().get(
                                    "item.name." + def.grade().key(),
                                    Placeholder.unparsed("name", def.name()));
            for (String l : def.lore()) {
                lore.add(MiniMessage.miniMessage().deserialize("<gray>" + l));
            }
            lore.add(Component.empty());
            lore.add(msg().get("shop.emote.wheel.left_click"));
            lore.add(msg().get("shop.emote.wheel.right_click"));
        }
        if (cell == EmoteWheel.MAIN) {
            lore.add(0, msg().get("shop.emote.wheel.main"));
        }
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(lore.stream().map(EmoteWheelScreen::noItalic).toList()));
        return stack;
    }

    private static Component noItalic(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!rt.settings().emote().quickKey() || !player.isSneaking()) {
            return;
        }
        event.setCancelled(true);
        open(player);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Holder)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        int cell = cellOf(event.getRawSlot());
        if (cell < 0) {
            return;
        }
        CosmeticDef def = cells(player)[cell];
        if (def == null || event.isRightClick()) {
            rt.tasks().later(1, () -> pick(player, cell));
            return;
        }
        player.closeInventory();
        emotes.play(player, def);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder(false) instanceof Holder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof Holder
                && event.getPlayer() instanceof Player player
                && open.remove(player.getUniqueId())) {
            EmoteWheelPackets.unlisten(player);
            // The close event fires while the wheel is still the open menu, so an update now
            // would go out under the wheel's container id, which a client that already closed it
            // drops; its inventory would stay blank. Resend once the inventory menu is back.
            rt.tasks()
                    .later(
                            1,
                            () -> {
                                if (player.isOnline() && !open.contains(player.getUniqueId())) {
                                    player.updateInventory();
                                }
                            });
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ picking

    /** The owned emotes, to put one in {@code cell}. */
    private void pick(Player player, int cell) {
        if (!player.isOnline()) {
            return;
        }
        ShopProfile profile = rt.profile(player.getUniqueId());
        List<CosmeticDef> owned =
                profile.owned().stream()
                        .map(id -> emote(id, profile).orElse(null))
                        .filter(java.util.Objects::nonNull)
                        .sorted(Comparator.comparing(CosmeticDef::name))
                        .toList();
        CosmeticDef[] cells = cells(player);
        int shown = Math.min(owned.size(), 28);
        int rows = 2 + Math.max(1, (shown + 6) / 7);
        Menu menu = new Menu(msg().get("shop.emote.wheel.pick_title"), rows);
        menu.band(rows - 1);
        for (int i = 0; i < shown; i++) {
            CosmeticDef def = owned.get(i);
            int at = indexOf(cells, def);
            menu.button(
                    9 * (1 + i / 7) + 1 + i % 7,
                    pickIcon(def, at, cell),
                    e -> {
                        put(player, cell, def);
                        rt.tasks().later(1, () -> open(player));
                    });
        }
        if (owned.isEmpty()) {
            menu.button(
                    13,
                    icon(Material.BARRIER, msg().get("shop.emote.wheel.pick_none"), List.of()),
                    null);
        }
        int bottom = 9 * (rows - 1);
        menu.button(
                bottom + 3,
                icon(Material.ARROW, msg().get("shop.emote.wheel.back"), List.of()),
                e -> rt.tasks().later(1, () -> open(player)));
        if (cells[cell] != null) {
            menu.button(
                    bottom + 5,
                    icon(Material.BUCKET, msg().get("shop.emote.wheel.clear"), List.of()),
                    e -> {
                        put(player, cell, null);
                        rt.tasks().later(1, () -> open(player));
                    });
        }
        menu.open(player);
    }

    private static int indexOf(CosmeticDef[] cells, CosmeticDef def) {
        for (int i = 0; i < cells.length; i++) {
            CosmeticDef c = cells[i];
            if (c != null && c.id().equals(def.id())) {
                return i;
            }
        }
        return -1;
    }

    private ItemStack pickIcon(CosmeticDef def, int at, int cell) {
        List<Component> lore = new ArrayList<>();
        for (String l : def.lore()) {
            lore.add(MiniMessage.miniMessage().deserialize("<gray>" + l));
        }
        lore.add(Component.empty());
        if (at == cell) {
            lore.add(msg().get("shop.emote.wheel.pick_here"));
        } else {
            if (at >= 0) {
                lore.add(msg().get("shop.emote.wheel.pick_swap"));
            }
            lore.add(msg().get("shop.emote.wheel.pick_click"));
        }
        ItemStack stack =
                icon(
                        Material.ARMOR_STAND,
                        msg().get(
                                        "item.name." + def.grade().key(),
                                        Placeholder.unparsed("name", def.name())),
                        lore);
        String motion = def.emote();
        if (motion != null) {
            ItemModels.apply(stack, "harbor:emote/" + motion);
        }
        return stack;
    }

    private static ItemStack icon(Material material, Component name, List<Component> lore) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        if (!lore.isEmpty()) {
            stack.setData(
                    DataComponentTypes.LORE,
                    ItemLore.lore(lore.stream().map(EmoteWheelScreen::noItalic).toList()));
        }
        return stack;
    }

    /**
     * Puts an emote in a cell (null empties it). An emote already in another cell moves there in
     * exchange for what this cell held. The middle cell is the equipped emote.
     */
    private void put(Player player, int cell, @Nullable CosmeticDef def) {
        CosmeticDef[] cells = cells(player);
        CosmeticDef before = cells[cell];
        if (def != null) {
            int from = indexOf(cells, def);
            if (from == cell) {
                return;
            }
            if (from >= 0) {
                set(player, from, before);
            }
        }
        set(player, cell, def);
    }

    private void set(Player player, int cell, @Nullable CosmeticDef def) {
        if (cell == EmoteWheel.MAIN) {
            if (def == null) {
                cosmetics.unequip(player, CosmeticDef.Category.EMOTE);
            } else {
                var _ = cosmetics.equip(player, def.id());
            }
            return;
        }
        UUID uuid = player.getUniqueId();
        HarborId id = def == null ? null : def.id();
        rt.online(uuid)
                .ifPresent(
                        p ->
                                p.set(
                                        EmoteWheel.COMPONENT,
                                        p.get(EmoteWheel.COMPONENT).with(cell, id)));
        var _ =
                rt.api()
                        .database()
                        .asyncVoid(c -> EmoteWheel.save(c, uuid, cell, id))
                        .exceptionally(
                                e -> {
                                    rt.log().error("이모트 칸 저장 실패 {} {}", uuid, cell, e);
                                    return null;
                                });
    }
}
