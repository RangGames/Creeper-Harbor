package wiki.creeper.harbor.quest.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.content.Repeat;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.Requirements;

/**
 * Quest state computation and caches (docs 20 6.4): acceptability, period, requirements, abandon
 * cooldown, objective inverted index. Main thread only.
 */
final class QuestAvailability {

    private final QuestEngine engine;
    private final Map<UUID, QuestCapacity> capacities = new HashMap<>();

    int count(HarborPlayer hp, QuestType type) {
        var capacity =
                capacities.computeIfAbsent(
                        hp.uuid(),
                        ignored ->
                                new QuestCapacity(
                                        hp.get(QuestEngine.COMPONENT),
                                        engine::def,
                                        engine.isViewOnly(),
                                        FirstVoyage.dock(engine)));
        return capacity.count(type, engine::cycleOf);
    }

    // Administrative corrections can move the level in either direction without a level-up
    // event. Never apply an old prerequisite decision to another level or job tier.
    private record CachedAvailability(int level, int tier, Map<QuestId, QuestEngine.Avail> states) {
        boolean matches(HarborPlayer player) {
            return level == player.level() && tier == player.jobTier().level();
        }
    }

    private final Map<UUID, CachedAvailability> availCache = new HashMap<>();
    private final Map<UUID, Map<String, List<QuestId>>> index = new HashMap<>();
    private final Map<String, Instant> abandonCooldown = new HashMap<>();

    QuestAvailability(QuestEngine engine) {
        this.engine = engine;
    }

    void invalidate(UUID uuid) {
        availCache.remove(uuid);
        capacities.remove(uuid);
        index.remove(uuid);
    }

    void invalidateAll() {
        availCache.clear();
        capacities.clear();
        index.clear();
    }

    /** Computed state (cached). */
    QuestEngine.Avail avail(HarborPlayer hp, QuestDef def) {
        if (!CbtQuests.visible(engine.season(), def))
            return new QuestEngine.Avail(QuestState.LOCKED, 0);
        var base = prerequisites(hp, def);
        if (base.state() != QuestState.AVAILABLE) return base;
        return QuestCapacity.apply(base, count(hp, def.type()), engine.activeLimit());
    }

    private QuestEngine.Avail prerequisites(HarborPlayer hp, QuestDef def) {
        var snapshot = availCache.get(hp.uuid());
        if (snapshot == null || !snapshot.matches(hp)) {
            snapshot = new CachedAvailability(hp.level(), hp.jobTier().level(), new HashMap<>());
            availCache.put(hp.uuid(), snapshot);
        }
        var cache = snapshot.states();
        QuestEngine.Avail cached = cache.get(def.id());
        if (cached != null && cached.lockedWeek() == 0 && def.repeat() == Repeat.NONE) {
            return cached;
        }
        QuestEngine.Avail computed = compute(hp, def);
        cache.put(def.id(), computed);
        return computed;
    }

    private QuestEngine.Avail compute(HarborPlayer hp, QuestDef def) {
        QuestData data = hp.get(QuestEngine.COMPONENT);
        QuestEntry entry = data.entries().get(def.id());
        if (entry != null) {
            QuestState s = entry.state();
            if (engine.payerAttached() && engine.payer().completing(hp.uuid(), def.id())) {
                return new QuestEngine.Avail(QuestState.COMPLETING, 0);
            }
            boolean sameCycle = engine.inCurrentCycle(def, entry);
            if (sameCycle && (s == QuestState.ACTIVE || s == QuestState.READY)) {
                return new QuestEngine.Avail(s, 0);
            }
            if ((s == QuestState.COMPLETED || s == QuestState.FAILED) && sameCycle) {
                return new QuestEngine.Avail(s, 0);
            }
        }
        // A missing historical exam row is not an invitation to repeat an owned tier.
        // Keep existing rows above intact, including already started story chapters.
        int advance = def.rewards().jobAdvance();
        if ((advance > 0 && advance <= hp.jobTier().level())
                || pendingExam(hp, def)
                || data.pastInsertion(def)
                || !inWindow(def)) {
            return new QuestEngine.Avail(QuestState.LOCKED, 0);
        }
        if (def.type().board() && !engine.board().offered(hp, def)) {
            return new QuestEngine.Avail(QuestState.LOCKED, 0);
        }
        if (abandonCooldown(hp.uuid(), def).isPresent()) {
            return new QuestEngine.Avail(QuestState.LOCKED, 0);
        }
        Requirements.Outcome outcome =
                Requirements.evaluate(
                        def.requires(),
                        facts(
                                hp,
                                def.type() == wiki.creeper.harbor.quest.content.QuestType.REGION));
        if (outcome.lockedWeek() > 0
                && (def.main() || def.type() == wiki.creeper.harbor.quest.content.QuestType.JOB)
                && engine.season() == 1
                && engine.deps.clock().week() == 0
                && wiki.creeper.harbor.quest.logic.StoryLuck.previewWeek(
                                engine.balance(), engine.api.time().gameDay())
                        >= outcome.lockedWeek()) {
            return new QuestEngine.Avail(QuestState.AVAILABLE, 0);
        }
        return outcome.met()
                ? new QuestEngine.Avail(QuestState.AVAILABLE, 0)
                : new QuestEngine.Avail(QuestState.LOCKED, outcome.lockedWeek());
    }

