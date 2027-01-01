package wiki.creeper.harbor.shop.ui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.cosmetic.WardrobePreview;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.PearlManager;

/**
 * Shared pieces of the shop screens: messages, the purchase confirmation Dialog, result reporting
 * and item icons. Main thread only.
 */
final class MenuSupport {

    private final ShopRuntime rt;

    MenuSupport(ShopRuntime rt) {
        this.rt = rt;
    }

    MessageService msg() {
        return rt.api().messages();
    }

    String plain(String key) {
        return PlainTextComponentSerializer.plainText().serialize(msg().get(key));
    }

    /**
     * Purchase confirmation Dialog: price, balance, spending order and the no-refund notice
     * (disclosures required by the e-commerce act; a legal review item).
     */
    void confirm(Player player, String name, long price, Runnable onYes) {
        confirm(player, name, price, msg().get("shop.confirm.no_refund"), onYes);
    }

    void confirmShop(Player player, String name, long price, boolean bundle, Runnable onYes) {
        var policy = rt.settings().returns();
        boolean offered = bundle ? policy.bundles() : policy.cosmetics();
        Component notice =
                offered
                        ? msg().get(
                                        "shop.returns.terms",
                                        Placeholder.unparsed(
                                                "count", Integer.toString(policy.days())))
                        : msg().get("shop.returns.final");
        confirm(
                player,
                name,
                price,
                notice,
                () -> {
                    if (!policy.equals(rt.settings().returns())) {
                        msg().send(player, "shop.returns.changed");
                        return;
                    }
                    onYes.run();
                });
    }

    static long shortfall(long balance, long price) {
        return price > balance ? price - balance : 0;
    }

    void readWallet(Player player, java.util.function.Consumer<ShopRepository.WalletView> render) {
        var id = player.getUniqueId();
        var current = rt.api().dialogs().reserve(player);
        var _ =
                rt.db(c -> ShopRepository.walletView(c, id))
                        .whenCompleteAsync(
                                (view, error) -> {
                                    if (!current.getAsBoolean()) return;
                                    if (error != null) {
                                        rt.log().warn("Could not load pearl wallet", error);
                                        msg().send(player, "shop.error.failed");
                                        return;
                                    }
                                    render.accept(view);
                                },
                                rt.tasks().main());
    }

    Component availability(ShopRepository.WalletView view) {
        return msg().get(
                        "shop.pearl.availability",
                        Placeholder.unparsed("available", Long.toString(view.available())),
                        Placeholder.unparsed("held", Long.toString(view.held())));
    }

    void confirm(Player player, String name, long price, Component notice, Runnable onYes) {
        readWallet(player, view -> showConfirm(player, name, price, notice, onYes, view));
    }

    private void showConfirm(
            Player player,
            String name,
            long price,
            Component notice,
            Runnable onYes,
            ShopRepository.WalletView view) {
        long missing = shortfall(view.available(), price);
        if (missing > 0) {
            rt.api()
                    .dialogs()
                    .notice(
                            player,
                            msg().get("shop.confirm.title"),
                            List.of(
                                    msg().get(
                                                    "shop.confirm.item",
                                                    Placeholder.unparsed("name", name),
                                                    Placeholder.unparsed(
                                                            "price", Long.toString(price))),
                                    availability(view),
                                    msg().get(
                                                    "shop.confirm.shortfall",
                                                    Placeholder.unparsed(
                                                            "pearls",
                                                            Long.toString(view.available())),
                                                    Placeholder.unparsed(
                                                            "price", Long.toString(price)),
                                                    Placeholder.unparsed(
                                                            "missing", Long.toString(missing)))));
            return;
        }
        rt.api()
                .dialogs()
                .confirm(
                        player,
                        msg().get("shop.confirm.title"),
                        List.of(
                                msg().get(
                                                "shop.confirm.item",
                                                Placeholder.unparsed("name", name),
                                                Placeholder.unparsed(
                                                        "price", String.valueOf(price))),
                                availability(view),
                                msg().get(
                                                "shop.confirm.balance",
                                                Placeholder.unparsed(
                                                        "pearls", String.valueOf(view.available())),
                                                Placeholder.unparsed(
                                                        "after",
                                                        String.valueOf(view.available() - price))),
                                msg().get("shop.confirm.order"),
                                notice),
                        msg().get("shop.confirm.yes"),
                        msg().get("shop.confirm.no"),
                        yes -> {
                            if (yes) {
                                onYes.run();
                            }
                        });
    }

