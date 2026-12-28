package wiki.creeper.harbor.world.housing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.CustomBlockDef;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.content.DecorDef;

/**
 * Decor shop and palette menus, plus the decor items they hand out (split out of {@link
 * DecorManager}). Both are paged lists with the paging arrows in the bottom row; an entry's lore
 * has its facts first and, after an empty line, what a click does.
 */
final class DecorShop {

    private final WorldKit kit;

    private final Payments payments;
    private final Function<UUID, CompletableFuture<Integer>> bestTier;
    private final DecorManager decor;
    private final DecorCatalogue catalogue;

    DecorShop(
            WorldKit kit,
            Payments payments,
            Function<UUID, CompletableFuture<Integer>> bestTier,
            DecorManager decor,
            DecorCatalogue catalogue) {
        this.catalogue = catalogue;
        this.kit = kit;

        this.payments = payments;
        this.bestTier = bestTier;
        this.decor = decor;
    }

    private NamespacedKey tag() {
        return decor.tag();
    }

    private Optional<DecorDef> def(HarborId id) {
        return decor.def(id);
    }

    private void addCount(UUID uuid, HarborId id, int amount) {
        decor.addCount(uuid, id, amount);
    }

    private int count(UUID player, HarborId id) {
        return decor.count(player, id);
    }

    // ------------------------------------------------------------------ shop

    /** Decor shop (/부두 상점). */
    void openShop(Player player) {
        openShop(player, false, () -> true);
    }

    static boolean souvenir(DecorDef d) {
        if (d.kind() == DecorDef.Kind.TANK) return true;
        return switch (d.id().path()) {
            case "decor/creeper_plushie",
                    "decor/large_creeper_plushie",
                    "decor/anchor_statue",
                    "decor/lighthouse_model" ->
                    true;
            default -> false;
        };
    }

    void openShop(Player player, boolean souvenirs, BooleanSupplier active) {
        openShop(player, souvenirs, active, Department.BLOCK, null);
    }

    enum Department {
        BLOCK("블록", Material.OAK_PLANKS),
        FURNITURE("가구", Material.BARREL),
        TANK("수조", Material.TROPICAL_FISH_BUCKET),
        SPECIAL("특별 아이템", Material.NETHER_STAR);

        final String label;
        final Material icon;

        Department(String label, Material icon) {
            this.label = label;
            this.icon = icon;
        }

        static Department of(DecorDef d) {
            return switch (d.kind()) {
                case BLOCK -> BLOCK;
                case TANK -> TANK;
                case FURNITURE -> {
                    String id = d.id().path();
                    yield d.category().equals("statue")
                                    || d.category().equals("special")
                                    || id.endsWith("_plushie")
                                    || id.contains("hot_air_balloon")
                            ? SPECIAL
                            : FURNITURE;
                }
            };
        }
    }

