package wiki.creeper.harbor.world.housing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.CustomBlockDef;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.core.api.DockDelivery;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.content.DecorDef;

/** Dock and aquarium shops. */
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
                                                                    icon(d, tier),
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

    private ItemStack icon(DecorDef d, int tier) {
        MessageService msg = kit.api().messages();
        List<Component> lore = new ArrayList<>();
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
        if (d.reputationMin() <= tier) {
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
        ItemStack stack = item(d, amount);
        if (player.isDead() || !DockBag.fits(player, stack)) {
            purchases.remove(uuid);
            kit.send(player, "world.decor.no_space");
            resume.run();
            return;
        }
        var payment =
                payments.charge(
                        player,
                        d.price(),
                        LedgerReason.HOUSING_DECOR,
                        "decor:" + UUID.randomUUID(),
                        null);
        var delivery =
                payment.thenComposeAsync(
                        result -> {
                            if (!result.isOk()) {
                                if (player.isOnline()) kit.send(player, Payments.failKey(result));
                                return CompletableFuture.<Void>completedFuture(null);
                            }
                            return DockDelivery.paid(kit.api(), player, id, stack);
                        },
                        kit.tasks().main());
        kit.api().players().holdSession(uuid, delivery);
        var _ =
                delivery.whenCompleteAsync(
                        (_, error) -> {
                            purchases.remove(uuid);
                            if (error != null)
                                kit.log().error("Dock purchase failed: {} {}", uuid, id, error);
                            if (!player.isOnline() || kit.api().players().frozen(uuid)) return;
                            resume.run();
                            if (error != null) {
                                kit.send(player, "world.pay.failed");
                                return;
                            }
                            if (!payment.join().isOk()) return;
                            kit.send(
                                    player,
                                    "world.decor.bought",
                                    Placeholder.unparsed("name", d.name()),
                                    Placeholder.unparsed("amount", String.valueOf(amount)),
                                    Placeholder.unparsed("price", String.valueOf(d.price())));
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
