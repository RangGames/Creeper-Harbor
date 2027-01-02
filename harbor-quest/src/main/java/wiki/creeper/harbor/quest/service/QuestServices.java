package wiki.creeper.harbor.quest.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.BoardState;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;

/**
 * Bundle of Quest services (engine, rewards, board, tracking, chronicle, server progress) and the
 * entry point used by the UI and commands.
 */
public final class QuestServices {

    private final QuestEngine engine;
    private final ReoBoatScene boats;
    final Fieldwork fieldwork;
    private final RewardPayer payer;
    private final BoardManager board;
    private final Tracker tracker;
    private final TrackerBar trackerBar;
    private final QuestLocator locator;
    private final ChronicleManager chronicle;
    private final ServerProgressManager progress;
    private final AchievementManager achievements;

    private QuestServices(QuestEngine engine) {
        this.engine = engine;
        this.boats = new ReoBoatScene(engine);
        this.fieldwork = new Fieldwork(engine);
        this.payer = new RewardPayer(engine);
        this.board = new BoardManager(engine);
        this.tracker = new Tracker(engine);
        this.trackerBar = tracker.trackerBar;
        this.locator = tracker.locator;
        this.chronicle = new ChronicleManager(engine);
        this.progress = new ServerProgressManager(engine);
        engine.attach(payer, board, tracker, chronicle);
        this.achievements = new AchievementManager(engine);
        engine.attachAchievements(achievements);
    }

    public static QuestServices create(Plugin plugin, HarborApi api, Tasks tasks, Logger log) {
        return new QuestServices(new QuestEngine(plugin, api, tasks, log, Deps.resolve()));
    }

    public QuestEngine engine() {
        return engine;
    }

    public ChronicleManager chronicle() {
        return chronicle;
    }

    public AchievementManager achievements() {
        return achievements;
    }

    public ServerProgressManager serverProgress() {
        return progress;
    }

    public BoardManager board() {
        return board;
    }

    /** Lobby residents use the same walking route without enabling quest progression there. */
    public wiki.creeper.harbor.npc.api.ResidentGuide residentGuide() {
        if (engine.isViewOnly()) {
            var _ = engine.tasks.timer(20, 20, locator::refresh);
            long ticks =
                    Math.max(
                            1, engine.balance().integer("quest.tracker.waypoint_refresh_ticks", 5));
            var _ = engine.tasks.timer(40, ticks, tracker::showWaypoints);
        }
        return tracker;
    }

    public TrackerBar trackerBar() {
        return trackerBar;
    }

    /**
     * Periodic tasks: batched action bar (20 ticks), tracker boss bar and locator bar waypoint (20
     * ticks), location check (10 ticks), tracking direction (balance.yml, default 5 ticks), board
     * entities (600 ticks), event period end (1200 ticks), climax.
     */
    public void start(java.util.function.Consumer<Player> openBoard) {
        board.setOpener(openBoard);
        board.cleanup();
        var _ = engine.tasks.timer(20, 20, tracker::flushBars);
        var _ = engine.tasks.timer(20, 20, trackerBar::refresh);
        var _ = engine.tasks.timer(20, 20, locator::refresh);
        var _ = engine.tasks.timer(10, 10, tracker::pollPositions);
        var _ = engine.tasks.timer(2, 2, fieldwork::tick);
        long waypointTicks =
                Math.max(1, engine.balance().integer("quest.tracker.waypoint_refresh_ticks", 5));
        var _ = engine.tasks.timer(40, waypointTicks, tracker::showWaypoints);
        var _ = engine.tasks.timer(40, 600, board::ensureEntity);
        var _ = engine.tasks.timer(1200, 1200, engine::failExpiredEvents);
        progress.start();
    }

    /** Event subscriptions, NPC integration, optional dependency links, season hook. */
    public void registerHooks(Plugin plugin) {
        new OptionalBridges(engine).register(plugin);
        wiki.creeper.harbor.season.api.SeasonServices.hooks()
                .register(plugin, new QuestSeasonHook());
    }

    public void offerScene(Player viewer, NpcId npc, QuestDef def) {
        boats.show(viewer, npc, def.id());
    }

    public void stop() {
        boats.stop();
        board.cleanup();
        trackerBar.clear();
        locator.clear();
    }

    public HandoffBlocker.Verdict handoff(Player player, String destination) {
        return payer.handoff(player);
    }

    public List<Map.Entry<QuestDef, QuestEntry>> open(HarborPlayer hp) {
        return engine.open(hp);
    }

    /** NPC dialog engine (when showing accept offers and quest lists in the NPC's dialog style). */
    public wiki.creeper.harbor.npc.api.DialogService npcDialogs() {
        return engine.deps.dialogs();
    }

    public wiki.creeper.harbor.npc.api.NpcService npcs() {
        return engine.deps.npcs();
    }

    /** Content world ID (balance.yml world_alias). */
    public String worldId(org.bukkit.World world) {
        return tracker.worldId(world);
    }

    public Component npcName(Player viewer, NpcId npc) {
        return engine.deps.npcs().displayName(viewer, npc);
    }

    public int remainingPicks(HarborPlayer hp, QuestType kind) {
        return board.remainingPicks(hp, kind);
    }

    public CompletableFuture<BoardState> ensureBoard(Player player, QuestType kind) {
        return board.ensure(player, kind, false);
    }

    /** Reward preview (before accepting, based on the current region). */
    public Progress.Snapshot preview(HarborPlayer hp, QuestDef def) {
        return payer.snapshot(hp, def);
    }

    /** Admin command: force complete. */
    public CompletableFuture<Boolean> forceComplete(Player player, QuestDef def, boolean reward) {
        return payer.complete(player, def, reward);
    }

    void onJobAdvanced(Player player, int tier) {
        payer.onJobAdvanced(player, tier);
    }

    void recover(Player player) {
        payer.recover(player);
    }

    void forget(java.util.UUID uuid) {
        boats.forget(uuid);
        fieldwork.forget(uuid);
        engine.forget(uuid);
        tracker.forget(uuid);
        trackerBar.forget(uuid);
        locator.forget(uuid);
    }

    void expireBoards(Player player, java.util.Set<QuestType> kinds) {
        board.expire(player, kinds);
    }
}
