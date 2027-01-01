package wiki.creeper.harbor.jobs.service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.jobs.api.AdvanceResult;
import wiki.creeper.harbor.jobs.api.CapstoneState;
import wiki.creeper.harbor.jobs.api.ExpGrant;
import wiki.creeper.harbor.jobs.api.InvestResult;
import wiki.creeper.harbor.jobs.api.JobState;
import wiki.creeper.harbor.jobs.api.JobsService;
import wiki.creeper.harbor.jobs.api.SkillNodeInfo;
import wiki.creeper.harbor.jobs.api.event.CapstoneUsedEvent;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.content.JobsBalance;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.data.JobsRepository;

/**
 * Jobs core logic (docs 20 2.4): experience and levels, job advancement, skill investment, resets
 * and line changes, modifier registration. Main thread only. Every change involving currency uses
 * CurrencyService.atomic to bind the ledger entry and module table updates in one transaction.
 */
public final class JobsManager implements JobsService, Listener {

    public static final PlayerComponent<JobsData> COMPONENT =
            new PlayerComponent<>(
                    "jobs",
                    (c, uuid, season) ->
                            JobsRepository.loadForPlay(c, uuid, season, Harbor.api().time()),
                    JobsRepository::saveState);

    static final StatKey EXP_GAIN = StatKey.of("exp_gain");

    /** Admin skill reset scopes. */
    public static final List<String> RESET_SCOPES = List.of("common", "line", "all");

    private final Plugin plugin;
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final Map<UUID, Set<String>> sources = new HashMap<>();
    private final Set<UUID> busy = new HashSet<>();
    private LevelCurve curve;
    private @Nullable CapstoneService capstones;
    private @Nullable CatchUpService catchUp;
    private java.util.function.@Nullable Predicate<Player> advanceCutscene;
    private final JobSelectScreen selectScreen = new JobSelectScreen(this);
    private final JobAdvancement advancement = new JobAdvancement(this);
    private final SkillResets resets = new SkillResets(this);
    private final SkillAllocator allocator = new SkillAllocator(this);
    private final JobProgression progression;
    private final Techniques techniques;

    public Techniques techniques() {
        return techniques;
    }

    @Override
    public void practice(UUID player, wiki.creeper.harbor.jobs.api.Practice activity, int units) {
        techniques.record(player, activity, units);
    }

    private final JoinRewards joinRewards = new JoinRewards(this);

    public JobsManager(Plugin plugin, HarborApi api, Tasks tasks, Logger log) {
        this.plugin = plugin;
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.curve = LevelCurve.of(balance());
        this.progression = new JobProgression(this, api, advancement);
        this.techniques = new Techniques(this);
    }

    /**
     * Job advancement cutscene (docs 20 0.3: CutsceneService via the optional NPC dependency).
     * Returns true if playback started; otherwise the default title effect is used.
     */
    public void setAdvanceCutscene(java.util.function.@Nullable Predicate<Player> cutscene) {
        this.advanceCutscene = cutscene;
    }

    private boolean lobby;

    /**
     * Lobby: skill nodes missing from this server's content are not refunded on join (its content
     * folder may be older than the main server's; the main server decides).
     */
    public void lobby() {
        lobby = true;
    }

    public void attach(CapstoneService capstoneService, CatchUpService catchUpService) {
        this.capstones = capstoneService;
        this.catchUp = catchUpService;
    }

    // ------------------------------------------------------------------ Collaborator access

    HarborApi api() {
        return api;
    }

    Tasks tasks() {
        return tasks;
    }

    Logger log() {
        return log;
    }

    Plugin plugin() {
        return plugin;
    }

    /** Players with a currency change in flight (one at a time per player). */
    Set<UUID> busy() {
        return busy;
    }

    java.util.function.@Nullable Predicate<Player> advanceCutscene() {
        return advanceCutscene;
    }

    // ------------------------------------------------------------------ Lookup

    JobSelectScreen selectScreen() {
        return selectScreen;
    }

    /**
     * The selection screen's event handlers. Registered at enable, not on first use: its join
     * handler puts a player back who was on the screen when the server stopped.
     */
    public Listener selectScreenListener() {
        return selectScreen;
    }

    /**
     * Opens the job line picker without advancing anyone (admin look at the screen): the pick is
     * only reported back in chat.
     */
    public void previewSelect(Player player) {
        selectScreen.open(
                player,
                List.of(JobLine.values()),
                line ->
                        api().messages()
                                .send(
                                        player,
                                        "jobs.select.preview_picked",
                                        Placeholder.unparsed(
                                                "job",
                                                lineDef(line)
                                                        .map(d -> d.name(2))
                                                        .orElseGet(
                                                                () ->
                                                                        api().messages()
                                                                                .plainText(
                                                                                        "display_fallback."
                                                                                                + line
                                                                                                        .key())))),
                () -> {});
    }

