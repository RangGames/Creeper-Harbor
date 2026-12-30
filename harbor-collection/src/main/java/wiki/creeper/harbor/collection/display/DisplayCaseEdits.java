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
                            var old = view.rows.get(slot);
                            if (old != null
                                    && old.yoonseul()
                                    && (!target.owner().equals(editor.getUniqueId())
                                            || editor.getInventory().firstEmpty() < 0)) {
                                editor.sendMessage("윤슬 개체 교체·회수는 소유자만 할 수 있어요. 가방 한 칸을 비워 주세요.");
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

    CompletableFuture<Boolean> deposit(
            Player player, long plot, int slot, org.bukkit.inventory.ItemStack stack) {
        return submit(
                player,
                plot,
                slot,
                target -> {
                    var owner = target.owner();
                    var inv = player.getInventory();
                    if (!owner.equals(player.getUniqueId())
                            || api.players().frozen(owner)
                            || !stack.equals(inv.getItemInMainHand())
                            || stack.getAmount() != 1
                            || !(api.items().read(stack).orElse(null)
                                    instanceof wiki.creeper.harbor.core.api.HarborItem.Fish fish)
                            || !fish.yoonseul()
                            || fish.uid() == null)
                        return reject(player, "collection.display.no_permission");
                    var uid = java.util.Objects.requireNonNull(fish.uid());
                    var data = stack.serializeAsBytes();
                    var next =
                            new DisplaySlot(
                                    slot,
                                    fish.species(),
                                    fish.sizeCm(),
                                    fish.quality().stars(),
                                    fish.caughtAt(),
                                    null,
                                    true);
                    inv.setItemInMainHand(org.bukkit.inventory.ItemStack.empty());
                    return api.database()
                            .asyncVoid(
                                    c -> {
                                        PlotDisplays.requireSlot(c, plot, owner, slot);
                                        DisplayRepository.deposit(
                                                c,
                                                plot,
                                                owner,
                                                next,
                                                uid,
                                                data,
                                                fish.season().value());
                                    })
                            .handleAsync(
                                    (_, err) -> {
                                        if (err != null) {
                                            log.error("Specimen deposit failed {}", uid, err);
                                            var _ =
                                                    api.database()
                                                            .async(
                                                                    c ->
                                                                            wiki.creeper.harbor.core
                                                                                    .item.FishLedger
                                                                                    .state(c, uid))
                                                            .thenAcceptAsync(
                                                                    state -> {
                                                                        if (state.orElse(null)
                                                                                == wiki.creeper
                                                                                        .harbor.core
                                                                                        .item
                                                                                        .FishLedger
                                                                                        .State
                                                                                        .ACTIVE)
                                                                            new wiki.creeper.harbor
                                                                                            .collection
                                                                                            .service
                                                                                            .ItemReturns(
                                                                                            api,
                                                                                            log)
                                                                                    .giveBack(
                                                                                            owner,
                                                                                            java
                                                                                                    .util
                                                                                                    .List
                                                                                                    .of(
                                                                                                            stack),
                                                                                            "tank_refund");
                                                                    },
                                                                    tasks.main());
                                            if (player.isOnline())
                                                api.messages()
                                                        .send(
                                                                player,
                                                                "collection.display.save_failed");
                                            return false;
                                        }
                                        api.players().saveSoon(owner);
                                        return update(
                                                player, target, next, "collection.display.set");
                                    },
                                    tasks.main());
                });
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
                                            DisplaySlot row =
                                                    new DisplaySlot(
                                                            slot,
                                                            fish,
                                                            entry.maxSize(),
                                                            entry.bestQuality(),
                                                            entry.firstCaught(),
                                                            null);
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
        PlotView initial = plots.get(plot);
        var tank = initial == null ? null : initial.views.get(slot);
        if (tank == null) return reject(editor, "collection.display.changed_tank");
        int head = tank.head(slot);
        return submit(
                editor,
                plot,
                head,
                target -> {
                    var view = target.view();
                    var style = manager.rules().theme(theme).orElse(null);
                    if (style == null) return reject(editor, "collection.display.theme_not_owned");
                    boolean paid = theme != null && !style.builtin();
                    if (theme != null && !style.builtin()) {
                        if (!themes.owns(target.owner(), theme))
                            return reject(editor, "collection.display.theme_not_owned");
                        long others =
                                view.tankThemes.entrySet().stream()
                                        .filter(
                                                e ->
                                                        e.getKey() != head
                                                                && manager.rules()
                                                                        .theme(e.getValue())
                                                                        .filter(t -> !t.builtin())
                                                                        .isPresent())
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
                            .asyncVoid(
                                    conn -> {
                                        PlotDisplays.requireSlot(conn, plot, target.owner(), head);
                                        if (paid
                                                && theme != null
                                                && use != null
                                                && !use.activate(conn, target.owner(), theme))
                                            throw new java.sql.SQLException(
                                                    "Theme ownership changed");
                                        DisplayRepository.setTheme(conn, plot, head, theme);
                                    })
                            .thenApplyAsync(
                                    _ -> {
                                        if (!current(target)) return false;
                                        if (theme == null) view.tankThemes.remove(head);
                                        else view.tankThemes.put(head, theme);
                                        view.replace(head, view.rows.get(head));
                                        manager.render(view);
                                        if (editor.isOnline())
                                            api.messages()
                                                    .send(editor, "collection.display.theme_set");
                                        return true;
                                    },
                                    tasks.main());
                });
    }

    private boolean update(
            Player editor, Target target, @Nullable DisplaySlot row, String message) {
        if (!current(target)) return false;
        var view = target.view();
        var previous = view.replace(target.slot(), row);
        if (previous != null && previous.yoonseul()) {
            api.mail().ifPresent(mail -> mail.notifyArrived(target.owner()));
            if (editor.isOnline()) editor.sendMessage("전시했던 윤슬 개체를 우편함으로 돌려보냈어요.");
        }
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
        return clearWithoutEditor(plot, slot, false);
    }

    CompletableFuture<Boolean> removeAnchor(long plot, int slot) {
        return clearWithoutEditor(plot, slot, true);
    }

    private CompletableFuture<Boolean> clearWithoutEditor(long plot, int slot, boolean removed) {
        // A removed anchor needs cleanup even when the plot is already unloaded.
        return operations
                .submit(
                        plot,
                        () ->
                                api.database()
                                        .async(
                                                c -> {
                                                    if (removed)
                                                        DisplayRepository.setTheme(
                                                                c, plot, slot, null);
                                                    return DisplayRepository.delete(c, plot, slot);
                                                })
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
