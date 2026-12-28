package wiki.creeper.harbor.collection.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.content.CollectionRules;
import wiki.creeper.harbor.collection.content.CollectionTitles;
import wiki.creeper.harbor.collection.content.StatBonus;
import wiki.creeper.harbor.collection.view.CollectionView;
import wiki.creeper.harbor.collection.view.MilestoneTrack;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;

/**
 * Collection reward track (proposed, /도감 → star). Three tracks, each a row that starts with its
 * heading in the first column: row 1 cumulative collection titles (total_milestones), row 2 season
 * collection buffs (season_buffs), row 3 region completion (season collection, title + water
 * scales). Slots past the end of a track stay empty. The banded bottom row holds only the back
 * button. Received stages glint. Granting is still automatic; this screen only displays.
 */
final class MilestoneMenu {

    private final HarborApi api;
    private final CollectionManager collection;

    MilestoneMenu(HarborApi api, CollectionManager collection) {
        this.api = api;
        this.collection = collection;
    }

    private MessageService msg() {
        return api.messages();
    }

    void open(Player viewer, UUID owner, Runnable back) {
        CollectionRules rules = collection.rules();
        double total = collection.percent(owner, CollectionScope.TOTAL, null);
        double season = collection.percent(owner, CollectionScope.SEASON, null);
        List<MilestoneTrack.Step> steps = MilestoneTrack.steps(rules, total, season);
        int width = MenuItems.barWidth(api);
        Menu menu = new Menu(msg().get("collection.track.title"), 4);
        menu.band(3);
        // Row 1: cumulative titles
        menu.button(
                0,
                MenuItems.icon(
                        Material.BOOK,
                        msg().get(
                                        "collection.track.total",
                                        Placeholder.unparsed("percent", CollectionMenu.pct(total))),
                        List.of(
                                MenuItems.bar(
                                        api, CollectionView.filled(total / 100, width), width),
                                next(steps, MilestoneTrack.Kind.TOTAL_TITLE)),
                        false),
                null);
        // Row 2: season buffs
        menu.button(
                9,
                MenuItems.icon(
                        Material.CLOCK,
                        msg().get(
                                        "collection.track.season",
                                        Placeholder.unparsed(
                                                "percent", CollectionMenu.pct(season))),
                        List.of(
                                MenuItems.bar(
                                        api, CollectionView.filled(season / 100, width), width),
                                next(steps, MilestoneTrack.Kind.SEASON_BUFF)),
                        false),
                null);
        int totalSlot = 1;
        int seasonSlot = 10;
        for (MilestoneTrack.Step step : steps) {
            if (step.kind() == MilestoneTrack.Kind.TOTAL_TITLE && totalSlot < 9) {
                menu.selected(totalSlot, step.reached());
                menu.button(totalSlot++, titleStep(owner, step), null);
            } else if (step.kind() == MilestoneTrack.Kind.SEASON_BUFF && seasonSlot < 18) {
                menu.selected(seasonSlot, step.reached());
                menu.button(seasonSlot++, buffStep(step), null);
            }
        }
        // Row 3: region completion
        menu.button(
                18,
                MenuItems.icon(
                        Material.FILLED_MAP,
                        msg().get("collection.track.regions"),
                        List.of(
                                msg().get(
                                                "collection.track.regions_reward",
                                                Placeholder.unparsed(
                                                        "mulbineul",
                                                        String.valueOf(
                                                                rules.regionCompleteMulbineul())))),
                        false),
                null);
        List<RegionDef> regions =
                new ArrayList<>(api.content().snapshot().all(RegionDef.TYPE).values());
        regions.sort(
                Comparator.comparingInt((RegionDef r) -> r.unlock().level())
                        .thenComparing(r -> r.id().id().toString()));
        int slot = 19;
        for (RegionDef region : regions) {
            if (slot >= 27) {
                break;
            }
            double p = collection.percent(owner, CollectionScope.SEASON, region.id());
            boolean done = p >= 100;
            String title = CollectionTitles.regionTitle(rules.regionTitlePrefix(), region.id());
            menu.selected(slot, done);
            menu.button(
                    slot++,
                    MenuItems.icon(
                            done ? Material.LIME_DYE : Material.GRAY_DYE,
                            msg().get(
                                            done
                                                    ? "collection.track.region_done"
                                                    : "collection.track.region",
                                            Placeholder.unparsed("name", region.name()),
                                            Placeholder.unparsed("percent", CollectionMenu.pct(p))),
                            List.of(
                                    MenuItems.bar(
                                            api, CollectionView.filled(p / 100, width), width),
                                    msg().get(
                                                    "collection.track.title_line",
                                                    Placeholder.component(
                                                            "title",
                                                            collection
                                                                    .seasonLink()
                                                                    .titleName(title)))),
                            done),
                    null);
        }
        menu.button(
                27,
                MenuItems.icon(Material.ARROW, msg().get("collection.menu.back")),
                e -> back.run());
        menu.open(viewer);
    }