    public JobsBalance balance() {
        return new JobsBalance(api.content().snapshot().single(Balance.TYPE));
    }

    public ContentSnapshot content() {
        return api.content().snapshot();
    }

    public LevelCurve curve() {
        return curve;
    }

    public Optional<JobLineDef> lineDef(@Nullable JobLine line) {
        if (line == null) {
            return Optional.empty();
        }
        return content().all(JobLineDef.TYPE).values().stream()
                .filter(d -> d.line() == line)
                .findFirst();
    }

    public JobsData data(HarborPlayer hp) {
        return hp.get(COMPONENT);
    }

    @Override
    public JobState state(UUID player) {
        HarborPlayer hp = api.players().get(player).orElseThrow();
        int cap = levelCap(hp.jobTier());
        return new JobState(
                hp.jobLine(),
                hp.jobTier(),
                hp.level(),
                hp.exp(),
                hp.level() >= cap ? 0 : curve.need(hp.level()),
                cap);
    }

    @Override
    public Quality qualityCap(UUID player) {
        JobTier tier = api.players().get(player).map(HarborPlayer::jobTier).orElse(JobTier.FIRST);
        return Quality.of(Math.clamp(balance().qualityCap(tier), Quality.MIN, Quality.MAX));
    }

    int levelCap(JobTier tier) {
        return Math.min(balance().levelCap(tier), curve.maxLevel());
    }

    @Override
    public long grantExp(UUID player, ExpGrant grant) {
        return progression.grantExp(player, grant);
    }

    public void addExp(HarborPlayer hp, long amount) {
        progression.addExp(hp, amount);
    }

    @Override
    public boolean claimTierFirstQuality(UUID player, Quality quality) {
        return progression.claimTierFirstQuality(player, quality);
    }

    void updateCatchup(UUID uuid) {
        if (catchUp != null) catchUp.apply(uuid);
    }

    // ------------------------------------------------------------------ Job advancement

    @Override
    public CompletableFuture<AdvanceResult> requestAdvance(Player player, JobTier target) {
        return advancement.request(player, target);
    }

    /** Main thread after commit: cache → automatic passives → apply overflow → event → cutscene. */
    void afterAdvance(HarborPlayer hp, JobTier target, JobLine line) {
        advancement.afterAdvance(hp, target, line);
    }

    // ------------------------------------------------------------------ Skills

    public Map<SkillId, SkillNode> nodes() {
        Map<SkillId, SkillNode> result = new HashMap<>();
        content().all(SkillNode.TYPE).values().forEach(n -> result.put(n.id(), n));
        return result;
    }

    /** Total mulbineul invested in a tree. */
    public long pointsIn(JobsData data, Predicate<SkillNode> filter) {
        return SkillAllocator.pointsIn(nodes(), data, filter);
    }

    /** Whether investment is possible (docs 20 2.4 check order). OK means it is. */
    public InvestResult checkInvest(HarborPlayer hp, SkillId nodeId) {
        return allocator.check(hp, nodeId);
    }

    /**
     * Invests one rank. Mulbineul deduction (SKILL_INVEST) and the skill_alloc update in one
     * transaction.
     */
    @Override
    public CompletableFuture<InvestResult> invest(Player player, SkillId nodeId) {
        return allocator.invest(player, nodeId);
    }

    /**
     * Common tree reset: free once per season, then gold. Common tree investments are refunded 100%
     * (proposed value).
     *
     * @param charge false means no cost (admin)
     * @param refund false means no refund (admin)
     */
    public CompletableFuture<Boolean> resetCommon(UUID uuid, boolean charge, boolean refund) {
        return resets.resetCommon(uuid, charge, refund);
    }

    /**
     * Line change: deducts gold, refunds line tree investments × 0.8 rounded down, keeps the common
     * tree.
     */
    public CompletableFuture<Boolean> changeLine(UUID uuid, JobLine newLine, boolean charge) {
        return resets.changeLine(uuid, newLine, charge);
    }

    /** Line change cooldown length (balance.yml jobs.line_change_cooldown_days). */
    Duration lineChangeCooldown() {
        return Duration.ofMinutes(Math.round(balance().lineChangeCooldownDays() * 24 * 60));
    }

    /**
     * If the player's line change is still on cooldown, sends the remaining time and returns true
     * (NPC dialog pre-check; changeLine checks again).
     */
    public boolean lineChangeBlocked(Player player) {
        HarborPlayer hp = api.players().get(player);
        Duration left =
                SkillResets.cooldownLeft(data(hp), lineChangeCooldown(), java.time.Instant.now());
        if (!left.isPositive()) {
            return false;
        }
        SkillResets.sendCooldown(this, player, left);
        return true;
    }

