package wiki.creeper.harbor.collection.display;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.api.DisplayCaseService;
import wiki.creeper.harbor.collection.api.DisplaySlot;
import wiki.creeper.harbor.collection.content.DisplayCaseRules;
import wiki.creeper.harbor.collection.data.CollectionRepository;
import wiki.creeper.harbor.collection.data.DisplayRepository;
import wiki.creeper.harbor.collection.hook.NpcBridge;
import wiki.creeper.harbor.collection.service.CollectionManager;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.donor.DonorTier;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.FleetAquarium;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.world.api.HousingService;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.TankBounds;
import wiki.creeper.harbor.world.api.event.DisplayAnchorChangedEvent;
import wiki.creeper.harbor.world.api.event.PlotLoadedEvent;
import wiki.creeper.harbor.world.api.event.PlotUnloadedEvent;

/**
 * Personal aquarium display (docs 20 4.4 'personal aquarium display', 0.1 and 0.6 D11/D14). This
 * class is only loaded when Harbor-World is enabled.
 *
 * <ul>
 *   <li>Tank positions (DisplayAnchor) and the edit permission (EDIT_DISPLAY) belong to World. The
 *       display contents (housing_display), slot count, swimming animation and visitor info live
 *       here.
 *   <li>Display slot count = base + bonus for the best reputation tier across seasons (D11). Tanks
 *       beyond the slot count stay empty (display rows are not deleted, so they show again when
 *       slots grow).
 *   <li>Theme slot count = base + donor tier extra slots (D14, Common DonorTier). When a donation
 *       ends and slots shrink, only the themes of the excess slots revert to the default.
 *   <li>On PlotLoadedEvent a Core rig is spawned per slot, visible only to players inside the plot
 *       or within view_radius blocks of it, and removed on PlotUnloadedEvent. Past part_budget
 *       parts per plot, the simple rig is used instead.
 *   <li>One Interaction per slot: players with edit permission get the edit menu (sneak for info);
 *       visitors get an info Text Display shown for a few seconds only to whoever clicked.
 * </ul>
 */
public final class DisplayCaseManager implements DisplayCaseService, Listener {

    private static final int VIEW_TICKS = 20;
    private static final int SWIM_TICKS = 10;

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final NpcBridge npc;
    private final DisplayCaseRenderer renderer;
    private final DisplayCaseMenus menus;
    private final DisplayCaseHover hover;
    private final DisplayCaseClicks clicks;
    private final DisplayCaseChunks chunks;
    private final Map<Long, PlotView> plots = new HashMap<>();
    private final Map<UUID, SlotRef> boxes = new HashMap<>();
    private final Map<Long, Long> loading = new HashMap<>();
    private long generation;
    private final PlotOperations operations;
    private final DisplayCaseEdits edits;
    private @Nullable BukkitTask task;
    private long ticks;

    private final HousingService housing;

    record SlotRef(long plotId, int slot) {}

    /** One loaded plot. */
    static final class PlotView {
        PlotInfo plot;
        final Map<Integer, DisplaySlot> rows = new TreeMap<>();
        final Map<Integer, HarborId> tankThemes = new TreeMap<>();
        final Map<Integer, SlotView> views = new HashMap<>();
        private final Map<Integer, Long> revisions = new HashMap<>();

        long revision(int slot) {
            return revisions.getOrDefault(slot, 0L);
        }

        @Nullable DisplaySlot replace(int slot, @Nullable DisplaySlot row) {
            revisions.merge(slot, 1L, Long::sum);
            return row == null ? rows.remove(slot) : rows.put(slot, row);
        }

        int slotCount;
        int themeSlots;
        Set<UUID> viewers = Set.of();

        PlotView(PlotInfo plot) {
            this.plot = plot;
        }
    }

    /**
     * One drawn slot. Slots of one tank (several fish in a larger tank, World TankBounds) share the
     * tank's box, swim area and label spot; the first slot of a tank owns its click boxes.
     */
    static final class SlotView {
        /** Middle of the swim area. */
        final Location center;