    void report(Player player, CompletableFuture<Optional<String>> result) {
        var _ =
                result.thenAccept(
                        error -> {
                            if (error.isPresent()) {
                                msg().send(player, error.get());
                            } else {
                                msg().send(player, "shop.bought");
                                player.closeInventory();
                            }
                        });
    }

    static Optional<String> errorKey(Result<?, PearlManager.Failure> result) {
        return switch (result) {
            case Result.Ok<?, PearlManager.Failure> ok -> Optional.empty();
            case Result.Err<?, PearlManager.Failure>(PearlManager.Failure f) ->
                    Optional.of(f.messageKey());
        };
    }

    void equipHint(CosmeticDef def, List<Component> hints) {
        hints.add(
                msg().get(
                                "tooltip.quick_use.wardrobe",
                                Placeholder.unparsed(
                                        "group", plain("shop.category." + def.category().key()))));
        String action =
                def.id().path().equals("cosmetic/pass_s1_float_bubble")
                        ? "bubble"
                        : def.category() == CosmeticDef.Category.EMOTE ? "emote" : "equip";
        hints.add(
                msg().get("tooltip.quick_use." + action, Placeholder.unparsed("name", def.name())));
    }

    ItemStack cosmeticIcon(
            CosmeticDef def,
            @Nullable Component line1,
            @Nullable Component line2,
            @Nullable Component line3) {
        List<Component> info = lines(List.of(), line1, line2);
        if (line3 != null) {
            info.add(line3);
        }
        List<Component> hints = new ArrayList<>();
        addPreviewHint(hints, def);
        return cosmeticIcon(def, info, hints);
    }

    /**
     * Cosmetic icon with its lore in two blocks: the type, the description and {@code info}, then
     * an empty line and the click {@code hints} (left out when there are none).
     */
    ItemStack cosmeticIcon(CosmeticDef def, List<Component> info, List<Component> hints) {
        TagResolver name = Placeholder.unparsed("name", def.name());
        Component title = msg().get("item.name." + def.grade().key(), name);
        List<Component> lore = new ArrayList<>();
        Component category = msg().get("shop.category." + def.category().key());
        lore.add(
                category.append(Component.text(" · "))
                        .append(msg().get("collection.grade." + def.grade().key())));
        lore.addAll(lines(def.lore(), null, null));
        lore.addAll(info);
        if (!hints.isEmpty()) {
            lore.add(Component.empty());
            lore.addAll(hints);
        }
        return icon(
                def.model() != null ? "minecraft:paper" : productIcon(def),
                def.emote() != null ? "harbor:emote/" + def.emote() : def.model(),
                title,
                lore);
    }

    /** Adds the "right click: try it on the mannequin" hint when the cosmetic can be previewed. */
    void addPreviewHint(List<Component> hints, CosmeticDef def) {
        if (WardrobePreview.previewable(def)) {
            hints.add(msg().get("shop.menu.preview_hint"));
        }
    }

    /** Icon standing for a whole cosmetic type (wardrobe hub, proposed). */
    ItemStack categoryIcon(CosmeticDef.Category category, Component name, List<Component> lore) {
        return icon(
                switch (category) {
                    case PET -> "minecraft:pufferfish";
                    case OUTFIT -> "minecraft:golden_chestplate";
                    case AQUARIUM_THEME -> "minecraft:tropical_fish";
                    case NAME_COLOR -> "minecraft:feather";
                    default -> defaultIcon(category);
                },
                category == CosmeticDef.Category.TITLE_FRAME ? "harbor:ui/wardrobe_laurel" : null,
                name,
                lore);
    }