    private void openShop(
            Player player,
            boolean souvenirs,
            BooleanSupplier active,
            Department selected,
            @Nullable PagedMenu<?> previous) {
        MessageService msg = kit.api().messages();
        List<DecorDef> defs =
                new ArrayList<>(kit.api().content().snapshot().all(DecorDef.TYPE).values());
        if (souvenirs) defs.removeIf(d -> !souvenir(d));
        else defs.removeIf(d -> Department.of(d) != selected);
        defs.sort(
                Comparator.comparingInt(
                                (DecorDef d) ->
                                        switch (d.category()) {
                                            case "wood" -> 0;
                                            case "stone" -> 1;
                                            case "glass" -> 2;
                                            default -> 3;
                                        })
                        .thenComparing(DecorDef::category)
                        .thenComparingLong(DecorDef::price)
                        .thenComparing(DecorDef::name));
        var _ =
                bestTier.apply(player.getUniqueId())
                        .thenAcceptAsync(
                                tier -> {
                                    if (!player.isOnline()
                                            || (previous != null
                                                    && player.getOpenInventory()
                                                                    .getTopInventory()
                                                                    .getHolder(false)
                                                            != previous)
                                            || !active.getAsBoolean()
                                            || kit.api().players().frozen(player.getUniqueId()))
                                        return;
                                    List<PagedMenu.Tab> tabs = new ArrayList<>();
                                    if (!souvenirs) {
                                        for (Department tab : Department.values()) {
                                            tabs.add(
                                                    new PagedMenu.Tab(
                                                            tabs.size() * 2,
                                                            Icons.of(
                                                                    tab.icon,
                                                                    Component.text(tab.label),
                                                                    List.of()),
                                                            selected == tab,
                                                            e -> {
                                                                if (selected != tab
                                                                        && active.getAsBoolean()) {
                                                                    openShop(
                                                                            player,
                                                                            false,
                                                                            active,
                                                                            tab,
                                                                            (PagedMenu<?>)
                                                                                    e.getInventory()
                                                                                            .getHolder(
                                                                                                    false));
                                                                }
                                                            }));
                                        }
                                    }
                                    PagedMenu<DecorDef> menu =
                                            new PagedMenu<>(
                                                    msg.get(
                                                            souvenirs
                                                                    ? "world.decor.souvenir_title"
                                                                    : "world.decor.shop_title"),
                                                    6,
                                                    defs,
                                                    d ->
                                                            new PagedMenu.Entry(
                                                                    icon(player, d, tier, true),
                                                                    e ->
                                                                            requestPurchase(
                                                                                    player,
                                                                                    d,
                                                                                    tier,
                                                                                    active,
                                                                                    (PagedMenu<?>)
                                                                                            e.getInventory()
                                                                                                    .getHolder(
                                                                                                            false))),
                                                    Icons.of(
                                                            Material.ARROW,
                                                            msg.get("world.decor.previous"),
                                                            List.of()),
                                                    Icons.of(
                                                            Material.ARROW,
                                                            msg.get("world.decor.next"),
                                                            List.of()),
                                                    tabs);
                                    if (!souvenirs) menu.caption(1, "departments");
                                    menu.show(player, 0);
                                },
                                kit.tasks().main());
    }

    private void requestPurchase(
            Player player, DecorDef d, int tier, BooleanSupplier active, PagedMenu<?> menu) {
        menu.afterClick(
                player,
                () -> {
                    if (active.getAsBoolean()) confirmBuy(player, d, tier, menu, active);
                });
    }

    private ItemStack icon(Player player, DecorDef d, int tier, boolean shop) {
        MessageService msg = kit.api().messages();
        List<Component> lore = new ArrayList<>();
        if (shop) {
            lore.add(
                    msg.get(
                            "world.decor.lore.price",
                            Placeholder.unparsed("price", String.valueOf(d.price())),
                            Placeholder.unparsed("amount", String.valueOf(d.amount()))));
            if (d.reputationMin() > tier) {
                lore.add(
                        msg.get(
                                "world.decor.lore.locked",
                                Placeholder.unparsed("tier", String.valueOf(d.reputationMin()))));
            }
        }
        lore.add(
                msg.get(
                        "world.decor.lore.owned",
                        Placeholder.unparsed(
                                "count", String.valueOf(count(player.getUniqueId(), d.id())))));
        if (!shop) {
            lore.add(Component.empty());
            lore.add(msg.get("world.decor.lore.take"));
            if (d.kind() == DecorDef.Kind.BLOCK) {
                // Only blocks come out more than one at a time
                lore.add(msg.get("world.decor.lore.take_many"));
            }
        } else if (d.reputationMin() <= tier) {
            lore.add(Component.empty());
            lore.add(msg.get("world.decor.lore.buy"));
        }
        return preview(d, lore);
    }

    ItemStack preview(DecorDef d, List<Component> lore) {
        var icon = Icons.of(base(d), Component.text(d.name()), lore, iconModel(d));
        // Mark catalogue content so UiIcons does not turn coloured blocks into control chips.
        if (d.kind() == DecorDef.Kind.BLOCK) {
            icon.editPersistentDataContainer(
                    data -> data.set(kit.key("block_preview"), PersistentDataType.BOOLEAN, true));
        }
        return icon;
    }

    /**
     * Icon model: the explicit model, otherwise the model of the Core furniture or custom block.
     */
    private @Nullable String iconModel(DecorDef d) {
        if (d.model() != null) {
            return d.model();
        }
        var snapshot = kit.api().content().snapshot();
        HarborId furniture = d.furniture();
        if (furniture != null) {
            return snapshot.get(FurnitureDef.TYPE, furniture).map(FurnitureDef::model).orElse(null);
        }
        HarborId block = d.block();
        if (block != null) {
            return snapshot.get(CustomBlockDef.TYPE, block)
                    .map(CustomBlockDef::itemModel)
                    .orElse(null);
        }
        return null;
    }