    /**
     * Admin reset: scope = common · line · all. With refund, investments are refunded 100%; no
     * cost.
     */
    public CompletableFuture<Boolean> adminReset(UUID uuid, String scope, boolean refund) {
        return resets.adminReset(uuid, scope, refund);
    }

    /** Admin: forcibly sets tier and line (no gold deduction). */
    public CompletableFuture<Boolean> forceTier(UUID uuid, JobTier tier, @Nullable JobLine line) {
        return resets.forceTier(uuid, tier, line);
    }

    // ------------------------------------------------------------------ Modifiers

    /**
     * Re-registers node effects and automatic passives as modifiers. Sources: skill:<node>,
     * job:<line>:<tier>. Active capstone effects are applied only on use.
     */
    public void rebuildModifiers(HarborPlayer hp) {
        UUID uuid = hp.uuid();
        Set<String> old = sources.getOrDefault(uuid, Set.of());
        old.forEach(source -> api.modifiers().removeSource(uuid, source));
        Set<String> added = new HashSet<>();
        Map<SkillId, SkillNode> nodes = nodes();
        for (Map.Entry<SkillId, Integer> e : data(hp).skills().entrySet()) {
            SkillNode node = nodes.get(e.getKey());
            if (node == null
                    || node.isActive()
                    || !SkillAllocator.allowed(
                            node, hp.jobTier().level(), hp.jobLine().orElse(null))) {
                continue;
            }
            String source = "skill:" + node.id().id().path();
            for (SkillNode.Effect effect : node.effects()) {
                double value =
                        effect.op() == Modifier.Op.MULTIPLY
                                ? Math.pow(effect.valuePerRank(), e.getValue())
                                : effect.valuePerRank() * e.getValue();
                api.modifiers()
                        .add(uuid, new Modifier(effect.stat(), effect.op(), value, source, null));
            }
            added.add(source);
        }
        JobLine line = hp.jobLine().orElse(null);
        Optional<JobLineDef> def = lineDef(line);
        if (def.isPresent()) {
            for (JobLineDef.Passive passive : def.get().passives()) {
                if (hp.jobTier().level() >= passive.tier()) {
                    String source = "job:" + def.get().line().key() + ":" + passive.tier();
                    api.modifiers()
                            .add(uuid, Modifier.add(passive.stat(), passive.value(), source));
                    added.add(source);
                }
            }
        }
        sources.put(uuid, added);
        techniques.sync(hp);
        if (capstones != null && !lobby) capstones.sync(hp);
    }

    // ------------------------------------------------------------------ Capstones

    @Override
    public CapstoneState capstone(UUID player) {
        return capstones == null
                ? new CapstoneState(Optional.empty(), Duration.ZERO, -1)
                : capstones.state(player);
    }

    @Override
    public CompletableFuture<Result<List<Long>, LedgerError>> postWeeklyUse(
            SkillId node, int week, LedgerEntry payment, SqlConsumer extra) {
        UUID uuid = payment.player();
        var player = api.players().get(uuid);
        CapstoneState state = capstone(uuid);
        if (player.isEmpty()
                || state.node().filter(node::equals).isEmpty()
                || state.weeklyUsesLeft() <= 0
                || week != CapstoneState.weekKey(api.time())
                || api.players().frozen(uuid)
                || !busy.add(uuid)) {
            return CompletableFuture.completedFuture(Result.err(LedgerError.REJECTED));
        }
        HarborPlayer hp = player.get();
        var season = hp.season();
        Instant now = Instant.now();
        var end = week < 0 ? api.time().nextWeeklyReset() : null;
        JobsData next = CapstoneService.nextUse(data(hp), now, week, true, false);
        CompletableFuture<Result<List<Long>, LedgerError>> write;
        try {
            write =
                    api.currency()
                            .atomic(
                                    List.of(payment),
                                    c -> {
                                        // An older server could have settled week zero after login.
                                        if (end != null
                                                && JobsRepository.legacyBigDealUsed(
                                                        c, uuid, season, end, null)) {
                                            throw new LedgerException(
                                                    LedgerError.DUPLICATE, "이미 사용한 주간 거래");
                                        }
                                        extra.accept(c);
                                        JobsRepository.saveUse(c, uuid, season, next);
                                    });
        } catch (RuntimeException e) {
            busy.remove(uuid);
            throw e;
        }
        api.players().holdSession(uuid, write);
        return write.whenComplete(
                (result, error) -> {
                    busy.remove(uuid);
                    if (error != null
                            || result == null
                            || !result.isOk()
                            || !hp.equals(api.players().get(uuid).orElse(null))) return;
                    hp.set(COMPONENT, CapstoneService.nextUse(data(hp), now, week, true, false));
                    Bukkit.getPluginManager().callEvent(new CapstoneUsedEvent(uuid, node));
                });
    }