        final Interaction box;
        final TankBounds tank;

        /** Where info labels appear (above the tank). */
        final Location label;

        /** Swim half-extents around {@link #center} (x, y, z). */
        final double rx;

        final double ry;
        final double rz;

        /** All slots of this tank in slot order (just this slot for a 1×1 tank). */
        List<Integer> mates = List.of();

        /** Click boxes of the tank, removed with the first slot. */
        List<Interaction> boxes = List.of();

        @Nullable RigInstance rig;
        boolean yoonseul;

        /** Floor and tank model displays of this slot, removed with it. */
        final List<Display> props = new ArrayList<>();

        @Nullable Particle particle;

        SlotView(
                Location center,
                Interaction box,
                TankBounds tank,
                Location label,
                double rx,
                double ry,
                double rz) {
            this.center = center;
            this.box = box;
            this.tank = tank;
            this.label = label;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
        }

        /** The first slot of its tank (click and hover target). */
        int head(int slot) {
            return mates.isEmpty() ? slot : mates.getFirst();
        }

        void remove() {
            box.remove();
            boxes.forEach(Interaction::remove);
            RigInstance r = rig;
            if (r != null) {
                r.remove();
            }
            props.forEach(Display::remove);
        }
    }

    public DisplayCaseManager(
            Plugin plugin,
            HarborApi api,
            Tasks tasks,
            Logger log,
            HousingService housing,
            NpcBridge npc,
            ShopThemes themes) {
        this.housing = housing;
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.npc = npc;
        this.operations = new PlotOperations(tasks.main());
        this.edits =
                new DisplayCaseEdits(this, api, housing, tasks, log, themes, plots, operations);
        this.renderer = new DisplayCaseRenderer(this, api, log, housing, boxes);
        this.menus = new DisplayCaseMenus(this, plugin, api, tasks, themes);
        this.hover = new DisplayCaseHover(this, menus, plugin, api, housing, plots, boxes);
        this.clicks = new DisplayCaseClicks(housing, menus, hover, plots, boxes);
        this.chunks = new DisplayCaseChunks(housing, plots);
    }

    /** Tank click Listener (register it next to this one). */
    public Listener clicks() {
        return clicks;
    }

    /** Tank chunk load Listener (register it next to this one). */
    public Listener chunks() {
        return chunks;
    }

    DisplayCaseRules rules() {
        return api.content().snapshot().single(DisplayCaseRules.TYPE);
    }

    public void start() {
        task = tasks.timer(20, 1, this::tick);
        npc.onTierChanged(this::refreshOwner);
    }

    public void stop() {
        BukkitTask t = task;
        if (t != null) {
            t.cancel();
        }
        hover.stop();
        chunks.clear();
        plots.values().forEach(this::despawn);
        plots.clear();
        loading.clear();
        boxes.clear();
    }

    // ------------------------------------------------------------------ slot counts

    @Override
    public CompletableFuture<Integer> slotCount(UUID owner) {
        return npc.loadBestTier(owner).thenApply(tier -> rules().slotCount(tier));
    }

    @Override
    public CompletableFuture<Integer> themeSlotCount(UUID owner) {
        return CompletableFuture.supplyAsync(
                        () -> DonorTier.lookup(api.redis(), owner).extraThemeSlots(),
                        tasks.virtual())
                .thenApplyAsync(extra -> rules().themeSlotCount(extra), tasks.main());
    }

    @Override
    public CompletableFuture<List<DisplaySlot>> slots(long plotId) {
        return operations.submit(
                plotId,
                () ->
                        api.database()
                                .async(c -> DisplayRepository.load(c, plotId))
                                .thenApplyAsync(
                                        rows ->
                                                rows.stream()
                                                        .filter(r -> published(r.fish()))
                                                        .toList(),
                                        tasks.main()));
    }

    // ------------------------------------------------------------------ loading and drawing

    @EventHandler
    public void onPlotLoaded(PlotLoadedEvent event) {
        load(event.plot());
    }

