package wiki.creeper.harbor.collection.display;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.collection.api.AquariumThemeUse;
import wiki.creeper.harbor.collection.api.DisplaySlot;
import wiki.creeper.harbor.collection.content.DisplayCaseRules;
import wiki.creeper.harbor.collection.data.DisplayRepository;
import wiki.creeper.harbor.collection.display.DisplayCaseManager.PlotView;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.world.api.HousingService;
import wiki.creeper.harbor.world.api.PlotDisplays;
import wiki.creeper.harbor.world.api.PlotPermission;

/**
 * Revalidate delayed edits against the current owner, permission and tank, including replacements.
 */
final class DisplayCaseEdits {
    private final DisplayCaseManager manager;
    private final HarborApi api;
    private final HousingService housing;
    private final Tasks tasks;
    private final Logger log;
    private final ShopThemes themes;
    private final Map<Long, PlotView> plots;
    private final PlotOperations operations;

    DisplayCaseEdits(
            DisplayCaseManager manager,
            HarborApi api,
            HousingService housing,
            Tasks tasks,
            Logger log,
            ShopThemes themes,
            Map<Long, PlotView> plots,
            PlotOperations operations) {
        this.manager = manager;
        this.api = api;
        this.housing = housing;
        this.tasks = tasks;
        this.log = log;
        this.themes = themes;
        this.plots = plots;
        this.operations = operations;
    }

    private record Target(PlotView view, UUID owner, long plot, int slot, long revision) {}

    private boolean current(Target target) {
        return plots.get(target.plot()) == target.view()
                && target.owner().equals(target.view().plot.owner())
                && target.revision() == target.view().revision(target.slot());
    }

    boolean canEdit(Player editor, PlotView view, int slot) {
        return permitted(
                editor,
                new Target(view, view.plot.owner(), view.plot.plotId(), slot, view.revision(slot)));
    }

    private boolean permitted(Player editor, Target target) {
        if (!current(target)
                || !editor.isOnline()
                || editor.isDead()
                || api.players().frozen(editor.getUniqueId())) return false;
        var anchor =
                housing.displayAnchors(target.plot()).stream()
                        .filter(a -> a.slot() == target.slot())
                        .findFirst()
                        .orElse(null);
        if (anchor == null) return false;
        var world = Bukkit.getWorld(anchor.world());
        if (world == null) return false;
        var plot =
                housing.plotAt(new Location(world, anchor.x(), anchor.y(), anchor.z()))
                        .orElse(null);
        return plot != null
                && plot.plotId() == target.plot()
                && plot.owner().equals(target.owner())
                && housing.can(editor, plot, PlotPermission.EDIT_DISPLAY);
    }

    private CompletableFuture<Boolean> reject(Player editor, String key) {
        if (editor.isOnline()) api.messages().send(editor, key);
        return CompletableFuture.completedFuture(false);
    }

    private CompletableFuture<Boolean> submit(
            Player editor, long plot, int slot, Function<Target, CompletableFuture<Boolean>> work) {
        PlotView view = plots.get(plot);
        if (view == null) return reject(editor, "collection.display.no_permission");
        Target target = new Target(view, view.plot.owner(), plot, slot, view.revision(slot));
        return operations
                .submit(
                        plot,
                        () -> {
                            if (!current(target))
                                return reject(editor, "collection.display.changed_tank");
                            if (!permitted(editor, target))
                                return reject(editor, "collection.display.no_permission");
                            if (!DisplayCaseRules.slotOpen(slot, view.slotCount)) {
                                api.messages()
                                        .send(
                                                editor,
                                                "collection.display.slot_locked",
                                                Placeholder.unparsed(
                                                        "count", String.valueOf(view.slotCount)));
                                return CompletableFuture.completedFuture(false);
                            }
                            return work.apply(target);
                        })
                .exceptionallyAsync(
                        error -> {
                            log.warn("개인 어항 저장 실패: 플롯 {} 칸 {}", plot, slot, error);
                            if (editor.isOnline())
                                api.messages().send(editor, "collection.display.save_failed");
                            return false;
                        },
                        tasks.main());
    }