    boolean inWindow(QuestDef def) {
        QuestDef.TimeWindow window = def.timeWindow();
        if (window == null) {
            return true;
        }
        LocalDateTime now = engine.api.time().now().toLocalDateTime();
        LocalDateTime start = window.start();
        LocalDateTime end = window.end();
        return (start == null || !now.isBefore(start)) && (end == null || now.isBefore(end));
    }

    /** Only legacy paid-but-unsubmitted exams delay a new chapter, never missing rows. */
    boolean pendingExam(HarborPlayer hp, QuestDef def) {
        int required = def.requires().jobTier();
        if (!def.main() || required < 2 || required > hp.jobTier().level()) return false;
        return open(hp).stream()
                .anyMatch(
                        pair ->
                                pair.getKey().rewards().jobAdvance() == required
                                        && pair.getValue().state() == QuestState.READY);
    }

    Requirements.Facts facts(HarborPlayer hp) {
        return facts(hp, false);
    }

    private Requirements.Facts facts(HarborPlayer hp, boolean local) {
        UUID uuid = hp.uuid();
        QuestData data = hp.get(QuestEngine.COMPONENT);
        return new Requirements.Facts() {
            @Override
            public boolean completed(QuestId quest) {
                QuestEntry e = data.entries().get(quest);
                if (e != null && e.state() == QuestState.COMPLETED) return true;
                // Only local errands inherit evidence of progress beyond an inserted chapter.
                return local
                        && quest.id().path().startsWith("quest/main/")
                        && engine.def(quest).filter(data::pastInsertion).isPresent();
            }

            @Override
            public int level() {
                return hp.level();
            }

            @Override
            public int jobTier() {
                return hp.jobTier().level();
            }

            @Override
            public boolean playerFlag(String flag) {
                return engine.api.flags().hasPlayer(uuid, flag);
            }

            @Override
            public boolean serverFlag(String flag) {
                return engine.api.flags().hasServer(flag);
            }

            @Override
            public int week() {
                return engine.deps.clock().week();
            }

            @Override
            public int affinityLevel(NpcId npc) {
                return engine.deps.affinity().level(uuid, npc);
            }

            @Override
            public int reputationTier() {
                return engine.deps.reputation().tier(uuid);
            }
        };
    }

    /**
     * Objective inverted index: objective type → quests with a currently progressing objective of
     * that type (docs 20 6.4, only the current objective for sequence).
     */
    Map<String, List<QuestId>> index(HarborPlayer hp) {
        Map<String, List<QuestId>> cached = index.get(hp.uuid());
        if (cached != null) {
            return cached;
        }
        Map<String, List<QuestId>> built = new HashMap<>();
        for (QuestEntry e : hp.get(QuestEngine.COMPONENT).entries().values()) {
            if (e.state() != QuestState.ACTIVE) {
                continue;
            }
            engine.def(e.quest())
                    .filter(d -> engine.inCurrentCycle(d, e))
                    .ifPresent(
                            d -> {
                                for (Objective o : QuestMachine.current(d, e.progress())) {
                                    List<QuestId> list =
                                            built.computeIfAbsent(o.type(), t -> new ArrayList<>());
                                    if (!list.contains(d.id())) {
                                        list.add(d.id());
                                    }
                                }
                            });
        }
        index.put(hp.uuid(), built);
        return built;
    }

    /**
     * Definitions and rows of quests in progress (ORPHANED ones whose definition disappeared are
     * excluded).
     */
    List<Map.Entry<QuestDef, QuestEntry>> open(HarborPlayer hp) {
        List<Map.Entry<QuestDef, QuestEntry>> result = new ArrayList<>();
        for (QuestEntry e : hp.get(QuestEngine.COMPONENT).entries().values()) {
            if (e.state() == QuestState.ACTIVE || e.state() == QuestState.READY) {
                engine.def(e.quest())
                        .filter(d -> engine.inCurrentCycle(d, e))
                        .ifPresent(d -> result.add(Map.entry(d, e)));
            }
        }
        result.sort(Comparator.comparing(x -> x.getKey().id().id()));
        return result;
    }

    /**
     * Start of the cooldown before the same cycle can be taken again after abandoning (proposed
     * value 10 minutes, in memory).
     */
    void startAbandonCooldown(UUID uuid, QuestId quest, String cycle) {
        int minutes = engine.balance().integer("quest.abandon_cooldown_minutes", 10);
        abandonCooldown.put(
                uuid + "|" + quest + "|" + cycle, Instant.now().plus(Duration.ofMinutes(minutes)));
    }

    /**
     * Cooldown before re-accepting the same cycle after abandoning (proposed value 10 minutes, in
     * memory).
     */
    Optional<Instant> abandonCooldown(UUID uuid, QuestDef def) {
        String key = uuid + "|" + def.id() + "|" + engine.cycleOf(def);
        Instant until = abandonCooldown.get(key);
        if (until == null) {
            return Optional.empty();
        }
        if (Instant.now().isAfter(until)) {
            abandonCooldown.remove(key);
            return Optional.empty();
        }
        return Optional.of(until);
    }
}