    @EventHandler
    public void onPlotUnloaded(PlotUnloadedEvent event) {
        long id = event.plot().plotId();
        loading.remove(id);
        chunks.forget(id);
        PlotView view = plots.remove(id);
        if (view != null) {
            despawn(view);
        }
    }

    /**
     * A tank was placed or removed. The display only points at the owner's collection (nothing is
     * consumed), so removing a tank empties its slot: the fish goes back to the collection, the
     * owner is told, and a later tank on the same slot number starts empty. A new tank also clears
     * a row left on its slot from before this rule (proposed).
     */
    @EventHandler
    public void onAnchor(DisplayAnchorChangedEvent event) {
        long plotId = event.plot().plotId();
        int slot = event.anchor().slot();
        PlotView view = plots.get(plotId);
        if (view != null) {
            view.plot = event.plot();
        }
        // Take the row out of memory now so the redraw below never shows the old fish
        DisplaySlot row = view == null ? null : view.replace(slot, null);
        boolean wasThemed = view != null && view.tankThemes.remove(slot) != null;
        if (view == null || row != null || wasThemed || !event.added()) {
            UUID owner = event.plot().owner();
            var _ =
                    edits.removeAnchor(plotId, slot)
                            .thenAccept(
                                    removed -> {
                                        if (removed && !event.added()) {
                                            returned(owner, row);
                                        }
                                    });
        }
        if (view != null) {
            render(view);
        }
    }

    private void returned(UUID owner, @Nullable DisplaySlot row) {
        Player player = Bukkit.getPlayer(owner);
        if (player == null || row == null) {
            return;
        }
        String name =
                api.content()
                        .snapshot()
                        .get(FishDef.TYPE, row.fish().id())
                        .map(FishDef::name)
                        .orElseGet(() -> ContentNames.plain(row.fish().id()));
        api.messages()
                .send(player, "collection.display.returned", Placeholder.unparsed("name", name));
    }

    /**
     * Recomputes the slot count of that player's plots when their reputation tier changes (NPC
     * ReputationTierChangedEvent).
     */
    public void refreshOwner(UUID owner) {
        for (PlotView view : plots.values()) {
            if (view.plot.owner().equals(owner)) {
                view.slotCount = rules().slotCount(npc.bestTier(owner));
                render(view);
            }
        }
    }

    private void load(PlotInfo plot) {
        long request = ++generation;
        loading.put(plot.plotId(), request);
        load(plot, request, 0);
    }

    private void load(PlotInfo plot, long request, int retries) {
        long id = plot.plotId();
        UUID owner = plot.owner();
        if (loading.getOrDefault(id, -1L) != request) return;
        var _ =
                operations
                        .submit(
                                id,
                                () -> {
                                    if (loading.getOrDefault(id, -1L) != request)
                                        return CompletableFuture.<Void>completedFuture(null);
                                    var rows =
                                            api.database()
                                                    .async(
                                                            c ->
                                                                    new Snapshot(
                                                                            DisplayRepository.load(
                                                                                    c, id),
                                                                            DisplayRepository
                                                                                    .themes(
                                                                                            c,
                                                                                            id)));
                                    var donor =
                                            CompletableFuture.supplyAsync(
                                                    () ->
                                                            DonorTier.lookup(api.redis(), owner)
                                                                    .extraThemeSlots(),
                                                    tasks.virtual());
                                    return rows.thenCombine(donor, RowsDonor::new)
                                            .thenCombine(
                                                    npc.loadBestTier(owner),
                                                    (rd, b) ->
                                                            new Loaded(
                                                                    rd.rows(), rd.donorExtra(), b))
                                            .thenAcceptAsync(
                                                    loaded -> {
                                                        if (loading.getOrDefault(id, -1L)
                                                                == request) {
                                                            onLoaded(plot, loaded);
                                                            loading.remove(id, request);
                                                        }
                                                    },
                                                    tasks.main());
                                })
                        .exceptionallyAsync(
                                error -> {
                                    if (loading.getOrDefault(id, -1L) == request) {
                                        log.warn("개인 어항을 읽지 못했습니다: 플롯 {}", id, error);
                                        if (retries < 3) {
                                            var _ =
                                                    tasks.later(
                                                            40L << retries,
                                                            () -> load(plot, request, retries + 1));
                                        } else loading.remove(id, request);
                                    }
                                    return null;
                                },
                                tasks.main());
    }