    private Component next(List<MilestoneTrack.Step> steps, MilestoneTrack.Kind kind) {
        var next = MilestoneTrack.next(steps, kind);
        return next.isPresent()
                ? msg().get(
                                "collection.track.next",
                                Placeholder.unparsed("percent", String.valueOf(next.getAsInt())))
                : msg().get("collection.track.all_done");
    }

    private org.bukkit.inventory.ItemStack titleStep(UUID owner, MilestoneTrack.Step step) {
        List<Component> lore = new ArrayList<>();
        if (!step.title().isEmpty()) {
            lore.add(
                    msg().get(
                                    "collection.track.title_line",
                                    Placeholder.component(
                                            "title",
                                            collection.seasonLink().titleName(step.title()))));
        }
        if (!step.title().isEmpty() && collection.seasonLink().owns(owner, step.title())) {
            lore.add(msg().get("collection.track.owned"));
        }
        lore.add(msg().get("collection.track.cosmetic_hint"));
        lore.add(Component.empty());
        lore.add(
                msg().get(step.reached() ? "collection.track.reached" : "collection.track.locked"));
        return MenuItems.icon(
                step.reached() ? Material.NAME_TAG : Material.PAPER,
                msg().get(
                                "collection.track.step",
                                Placeholder.unparsed("percent", String.valueOf(step.percent()))),
                lore,
                step.reached());
    }

    private org.bukkit.inventory.ItemStack buffStep(MilestoneTrack.Step step) {
        List<Component> lore = new ArrayList<>();
        for (StatBonus bonus : step.modifiers()) {
            lore.add(stat(bonus));
        }
        if (!lore.isEmpty()) {
            lore.add(Component.empty());
        }
        lore.add(msg().get(step.reached() ? "collection.track.active" : "collection.track.locked"));
        return MenuItems.icon(
                step.reached() ? Material.GLOWSTONE_DUST : Material.GUNPOWDER,
                msg().get(
                                "collection.track.step",
                                Placeholder.unparsed("percent", String.valueOf(step.percent()))),
                lore,
                step.reached());
    }

    /**
     * Stat name is collection.stat.<key> (a generic bonus if missing); ratio values are shown as %.
     */
    Component stat(StatBonus bonus) {
        String key = bonus.stat().key();
        Component name =
                msg().has("collection.stat." + key)
                        ? msg().get("collection.stat." + key)
                        : msg().get("display_fallback.stat");
        double v = bonus.value();
        String value =
                Math.abs(v) < 1
                        ? String.format(Locale.ROOT, "%+.0f%%", v * 100)
                        : String.format(Locale.ROOT, "%+.1f", v);
        return msg().get(
                        "collection.track.buff_line",
                        Placeholder.component("stat", name),
                        Placeholder.unparsed("value", value));
    }
}