    private static String productIcon(CosmeticDef def) {
        return switch (def.id().path()) {
            case "cosmetic/cast_lotus", "cosmetic/catch_fx_sakura" -> "minecraft:pink_dye";
            case "cosmetic/cast_rune" -> "minecraft:ender_eye";
            case "cosmetic/cast_neon", "cosmetic/card_rainbow" -> "minecraft:glow_ink_sac";
            case "cosmetic/catch_fx_aurora" -> "minecraft:prismarine_crystals";
            case "cosmetic/catch_fx_starfall", "cosmetic/cast_star" -> "minecraft:nether_star";
            case "cosmetic/catch_fx_galaxy" -> "minecraft:amethyst_shard";
            case "cosmetic/catch_fx_heart", "cosmetic/cast_heart" -> "minecraft:heart_of_the_sea";
            case "cosmetic/catch_fx_flame", "cosmetic/float_flame", "cosmetic/card_fire" ->
                    "minecraft:fire_charge";
            case "cosmetic/catch_fx_thunder" -> "minecraft:lightning_rod";
            case "cosmetic/card_gold" -> "minecraft:gold_ingot";
            case "cosmetic/card_ice", "cosmetic/cast_frost" -> "minecraft:snowball";
            case "cosmetic/card_galaxy" -> "minecraft:echo_shard";
            case "cosmetic/card_neon" -> "minecraft:glowstone_dust";
            case "cosmetic/pet_seagull" -> "minecraft:feather";
            case "cosmetic/name_aqua" -> "minecraft:cyan_dye";
            case "cosmetic/chat_anchor" -> "minecraft:name_tag";
            case "cosmetic/aquarium_coral_theme" -> "minecraft:tropical_fish_bucket";
            default -> defaultIcon(def.category());
        };
    }

    private static String defaultIcon(CosmeticDef.Category category) {
        return switch (category) {
            case ROD_SKIN -> "minecraft:fishing_rod";
            case LINE_FX -> "minecraft:string";
            case CATCH_FX -> "minecraft:firework_rocket";
            case CARD_FX -> "minecraft:map";
            case BOAT_SKIN -> "minecraft:oak_boat";
            case PET -> "minecraft:egg";
            case TITLE_FRAME, NAME_COLOR -> "minecraft:name_tag";
            case CHAT_ICON -> "minecraft:paper";
            case EMOTE -> "minecraft:armor_stand";
            case OUTFIT -> "minecraft:leather_chestplate";
            case AQUARIUM_THEME -> "minecraft:glass";
            case HOUSING_DECO -> "minecraft:flower_pot";
            case HAT -> "minecraft:leather_helmet";
            case BACKPACK -> "minecraft:bundle";
            case BALLOON -> "minecraft:lead";
            case HANDHELD -> "minecraft:lantern";
        };
    }

    List<Component> lines(List<String> lore, @Nullable Component a, @Nullable Component b) {
        List<Component> list = new ArrayList<>();
        for (String l : lore) {
            list.add(MiniMessage.miniMessage().deserialize("<gray>" + l));
        }
        if (a != null) {
            list.add(a);
        }
        if (b != null) {
            list.add(b);
        }
        return list;
    }

    static ItemStack icon(
            String base, @Nullable String model, Component name, List<Component> lore) {
        Material material =
                Optional.ofNullable(Material.matchMaterial(base)).orElse(Material.PAPER);
        ItemStack stack = ItemStack.of(material);
        ItemModels.apply(stack, model);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(lore.stream().map(MenuSupport::noItalic).toList()));
        return stack;
    }

    static ItemStack named(Material material, Component name) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        return stack;
    }

    static Component noItalic(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