    /** Bundles of async results. */
    private record Snapshot(List<DisplaySlot> fish, Map<Integer, HarborId> themes) {}

    private record RowsDonor(Snapshot rows, int donorExtra) {}

    private record Loaded(Snapshot rows, int donorExtra, int bestTier) {}

    /** Match the original renderer: first valid custom theme in slot order wins. */
    static Map<Integer, HarborId> sharedThemes(
            Map<Integer, HarborId> saved, Map<Integer, Integer> heads, DisplayCaseRules rules) {
        Map<Integer, HarborId> result = new TreeMap<>();
        new TreeMap<>(saved)
                .forEach(
                        (slot, id) -> {
                            int head = heads.getOrDefault(slot, slot);
                            HarborId existing = result.get(head);
                            if (existing == null || rules.theme(existing).isEmpty())
                                result.put(head, id);
                        });
        return result;
    }

    private void onLoaded(PlotInfo plot, Loaded loaded) {
        long id = plot.plotId();
        DisplayCaseRules rules = rules();
        PlotView view = new PlotView(plot);
        loaded.rows().fish().stream()
                .filter(r -> published(r.fish()))
                .forEach(r -> view.rows.put(r.slot(), withTheme(r, null)));
        view.slotCount = rules.slotCount(loaded.bestTier());
        view.themeSlots = rules.themeSlotCount(loaded.donorExtra());
        var heads = new HashMap<Integer, Integer>();
        var anchors = housing.displayAnchors(id);
        var first = new HashMap<wiki.creeper.harbor.world.api.TankBounds, Integer>();
        for (var anchor : anchors) first.merge(housing.tankOf(anchor), anchor.slot(), Integer::min);
        for (var anchor : anchors) heads.put(anchor.slot(), first.get(housing.tankOf(anchor)));
        var original = loaded.rows().themes();
        view.tankThemes.putAll(sharedThemes(original, heads, rules));
        var limited =
                view.tankThemes.entrySet().stream()
                        .filter(
                                e ->
                                        rules.theme(e.getValue())
                                                .filter(t -> !t.builtin())
                                                .isPresent())
                        .map(Map.Entry::getKey)
                        .toList();
        var revert = DisplayCaseRules.themesToRevert(limited, view.themeSlots);
        revert.forEach(view.tankThemes::remove);
        var chosen = Map.copyOf(view.tankThemes);
        if (!chosen.equals(original)) {
            var _ =
                    operations
                            .submit(
                                    id,
                                    () ->
                                            api.database()
                                                    .asyncVoid(
                                                            conn ->
                                                                    DisplayRepository
                                                                            .reconcileThemes(
                                                                                    conn, id,
                                                                                    original,
                                                                                    chosen)))
                            .whenComplete(
                                    (_, error) -> {
                                        if (error != null)
                                            log.error(
                                                    "Tank theme migration failed for {}",
                                                    id,
                                                    error);
                                    });
        }
        if (!revert.isEmpty()) {
            Player owner = Bukkit.getPlayer(plot.owner());
            if (owner != null) {
                api.messages().send(owner, "collection.display.theme_reverted");
            }
        }
        PlotView old = plots.put(id, view);
        if (old != null) {
            despawn(old);
        }
        render(view);
    }

    private void despawn(PlotView view) {
        hover.invalidate(view.plot.plotId());
        renderer.despawn(view);
    }

    boolean canEdit(Player editor, PlotView view, int slot) {
        return edits.canEdit(editor, view, slot);
    }