    @Override
    public CompletableFuture<Boolean> consumeWeeklyUse(UUID player) {
        return capstones == null
                ? CompletableFuture.completedFuture(false)
                : capstones.consumeWeeklyUse(player);
    }

    // ------------------------------------------------------------------ Skill API

    private static SkillNodeInfo info(SkillNode n) {
        return new SkillNodeInfo(
                n.id(),
                n.name(),
                n.tree(),
                Optional.ofNullable(n.line()),
                n.tier(),
                n.maxRank(),
                n.cost(),
                n.requiredNodes(),
                n.isActive());
    }

    @Override
    public List<SkillNodeInfo> skillNodes() {
        return content().all(SkillNode.TYPE).values().stream()
                .sorted(java.util.Comparator.comparing(n -> n.id().toString()))
                .map(JobsManager::info)
                .toList();
    }

    @Override
    public Optional<SkillNodeInfo> skillNode(SkillId node) {
        return content().get(SkillNode.TYPE, node.id()).map(JobsManager::info);
    }

    @Override
    public CompletableFuture<Integer> storedRank(UUID player, SkillId node) {
        if (skillNode(node).isEmpty()) return CompletableFuture.completedFuture(0);
        var season = api.infra().season();
        return api.database().async(c -> JobsRepository.rank(c, player, season, node));
    }

    @Override
    public Map<SkillId, Integer> skills(UUID player) {
        return api.players().get(player).map(hp -> Map.copyOf(data(hp).skills())).orElse(Map.of());
    }

    @Override
    public long skillPoints(UUID player) {
        return api.players().get(player).map(hp -> hp.balance(Currency.MULBINEUL)).orElse(0L);
    }

    @Override
    public InvestResult checkInvest(UUID player, SkillId node) {
        return api.players()
                .get(player)
                .map(hp -> checkInvest(hp, node))
                .orElse(InvestResult.FAILED);
    }

    @Override
    public CompletableFuture<Boolean> resetCommonSkills(UUID player) {
        if (api.players().get(player).isEmpty()) {
            return CompletableFuture.completedFuture(false);
        }
        return resetCommon(player, true, true);
    }

    @Override
    public CompletableFuture<Boolean> changeLine(UUID player, JobLine line) {
        if (api.players().get(player).isEmpty()) {
            return CompletableFuture.completedFuture(false);
        }
        return changeLine(player, line, true);
    }

    @Override
    public CompletableFuture<Boolean> adminResetSkills(UUID player, String scope, boolean refund) {
        if (api.players().get(player).isEmpty() || !RESET_SCOPES.contains(scope)) {
            return CompletableFuture.completedFuture(false);
        }
        return adminReset(player, scope, refund);
    }

    @Override
    public CompletableFuture<Boolean> adminSetTier(
            UUID player, JobTier tier, @Nullable JobLine line) {
        if (api.players().get(player).isEmpty()) {
            return CompletableFuture.completedFuture(false);
        }
        return forceTier(player, tier, line);
    }

    @Override
    public boolean adminSetLevel(UUID player, int level, long exp) {
        Optional<HarborPlayer> found = api.players().get(player);
        if (found.isEmpty()) {
            return false;
        }
        HarborPlayer hp = found.get();
        int lv = Math.clamp(level, 1, curve.maxLevel());
        long need = curve.need(lv);
        long e = need <= 0 ? 0 : Math.clamp(exp, 0, need - 1);
        hp.setJob(hp.jobLine().orElse(null), hp.jobTier(), lv, e);
        hp.set(COMPONENT, data(hp).withOverflow(0));
        updateCatchup(player);
        return true;
    }

    // ------------------------------------------------------------------ Events

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        api.players()
                .get(event.getPlayer().getUniqueId())
                .ifPresent(
                        hp -> {
                            joinRewards.grantSeasonJoin(hp);
                            if (!lobby) {
                                joinRewards.refundRemovedNodes(hp);
                            }
                            rebuildModifiers(hp);
                            if (catchUp != null) {
                                catchUp.apply(hp.uuid());
                            }
                            if (data(hp).overflowExp() > 0 && hp.level() < levelCap(hp.jobTier())) {
                                long stored = data(hp).overflowExp();
                                hp.set(COMPONENT, data(hp).withOverflow(0));
                                addExp(hp, stored);
                            }
                            if (!lobby && capstones != null) {
                                capstones.restoreCooldown(event.getPlayer());
                            }
                        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sources.remove(event.getPlayer().getUniqueId());
        advancement.cancel(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        techniques.reload();
        curve = LevelCurve.of(balance());
        api.players()
                .online()
                .forEach(
                        hp -> {
                            rebuildModifiers(hp);
                            updateCatchup(hp.uuid());
                        });
    }

    public void stop() {
        selectScreen.stop();
        advancement.stop();
    }

    public static String signed(double value) {
        return (value >= 0 ? "+" : "") + value;
    }
}
