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
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.PassDef;
import wiki.creeper.harbor.shop.data.ShopProfile;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pass.PassMath;
import wiki.creeper.harbor.shop.pass.PassMissions;
import wiki.creeper.harbor.shop.pass.PassMissions.Goal;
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
            case PREMIUM_PLUS -> 17;
        };
    }

    void open(Player player, int page) {
        open(player, page, "");
    }

    private void open(Player player, int page, String kind) {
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
        boolean rewards = kind.isEmpty();
        Component title =
                rewards
                        ? ui.msg()
                                .get(
                                        "shop.pass.voyage",
                                        number("level", level),
                                        number("page", shown + 1),
                                        number("pages", pages))
                        : ui.msg()
                                .get(
                                        "shop.pass.page_" + kind,
                                        number("level", level),
                                        number("exp", def.exp("quest_" + kind)));
        Menu menu = new Menu(title, 5);
        menu.onBack(() -> open(player, shown, kind));
        PassMissions progress = pass.missions().current(rt.api().time());
        tab(menu, player, def, shown, "daily", kind, 2, Material.CLOCK, progress);
        tab(menu, player, def, shown, "weekly", kind, 4, Material.COMPASS, progress);
        var chest =
                MenuIcons.of(
                        Material.CHEST,
                        ui.msg().get("shop.pass.rewards_tab"),
                        List.of(ui.msg().get("shop.pass.auto"), ui.msg().get("shop.pass.retro")));
        if (rewards) chest.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        menu.button(6, chest, e -> menu.afterClick(player, () -> open(player, focus)));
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
        info.add(ui.msg().get("shop.pass.automatic"));
        info.add(
                ui.msg()
                        .get(
                                "shop.pass.current_tier",
                                unparsed("track", ui.plain("shop.pass.track." + tier.key()))));
        menu.button(
                0,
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
                    8,
                    MenuSupport.icon(
                            "minecraft:nether_star",
                            null,
                            ui.msg().get("shop.pass.next_stop", number("level", target)),
                            preview),
                    e -> menu.afterClick(player, () -> open(player, focus)));
        }
        if (!rewards) {
            missions(menu, player, def, kind, progress, shown);
            menu.open(player);
            return;
        }
        menu.button(
                9,
                MenuIcons.of(
                        Material.SPYGLASS,
                        ui.msg().get("shop.pass.milestones"),
                        List.of(
                                ui.msg().get("shop.pass.legend_done"),
                                ui.msg().get("shop.pass.legend_next"),
                                ui.msg().get("shop.pass.legend_future"))),
                null);
        for (PassDef.Track track : PassDef.Track.values()) {
            if (track == PassDef.Track.PREMIUM_PLUS) continue;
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
            int col = 1 + i - start;
            boolean reached = milestone <= level;
            ItemStack marker =
                    named(
                            reached
                                    ? Material.LIME_STAINED_GLASS_PANE
                                    : i == next
                                            ? Material.YELLOW_STAINED_GLASS_PANE
                                            : Material.LIGHT_GRAY_STAINED_GLASS_PANE,
                            ui.msg()
                                    .get(
                                            reached
                                                    ? "shop.pass.earned"
                                                    : i == next
                                                            ? "shop.pass.next_stop"
                                                            : "shop.pass.ahead",
                                            number("level", milestone)));
            if (i == next) marker.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            if (milestone <= marker.getMaxStackSize()) marker.setAmount(milestone);
            menu.button(9 + col, marker, null);
            for (PassDef.Track track : PassDef.Track.values()) {
                if (track == PassDef.Track.PREMIUM_PLUS) continue;
                List<PassDef.Reward> gifts =
                        def.rewardsAt(milestone).stream().filter(r -> r.track() == track).toList();
                if (!gifts.isEmpty())
                    menu.button(trackSlot(track) + col, rewardIcon(gifts, pass, reached), null);
            }
        }
        // Keep Plus benefits separate from the regular milestone columns.
        var bonuses =
                def.rewards().stream()
                        .filter(r -> r.track() == PassDef.Track.PREMIUM_PLUS)
                        .toList();
        if (!bonuses.isEmpty()) {
            List<Component> details = new ArrayList<>();
            details.add(ui.msg().get("shop.pass.plus_note"));
            for (var bonus : bonuses)
                details.add(
                        ui.msg()
                                .get(
                                        "shop.pass.bonus",
                                        number("level", bonus.level()),
                                        unparsed("reward", rewardName(bonus))));
            menu.button(
                    trackSlot(PassDef.Track.PREMIUM_PLUS),
                    MenuIcons.of(
                            Material.DIAMOND,
                            ui.msg().get("shop.pass.track.premium_plus"),
                            details),
                    null);
            for (int i = 0; i < Math.min(2, bonuses.size()); i++) {
                var bonus = bonuses.get(i);
                menu.button(
                        26 + i * 9, rewardIcon(List.of(bonus), pass, bonus.level() <= level), null);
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
                    nav + 2,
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
                    nav + 6,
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

    private static List<Goal> goals(String kind) {
        return java.util.Arrays.stream(Goal.values())
                .filter(goal -> goal.weekly() == kind.equals("weekly"))
                .toList();
    }

    private Component goalName(Goal goal) {
        return ui.msg().get("shop.pass.goal_" + goal.key());
    }

    private Component status(Goal goal, PassMissions progress) {
        return ui.msg()
                .get(
                        goal.done(progress) ? "shop.pass.goal_done" : "shop.pass.goal_progress",
                        Placeholder.component("name", goalName(goal)),
                        number("count", goal.count(progress)),
                        number("target", goal.target()));
    }

    private void tab(
            Menu menu,
            Player player,
            PassDef def,
            int page,
            String kind,
            String selected,
            int slot,
            Material icon,
            PassMissions progress) {
        var goals = goals(kind);
        long done = goals.stream().filter(goal -> goal.done(progress)).count();
        List<Component> lore = new ArrayList<>();
        lore.add(ui.msg().get("shop.pass.task_value", number("exp", def.exp("quest_" + kind))));
        lore.add(ui.msg().get("shop.pass.reset_" + kind));
        lore.add(Component.empty());
        for (var goal : goals) lore.add(status(goal, progress));
        lore.add(Component.empty());
        lore.add(ui.msg().get("shop.pass.view_tasks"));
        var item =
                MenuIcons.of(
                        icon,
                        ui.msg()
                                .get(
                                        "shop.pass.tab_" + kind,
                                        number("done", done),
                                        number("total", goals.size())),
                        lore);
        if (kind.equals(selected))
            item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        menu.button(slot, item, e -> menu.afterClick(player, () -> open(player, page, kind)));
    }

    private void missions(
            Menu menu, Player player, PassDef def, String kind, PassMissions progress, int page) {
        var goals = goals(kind);
        long done = goals.stream().filter(goal -> goal.done(progress)).count();
        int exp = def.exp("quest_" + kind);
        menu.button(
                13,
                MenuIcons.of(
                        Material.MAP,
                        ui.msg()
                                .get(
                                        "shop.pass.summary",
                                        number("done", done),
                                        number("total", goals.size())),
                        List.of(
                                ui.msg()
                                        .get(
                                                "shop.pass.tally",
                                                number("earned", done * exp),
                                                number("max", (long) goals.size() * exp)),
                                ui.msg().get("shop.pass.reset_" + kind),
                                ui.msg().get("shop.pass.automatic"))),
                null);
        for (int i = 0; i < goals.size(); i++) {
            var goal = goals.get(i);
            int slot = 20 + 2 * i;
            boolean doneGoal = goal.done(progress);
            Material icon =
                    switch (goal) {
                        case FIRST -> Material.FISHING_ROD;
                        case HAUL -> Material.COD;
                        case FIND -> Material.TROPICAL_FISH;
                        case REGULAR -> Material.CLOCK;
                        case FLEET -> Material.BARREL;
                        case TROPHY -> Material.HEART_OF_THE_SEA;
                    };
            var meter = PassManager.bar(100 * goal.count(progress) / goal.target());
            List<Component> lore =
                    List.of(
                            ui.msg()
                                    .get(
                                            "shop.pass.objective_" + goal.key(),
                                            number("target", goal.target())),
                            Component.empty(),
                            ui.msg()
                                    .get(
                                            "shop.pass.meter",
                                            Placeholder.component("bar", meter),
                                            number("count", goal.count(progress)),
                                            number("target", goal.target())),
                            ui.msg()
                                    .get(
                                            doneGoal ? "shop.pass.paid" : "shop.pass.pending",
                                            number("exp", exp)));
            var item = MenuIcons.of(icon, goalName(goal), lore);
            if (doneGoal) item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            menu.button(slot, item, null);
            var state =
                    doneGoal
                            ? Material.LIME_STAINED_GLASS_PANE
                            : goal.count(progress) > 0
                                    ? Material.LIGHT_BLUE_STAINED_GLASS_PANE
                                    : Material.LIGHT_GRAY_STAINED_GLASS_PANE;
            menu.button(slot + 9, MenuIcons.of(state, status(goal, progress), lore), null);
        }
        menu.button(
                38,
                named(Material.ARROW, ui.msg().get("shop.pass.back_rewards")),
                e -> menu.afterClick(player, () -> open(player, page)));
        String other = kind.equals("daily") ? "weekly" : "daily";
        menu.button(
                42,
                named(Material.ARROW, ui.msg().get("shop.pass.go_" + other)),
                e -> menu.afterClick(player, () -> open(player, page, other)));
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
            return rt.cosmetic(cosmetic)
                    .map(CosmeticDef::name)
                    .orElseGet(() -> ContentNames.plain(cosmetic));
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