    boolean current(PlotView view, int slot, long revision) {
        return plots.get(view.plot.plotId()) == view && view.revision(slot) == revision;
    }

    void render(PlotView view) {
        hover.invalidate(view.plot.plotId());
        renderer.render(view);
    }

    // ------------------------------------------------------------------ viewers and swimming

    private void tick() {
        ticks++;
        if (ticks % DisplayCaseHover.PERIOD == 0) {
            hover.tick(ticks);
        }
        for (long id : chunks.due()) {
            PlotView view = plots.get(id);
            if (view != null) {
                render(view);
            }
        }
        if (ticks % VIEW_TICKS == 0) {
            renderer.updateViewers(plots.values());
        }
        if (ticks % SWIM_TICKS == 0) {
            DisplayCaseRenderer.swimAll(plots.values());
        }
    }

    record Selection(boolean fleet, Map<FishId, CollectionEntry> entries) {}

    CompletableFuture<Map<FishId, CollectionEntry>> ownerCollection(UUID owner) {
        return selection(owner).thenApply(Selection::entries);
    }

    /**
     * Use the same source when listing and committing a display. Never merge personal catches into
     * a fleet.
     */
    CompletableFuture<Selection> selection(UUID owner) {
        Optional<HarborPlayer> online = api.players().get(owner);
        if (online.isPresent()) {
            return CompletableFuture.completedFuture(
                    new Selection(
                            false,
                            visibleCollection(
                                    online.get().get(CollectionManager.COMPONENT).total())));
        }
        SeasonId season = api.infra().season();
        boolean fleets = Bukkit.getPluginManager().isPluginEnabled("Harbor-Social");
        return api.database()
                .async(
                        c -> {
                            if (fleets) {
                                var shared = FleetAquarium.catches(c, owner);
                                if (shared.isPresent()) {
                                    var entries = new HashMap<FishId, CollectionEntry>();
                                    // A fleet records the best size and date, not a grade. Zero
                                    // means ungraded.
                                    shared.get()
                                            .forEach(
                                                    (id, record) ->
                                                            entries.put(
                                                                    id,
                                                                    CollectionEntry.first(
                                                                            record.recordedAt(),
                                                                            record.size(),
                                                                            0)));
                                    return new Selection(true, entries);
                                }
                            }
                            return new Selection(
                                    false, CollectionRepository.load(c, owner, season).total());
                        })
                .thenApplyAsync(
                        source ->
                                new Selection(source.fleet(), visibleCollection(source.entries())),
                        tasks.main());
    }

    private boolean published(FishId id) {
        return api.content()
                .snapshot()
                .get(FishDef.TYPE, id.id())
                .filter(f -> !f.releaseOnly() && f.season() <= api.infra().season().value())
                .isPresent();
    }

    private Map<FishId, CollectionEntry> visibleCollection(Map<FishId, CollectionEntry> entries) {
        var visible = new HashMap<>(entries);
        visible.keySet().removeIf(id -> !published(id));
        return Map.copyOf(visible);
    }

    // ------------------------------------------------------------------ editing

    @Override
    public CompletableFuture<Boolean> set(Player editor, long plotId, int slot, FishId fish) {
        return edits.set(editor, plotId, slot, fish);
    }

    @Override
    public CompletableFuture<Boolean> setTheme(
            Player editor, long plotId, int slot, @Nullable HarborId theme) {
        return edits.setTheme(editor, plotId, slot, theme);
    }

    @Override
    public CompletableFuture<Boolean> clear(@Nullable Player editor, long plotId, int slot) {
        return edits.clear(editor, plotId, slot);
    }

    void deposit(Player player, long plot, int slot, org.bukkit.inventory.ItemStack item) {
        var _ = edits.deposit(player, plot, slot, item);
    }

    static DisplaySlot withTheme(DisplaySlot r, @Nullable HarborId theme) {
        return new DisplaySlot(
                r.slot(), r.fish(), r.size(), r.quality(), r.firstCaught(), theme, r.yoonseul());
    }
}