    private ItemStack base(DecorDef d) {
        if (d.block() != null) {
            return ItemStack.of(Material.NOTE_BLOCK);
        }
        String raw = d.material();
        Material m = raw == null ? null : Material.matchMaterial(raw);
        return ItemStack.of(m != null && m.isItem() ? m : Material.PAPER);
    }

    private void confirmBuy(
            Player player, DecorDef d, int tier, PagedMenu<?> menu, BooleanSupplier active) {
        if (d.reputationMin() > tier) {
            kit.send(
                    player,
                    "world.decor.locked",
                    Placeholder.unparsed("tier", String.valueOf(d.reputationMin())));
            return;
        }
        int page = menu.page();
        var world = player.getWorld();
        Runnable resume =
                () -> {
                    var _ =
                            kit.tasks()
                                    .later(
                                            1,
                                            () -> {
                                                if (player.isOnline()
                                                        && !player.isDead()
                                                        && player.getWorld().equals(world)
                                                        && !kit.api()
                                                                .players()
                                                                .frozen(player.getUniqueId())
                                                        && player.getOpenInventory().getType()
                                                                == org.bukkit.event.inventory
                                                                        .InventoryType.CRAFTING
                                                        && player.getItemOnCursor().isEmpty()
                                                        && active.getAsBoolean())
                                                    menu.show(player, page);
                                            });
                };
        player.closeInventory();
        MessageService msg = kit.api().messages();
        var answered = new java.util.concurrent.atomic.AtomicBoolean();
        kit.api()
                .dialogs()
                .confirm(
                        player,
                        msg.get("world.decor.buy_title"),
                        List.of(
                                msg.get(
                                        "world.decor.buy_body",
                                        Placeholder.unparsed("name", d.name()),
                                        Placeholder.unparsed("amount", String.valueOf(d.amount())),
                                        Placeholder.unparsed("price", String.valueOf(d.price())))),
                        msg.get("world.decor.yes"),
                        msg.get("world.decor.no"),
                        ok -> {
                            if (!answered.compareAndSet(false, true) || !active.getAsBoolean())
                                return;
                            if (ok) {
                                if (!def(d.id()).filter(d::equals).isPresent()) {
                                    kit.send(player, "world.pay.failed");
                                    return;
                                }
                                buy(player, d, resume);
                            } else resume.run();
                        });
    }

    private final java.util.Set<UUID> purchases = new java.util.HashSet<>();

    private void buy(Player player, DecorDef d, Runnable resume) {
        UUID uuid = player.getUniqueId();
        if (!player.isOnline() || kit.api().players().frozen(uuid) || !purchases.add(uuid)) return;
        var _ =
                catalogue
                        .available(d)
                        .whenCompleteAsync(
                                (available, error) -> {
                                    if (error != null)
                                        kit.log()
                                                .warn(
                                                        "Could not verify dock decor catalogue",
                                                        error);
                                    if (!player.isOnline() || kit.api().players().frozen(uuid)) {
                                        purchases.remove(uuid);
                                        return;
                                    }
                                    if (!Boolean.TRUE.equals(available)
                                            || !def(d.id()).filter(d::equals).isPresent()) {
                                        purchases.remove(uuid);
                                        kit.send(player, "world.decor.unavailable");
                                        resume.run();
                                        return;
                                    }
                                    charge(player, d, resume);
                                },
                                kit.tasks().main());
    }