    CompletableFuture<Boolean> set(Player editor, long plot, int slot, FishId fish) {
        return submit(
                editor,
                plot,
                slot,
                target ->
                        manager.ownerCollection(target.owner())
                                .thenCompose(
                                        collection -> {
                                            if (!permitted(editor, target)
                                                    || !DisplayCaseRules.slotOpen(
                                                            slot, target.view().slotCount))
                                                return reject(
                                                        editor, "collection.display.no_permission");
                                            var entry = collection.get(fish);
                                            if (entry == null
                                                    || api.content()
                                                            .snapshot()
                                                            .get(FishDef.TYPE, fish.id())
                                                            .filter(
                                                                    f ->
                                                                            !f.releaseOnly()
                                                                                    && f.season()
                                                                                            <= api.infra()
                                                                                                    .season()
                                                                                                    .value())
                                                            .isEmpty())
                                                return reject(
                                                        editor,
                                                        "collection.display.not_registered");
                                            DisplaySlot old = target.view().rows.get(slot);
                                            DisplaySlot row =
                                                    new DisplaySlot(
                                                            slot,
                                                            fish,
                                                            entry.maxSize(),
                                                            entry.bestQuality(),
                                                            entry.firstCaught(),
                                                            old == null ? null : old.theme());
                                            return api.database()
                                                    .asyncVoid(
                                                            c -> {
                                                                PlotDisplays.requireSlot(
                                                                        c,
                                                                        plot,
                                                                        target.owner(),
                                                                        slot);
                                                                DisplayRepository.upsert(
                                                                        c,
                                                                        plot,
                                                                        target.owner(),
                                                                        row);
                                                            })
                                                    .thenApplyAsync(
                                                            ignored ->
                                                                    update(
                                                                            editor,
                                                                            target,
                                                                            row,
                                                                            "collection.display.set"),
                                                            tasks.main());
                                        }));
    }

    CompletableFuture<Boolean> setTheme(
            Player editor, long plot, int slot, @Nullable HarborId theme) {
        return submit(
                editor,
                plot,
                slot,
                target -> {
                    PlotView view = target.view();
                    DisplaySlot row = view.rows.get(slot);
                    if (row == null) return reject(editor, "collection.display.empty");
                    if (theme != null) {
                        if (manager.rules().theme(theme).isEmpty()
                                || !themes.owns(target.owner(), theme))
                            return reject(editor, "collection.display.theme_not_owned");
                        long others =
                                view.rows.values().stream()
                                        .filter(r -> r.slot() != slot && r.theme() != null)
                                        .count();
                        if (others >= view.themeSlots) {
                            api.messages()
                                    .send(
                                            editor,
                                            "collection.display.theme_full",
                                            Placeholder.unparsed(
                                                    "slots", String.valueOf(view.themeSlots)));
                            return CompletableFuture.completedFuture(false);
                        }
                    }
                    var use = Bukkit.getServicesManager().load(AquariumThemeUse.class);
                    return api.database()
                            .async(
                                    c -> {
                                        PlotDisplays.requireSlot(c, plot, target.owner(), slot);
                                        boolean saved =
                                                DisplayRepository.setTheme(c, plot, slot, theme);
                                        if (saved
                                                && theme != null
                                                && use != null
                                                && !use.activate(c, target.owner(), theme)) {
                                            throw new java.sql.SQLException(
                                                    "Theme ownership changed during selection");
                                        }
                                        return saved;
                                    })
                            .thenApplyAsync(
                                    ok -> {
                                        if (!ok) {
                                            if (editor.isOnline())
                                                api.messages()
                                                        .send(
                                                                editor,
                                                                "collection.display.save_failed");
                                            return false;
                                        }
                                        return update(
                                                editor,
                                                target,
                                                DisplayCaseManager.withTheme(row, theme),
                                                "collection.display.theme_set");
                                    },
                                    tasks.main());
                });
    }

    private boolean update(
            Player editor, Target target, @Nullable DisplaySlot row, String message) {
        if (!current(target)) return false;
        var view = target.view();
        view.replace(target.slot(), row);
        manager.render(view);
        if (editor.isOnline()) api.messages().send(editor, message);
        return true;
    }

    CompletableFuture<Boolean> clear(@Nullable Player editor, long plot, int slot) {
        if (editor != null)
            return submit(
                    editor,
                    plot,
                    slot,
                    target -> {
                        if (!target.view().rows.containsKey(slot))
                            return reject(editor, "collection.display.empty");
                        return api.database()
                                .async(
                                        c -> {
                                            PlotDisplays.requireSlot(c, plot, target.owner(), slot);
                                            return DisplayRepository.delete(c, plot, slot);
                                        })
                                .thenApplyAsync(
                                        ok ->
                                                update(
                                                                editor,
                                                                target,
                                                                null,
                                                                ok
                                                                        ? "collection.display.cleared"
                                                                        : "collection.display.empty")
                                                        && ok,
                                        tasks.main());
                    });
        // A removed anchor needs cleanup even when the plot is already unloaded.
        return operations
                .submit(
                        plot,
                        () ->
                                api.database()
                                        .async(c -> DisplayRepository.delete(c, plot, slot))
                                        .thenApplyAsync(
                                                ok -> {
                                                    PlotView now = plots.get(plot);
                                                    if (now != null && now.rows.containsKey(slot)) {
                                                        now.replace(slot, null);
                                                        manager.render(now);
                                                    }
                                                    return ok;
                                                },
                                                tasks.main()))
                .whenComplete(
                        (ok, error) -> {
                            if (error != null)
                                log.error("개인 어항 정리 실패: 플롯 {} 칸 {}", plot, slot, error);
                        });
    }
}
