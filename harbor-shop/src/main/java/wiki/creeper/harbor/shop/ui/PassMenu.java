package wiki.creeper.harbor.shop.ui;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;
import static wiki.creeper.harbor.shop.ui.MenuSupport.named;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.PassDef;
import wiki.creeper.harbor.shop.data.ShopProfile;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pass.PassMath;
import wiki.creeper.harbor.shop.util.UuidV7;

/** A column for each reward milestone, with one row per track. */
final class PassMenu {
    private static final int PER_PAGE = 6;

    private final ShopRuntime rt;
    private final PassManager passes;
    private final MenuSupport ui;

    PassMenu(ShopRuntime rt, PassManager passes, MenuSupport ui) {
        this.rt = rt;
        this.passes = passes;
        this.ui = ui;
    }

    private static int trackSlot(PassDef.Track track) {
        return switch (track) {
            case FREE -> 18;
            case PREMIUM -> 27;
            case PREMIUM_PLUS -> 36;
        };
    }

    void open(Player player, int page) {
        Optional<PassDef> found = rt.currentPass();
        if (found.isEmpty()) {
            ui.msg().send(player, "shop.pass.none");
            return;
        }
        PassDef def = found.get();
        UUID uuid = player.getUniqueId();
        ShopProfile.Pass pass = rt.profile(uuid).pass();
        int level = PassMath.level(def, pass.exp(), pass.bought());
        List<Integer> levels =
                def.rewards().stream().map(PassDef.Reward::level).distinct().sorted().toList();
        int pages = Math.max(1, (levels.size() + PER_PAGE - 1) / PER_PAGE);
        int next = 0;
        while (next < levels.size() && levels.get(next) <= level) next++;
        int focus = Math.min(next / PER_PAGE, pages - 1);
        int shown = page < 0 ? focus : Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        ui.msg()
                                .get(
                                        "shop.pass.voyage",
                                        unparsed("name", def.name()),
                                        number("page", shown + 1),
                                        number("pages", pages)),
                        6);
        menu.onBack(() -> open(player, shown));
        menu.button(
                1,
                MenuSupport.icon(
                        "minecraft:spyglass",
                        null,
                        ui.msg().get("shop.pass.guide"),
                        List.of(
                                ui.msg()
                                        .get(
                                                "shop.pass.fishing_xp",
                                                number("min", def.exp("catch.common")),
                                                number("max", def.exp("catch.mythic"))),
                                ui.msg()
                                        .get(
                                                "shop.pass.quest_xp",
                                                number("daily", def.exp("quest_daily")),
                                                number("weekly", def.exp("quest_weekly"))),
                                ui.msg()
                                        .get(
                                                "shop.pass.world_xp",
                                                number("chart", def.exp("chart_percent")),
                                                number("boss", def.exp("boss_clear"))),
                                Component.empty(),
                                ui.msg().get("shop.pass.auto"))),
                null);
        List<Component> info = new ArrayList<>();
        passes.hudLine(uuid).ifPresent(info::add);
        if (level < def.levels())
            info.add(
                    ui.msg()
                            .get(
                                    "shop.pass.progress",
                                    number(
                                            "exp",
                                            PassMath.progress(def, pass.exp(), pass.bought())),
                                    number("need", def.expPerLevel())));
        PassDef.Track tier =
                switch (pass.premium()) {
                    case PassMath.PREMIUM_PLUS -> PassDef.Track.PREMIUM_PLUS;
                    case PassMath.PREMIUM -> PassDef.Track.PREMIUM;
                    default -> PassDef.Track.FREE;
                };
        info.add(
                ui.msg()
                        .get(
                                "shop.pass.current_tier",
                                unparsed("track", ui.plain("shop.pass.track." + tier.key()))));
        menu.button(
                4,
                MenuSupport.icon(
                        "minecraft:writable_book",
                        null,
                        ui.msg()
                                .get(
                                        "shop.pass.route",
                                        number("level", level),
                                        number("max", def.levels())),
                        info),
                null);
        if (next < levels.size()) {
            int target = levels.get(next);
            List<Component> preview =
                    def.rewardsAt(target).stream()
                            .map(
                                    r ->
                                            ui.msg()
                                                    .get(
                                                            "shop.pass.reward_line",
                                                            unparsed(
                                                                    "track",
                                                                    ui.plain(
                                                                            "shop.pass.track."
                                                                                    + r.track()
                                                                                            .key())),
                                                            unparsed("reward", rewardName(r)),
                                                            unparsed("state", "")))
                            .toList();
            menu.button(
                    7,
                    MenuSupport.icon(
                            "minecraft:compass",
                            null,
                            ui.msg().get("shop.pass.next_stop", number("level", target)),
                            preview),
                    e -> menu.afterClick(player, () -> open(player, focus)));
        }
        for (PassDef.Track track : PassDef.Track.values()) {
            String icon =
                    switch (track) {
                        case FREE -> "minecraft:nautilus_shell";
                        case PREMIUM -> "minecraft:gold_ingot";
                        case PREMIUM_PLUS -> "minecraft:diamond";
                    };
            menu.button(
                    trackSlot(track),
                    MenuSupport.icon(
                            icon,
                            null,
                            ui.msg().get("shop.pass.track." + track.key()),
                            List.of(
                                    ui.msg()
                                            .get(
                                                    track.openAt(pass.premium())
                                                            ? "shop.pass.auto"
                                                            : "shop.pass.retro"))),
                    null);
        }
        int start = shown * PER_PAGE;
        for (int i = start; i < Math.min(start + PER_PAGE, levels.size()); i++) {
            int milestone = levels.get(i);
            int col = 2 + i - start;
            boolean reached = milestone <= level;
            ItemStack marker =
                    named(
                            reached
                                    ? Material.CYAN_STAINED_GLASS_PANE
                                    : i == next
                                            ? Material.GOLD_BLOCK
                                            : Material.BLUE_STAINED_GLASS_PANE,
                            ui.msg()
                                    .get(
                                            reached
                                                    ? "shop.pass.earned"
                                                    : i == next
                                                            ? "shop.pass.next_stop"
                                                            : "shop.pass.ahead",
                                            number("level", milestone)));
            if (milestone <= marker.getMaxStackSize()) marker.setAmount(milestone);
            menu.button(9 + col, marker, null);
            for (PassDef.Track track : PassDef.Track.values()) {
                List<PassDef.Reward> rewards =
                        def.rewardsAt(milestone).stream().filter(r -> r.track() == track).toList();
                if (!rewards.isEmpty())
                    menu.button(trackSlot(track) + col, rewardIcon(rewards, pass, reached), null);
            }
        }
        int nav = menu.size() - 9;
        if (shown > 0)
            menu.button(
                    nav,
                    named(Material.ARROW, ui.msg().get("shop.menu.previous")),
                    e -> menu.afterClick(player, () -> open(player, shown - 1)));
        if (shown < pages - 1)
            menu.button(
                    nav + 8,
                    named(Material.ARROW, ui.msg().get("shop.menu.next")),
                    e -> menu.afterClick(player, () -> open(player, shown + 1)));
        if (pass.premium() < PassMath.PREMIUM) {
            UUID order = UuidV7.next();
            long price = def.prices().premium();
            menu.button(
                    nav + 3,
                    buyIcon(
                            "minecraft:gold_ingot",
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_premium",
                                            Placeholder.unparsed("price", String.valueOf(price))),
                            price,
                            null),
                    e ->
                            ui.confirm(
                                    player,
                                    ui.plain("shop.pass.premium"),
                                    price,
                                    () ->
                                            ui.report(
                                                    player,
                                                    passes.buyPremium(
                                                            player, PassMath.PREMIUM, order))));
        }
        if (pass.premium() < PassMath.PREMIUM_PLUS) {
            UUID order = UuidV7.next();
            long price = PassMath.premiumPrice(def, pass.premium(), PassMath.PREMIUM_PLUS);
            String levelsUp = String.valueOf(def.premiumPlusLevels());
            menu.button(
                    nav + 4,
                    buyIcon(
                            "minecraft:diamond",
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_premium_plus",
                                            Placeholder.unparsed("price", String.valueOf(price)),
                                            Placeholder.unparsed("levels", levelsUp)),
                            price,
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_premium_plus_note",
                                            Placeholder.unparsed("levels", levelsUp))),
                    e ->
                            ui.confirm(
                                    player,
                                    ui.plain("shop.pass.premium_plus"),
                                    price,
                                    () ->
                                            ui.report(
                                                    player,
                                                    passes.buyPremium(
                                                            player,
                                                            PassMath.PREMIUM_PLUS,
                                                            order))));
        }
        if (level < def.levels()) {
            UUID order = UuidV7.next();
            long price = def.prices().level();
            menu.button(
                    nav + 5,
                    buyIcon(
                            "minecraft:emerald",
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_level",
                                            Placeholder.unparsed("price", String.valueOf(price))),
                            price,
                            ui.msg().get("shop.pass.buy_level_note")),
                    e ->
                            ui.confirm(
                                    player,
                                    ui.plain("shop.pass.level"),
                                    price,
                                    () -> ui.report(player, passes.buyLevels(player, 1, order))));
        }
        menu.open(player);
    }

    /** A purchase button: the price and an optional note, an empty line, the click hint. */
    private ItemStack buyIcon(
            String material, Component name, long price, @Nullable Component note) {
        List<Component> lore = new ArrayList<>();
        lore.add(
                ui.msg()
                        .get(
                                "shop.menu.price",
                                Placeholder.unparsed("price", String.valueOf(price))));
        if (note != null) {
            lore.add(note);
        }
        lore.add(Component.empty());
        lore.add(ui.msg().get("shop.menu.buy_hint"));
        return MenuSupport.icon(material, null, name, lore);
    }

    private static net.kyori.adventure.text.minimessage.tag.resolver.TagResolver number(
            String key, long value) {
        return unparsed(key, String.valueOf(value));
    }

    private String rewardName(PassDef.Reward r) {
        HarborId cosmetic = r.cosmetic();
        String title = r.title();
        if (cosmetic != null)
            return rt.cosmetic(cosmetic).map(CosmeticDef::name).orElse(cosmetic.path());
        if (title != null)
            return PlainTextComponentSerializer.plainText()
                    .serialize(SeasonServices.titles().display(TitleId.of(title)));
        return ui.plain("shop.pass.pearls") + " " + r.pearls();
    }

    private ItemStack rewardIcon(
            List<PassDef.Reward> rewards, ShopProfile.Pass pass, boolean reached) {
        PassDef.Reward first = rewards.getFirst();
        List<Component> lore = new ArrayList<>();
        lore.add(
                ui.msg()
                        .get(
                                "shop.pass.track_level",
                                unparsed(
                                        "track",
                                        ui.plain("shop.pass.track." + first.track().key())),
                                number("level", first.level())));
        for (PassDef.Reward r : rewards) {
            if (!r.equals(first))
                lore.add(ui.msg().get("shop.pass.extra", unparsed("reward", rewardName(r))));
            String state =
                    pass.claimed().contains(PassMath.claimKey(r))
                            ? "delivered"
                            : !r.track().openAt(pass.premium())
                                    ? "upgrade"
                                    : reached ? "processing" : "locked";
            lore.add(ui.msg().get("shop.pass." + state));
        }
        HarborId cosmetic = first.cosmetic();
        Optional<CosmeticDef> skin = cosmetic == null ? Optional.empty() : rt.cosmetic(cosmetic);
        ItemStack item;
        if (skin.isPresent()) {
            item = ui.cosmeticIcon(skin.get(), lore, List.of());
        } else if (first.pearls() > 0) {
            item =
                    MenuSupport.icon(
                            "minecraft:ender_pearl",
                            null,
                            ui.msg().get("shop.pass.pearl_item", number("amount", first.pearls())),
                            lore);
        } else {
            item =
                    MenuSupport.icon(
                            "minecraft:name_tag", null, Component.text(rewardName(first)), lore);
        }
        if (rewards.stream().allMatch(r -> pass.claimed().contains(PassMath.claimKey(r))))
            item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        return item;
    }
}