    private void charge(Player player, DecorDef d, Runnable resume) {
        UUID uuid = player.getUniqueId();
        HarborId id = d.id();
        int amount = d.amount();
        var _ =
                payments.charge(
                                player,
                                d.price(),
                                LedgerReason.HOUSING_DECOR,
                                "decor:" + UUID.randomUUID(),
                                c -> HousingRepository.addDecor(c, uuid, id, amount))
                        .whenCompleteAsync(
                                (result, error) -> {
                                    purchases.remove(uuid);
                                    if (error != null) {
                                        kit.log().warn("Decor purchase failed", error);
                                        if (player.isOnline()) {
                                            kit.send(player, "world.pay.failed");
                                            resume.run();
                                        }
                                        return;
                                    }
                                    if (!player.isOnline()) return;
                                    resume.run();
                                    if (!result.isOk()) {
                                        kit.send(player, Payments.failKey(result));
                                        return;
                                    }
                                    decor.adjustOwned(uuid, id, amount);
                                    kit.send(
                                            player,
                                            "world.decor.bought",
                                            Placeholder.unparsed("name", d.name()),
                                            Placeholder.unparsed("amount", String.valueOf(amount)),
                                            Placeholder.unparsed(
                                                    "price", String.valueOf(d.price())));
                                },
                                kit.tasks().main());
    }

    // ------------------------------------------------------------------ palette

    /**
     * Decor palette (/부두 장식): only inside a plot the player may build in. Click for 1, shift-click
     * for 16.
     */
    void openPalette(Player player) {
        if (!decor.canBuild(player)) {
            kit.send(player, "world.decor.not_in_plot");
            return;
        }
        MessageService msg = kit.api().messages();
        UUID uuid = player.getUniqueId();
        List<DecorDef> mine = new ArrayList<>();
        for (Map.Entry<HarborId, Integer> e : decor.ownedOf(uuid).entrySet()) {
            if (e.getValue() > 0) {
                def(e.getKey()).ifPresent(mine::add);
            }
        }
        mine.sort(Comparator.comparing(DecorDef::category).thenComparing(DecorDef::name));
        boolean canDeposit =
                java.util.Arrays.stream(player.getInventory().getContents())
                        .anyMatch(stack -> decor.def(stack).isPresent());
        if (mine.isEmpty() && !canDeposit) {
            kit.send(player, "world.decor.empty");
            return;
        }
        // The menu redraws its current page after a take (counts in the lore), without reopening
        List<PagedMenu<DecorDef>> self = new ArrayList<>(1);
        Runnable refresh =
                () -> {
                    PagedMenu<DecorDef> m = self.isEmpty() ? null : self.getFirst();
                    if (m != null
                            && player.isOnline()
                            && player.getOpenInventory().getTopInventory().getHolder(false) == m) {
                        m.show(player, m.page());
                    }
                };
        PagedMenu<DecorDef> menu =
                new PagedMenu<>(
                        msg.get("world.decor.palette_title"),
                        6,
                        mine,
                        d ->
                                new PagedMenu.Entry(
                                        icon(player, d, 0, false),
                                        e ->
                                                take(
                                                        player,
                                                        d,
                                                        e.getClick() == ClickType.SHIFT_LEFT
                                                                ? 16
                                                                : 1,
                                                        refresh)),
                        Icons.of(Material.ARROW, msg.get("world.decor.previous"), List.of()),
                        Icons.of(Material.ARROW, msg.get("world.decor.next"), List.of()));
        menu.extra(
                3,
                Icons.of(
                        Material.CHEST,
                        msg.get("world.decor.take_all"),
                        List.of(msg.get("world.decor.take_all_hint"))),
                e -> takeAll(player, mine, refresh));
        menu.extra(
                5,
                Icons.of(
                        Material.BARREL,
                        msg.get("world.decor.put_all"),
                        List.of(msg.get("world.decor.put_all_hint"))),
                e -> {
                    if (decor.canBuild(player) && !pending.contains(player.getUniqueId())) {
                        decor.deposit(player, false);
                        var _ =
                                kit.tasks()
                                        .later(
                                                1,
                                                () -> {
                                                    if (decor.canBuild(player)
                                                            && player.getOpenInventory()
                                                                            .getTopInventory()
                                                                            .getHolder(false)
                                                                    == menu) openPalette(player);
                                                });
                    }
                });
        self.add(menu);
        menu.show(player, 0);
    }

    private final java.util.Set<UUID> pending = new java.util.HashSet<>();

    private void take(Player player, DecorDef d, int wanted, Runnable refresh) {
        int n = Math.min(wanted, count(player.getUniqueId(), d.id()));
        if (n > 0) withdraw(player, List.of(item(d, n)), refresh);
    }

    /** One stack of each kind first, then more stacks while empty slots remain. */
    private void takeAll(Player player, List<DecorDef> mine, Runnable refresh) {
        if (!decor.canBuild(player) || pending.contains(player.getUniqueId())) return;
        int free = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack == null || stack.isEmpty()) free++;
        }
        if (free == 0) {
            kit.send(player, "world.decor.no_space");
            return;
        }
        List<ItemStack> stacks = new ArrayList<>();
        Map<HarborId, Integer> used = new java.util.HashMap<>();
        while (stacks.size() < free) {
            int before = stacks.size();
            for (DecorDef d : mine) {
                int available = count(player.getUniqueId(), d.id()) - used.getOrDefault(d.id(), 0);
                if (available <= 0) continue;
                ItemStack stack = item(d, 1);
                int n = Math.min(available, stack.getMaxStackSize());
                stack.setAmount(n);
                stacks.add(stack);
                used.merge(d.id(), n, Integer::sum);
                if (stacks.size() == free) break;
            }
            if (before == stacks.size()) break;
        }
        withdraw(player, stacks, refresh);
    }

    private void withdraw(Player player, List<ItemStack> stacks, Runnable refresh) {
        UUID uuid = player.getUniqueId();
        if (stacks.isEmpty() || !decor.canBuild(player) || pending.contains(uuid)) return;
        Map<HarborId, Integer> totals =
                new java.util.TreeMap<>(Comparator.comparing(HarborId::toString));
        for (ItemStack stack : stacks) {
            totals.merge(decor.def(stack).orElseThrow().id(), stack.getAmount(), Integer::sum);
        }
        pending.add(uuid);
        totals.forEach((id, n) -> decor.adjustOwned(uuid, id, -n));
        refresh.run();
        var _ =
                kit.api()
                        .database()
                        .asyncVoid(
                                c -> {
                                    for (var entry : totals.entrySet()) {
                                        HousingRepository.takeDecor(
                                                c, uuid, entry.getKey(), entry.getValue());
                                    }
                                })
                        .whenCompleteAsync(
                                (v, error) -> {
                                    pending.remove(uuid);
                                    if (error != null) {
                                        if (player.isOnline()) {
                                            totals.forEach(
                                                    (id, n) -> decor.adjustOwned(uuid, id, n));
                                            kit.send(player, "world.decor.take_failed");
                                            refresh.run();
                                        }
                                        return;
                                    }
                                    // Permissions, session and capacity may all have changed during
                                    // the transaction.
                                    if (!decor.canBuild(player)) {
                                        decor.returnToPalette(uuid, totals);
                                        return;
                                    }
                                    var left =
                                            player.getInventory()
                                                    .addItem(stacks.toArray(ItemStack[]::new));
                                    if (!left.isEmpty()) {
                                        left.forEach(
                                                (index, rest) ->
                                                        addCount(
                                                                uuid,
                                                                decor.def(rest).orElseThrow().id(),
                                                                rest.getAmount()));
                                        kit.send(player, "world.decor.no_space");
                                        refresh.run();
                                    }
                                    kit.api().players().saveSoon(uuid);
                                },
                                kit.tasks().main());
    }

    ItemStack item(DecorDef d, int amount) {
        ItemStack stack = coreItem(d, amount).orElse(null);
        if (stack == null) {
            stack =
                    Icons.of(
                            base(d),
                            Component.text(d.name()),
                            List.of(kit.api().messages().get("world.decor.lore.item")),
                            d.model());
        }
        stack.setAmount(amount);
        stack.editPersistentDataContainer(
                pdc -> pdc.set(tag(), PersistentDataType.STRING, d.id().toString()));
        return stack;
    }

    /**
     * Core furniture or custom block item (item() adds the decor tag). The name is set to the decor
     * name.
     */
    private Optional<ItemStack> coreItem(DecorDef d, int amount) {
        HarborId furniture = d.furniture();
        HarborId block = d.block();
        Optional<ItemStack> stack =
                furniture != null
                        ? kit.api().furniture().furnitureItem(furniture)
                        : block != null
                                ? kit.api().furniture().blockItem(block, amount)
                                : Optional.empty();
        stack.ifPresent(
                s ->
                        s.setData(
                                io.papermc.paper.datacomponent.DataComponentTypes.ITEM_NAME,
                                Component.text(d.name())));
        return stack;
    }
}
