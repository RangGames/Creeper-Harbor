package wiki.creeper.harbor.quest.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.event.CollectionRegisteredEvent;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.jobs.api.event.SkillAllocatedEvent;
import wiki.creeper.harbor.quest.api.event.QuestCompletedEvent;
import wiki.creeper.harbor.quest.content.AchievementDef;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.data.AchievementData;
import wiki.creeper.harbor.quest.data.AchievementRepository;
import wiki.creeper.harbor.quest.logic.Matchers;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.api.event.TitleGrantedEvent;

/**
 * Native advancements backed by the shared quest_achievement table. Resolves only objectives
 * affected by each action, and restores durable facts before the player's first advancement packet.
 * The trees are registered at startup. Content reloads replace the counter index, while changing
 * the native layout requires restarting the server. Main thread only.
 */
public final class AchievementManager implements Listener {

    public static final PlayerComponent<AchievementData> COMPONENT =
            new PlayerComponent<>(
                    "quest_achievement", AchievementRepository::load, (c, uuid, s, d) -> {});

    private static final String CRITERION = AdvancementJson.CRITERION;

    private final QuestEngine engine;
    private final AdvancementJson json;
    private final Set<String> loaded = new HashSet<>();

    public AchievementManager(QuestEngine engine) {
        this.engine = engine;
        this.json =
                new AdvancementJson(
                        engine.log,
                        model -> ItemModels.available(engine.snapshot(), model),
                        () -> QualityStars.enabled(engine.api));
    }

    private @Nullable ContentSnapshot indexed;
    private @Nullable AchievementIndex catalog;

    AchievementIndex index() {
        var snapshot = engine.snapshot();
        var current = catalog;
        if (current == null || indexed != snapshot) {
            current = AchievementIndex.from(snapshot);
            indexed = snapshot;
            catalog = current;
        }
        return current;
    }

    /** Called once before the initial advancement packet. */
    public void register() {
        var active = index();
        loaded.clear();
        loaded.addAll(json.register(active));
        long roots =
                active.def.tabs().stream()
                        .filter(t -> loaded.contains(AdvancementJson.rootPath(t.id())))
                        .count();
        engine.log.info(
                "업적 {}개를 도전과제 화면에 등록했습니다 (탭 {}개, 공개 어종 {}종)",
                loaded.size() - roots,
                roots,
                active.fish.size());
    }

    private @Nullable Advancement advancement(String path) {
        return loaded.contains(path)
                ? Bukkit.getAdvancement(new NamespacedKey(AdvancementJson.NAMESPACE, path))
                : null;
    }

    private void award(Player player, String path) {
        Advancement adv = advancement(path);
        if (adv == null) {
            return;
        }
        AdvancementProgress progress = player.getAdvancementProgress(adv);
        if (!progress.isDone()) {
            progress.awardCriteria(CRITERION);
        }
    }

    private void unaward(Player player, String path) {
        Advancement adv = advancement(path);
        if (adv != null) {
            player.getAdvancementProgress(adv).revokeCriteria(CRITERION);
        }
    }

    /**
     * Before the first advancement packet (sent on the player's first tick) the tab roots and the
     * achieved ones are awarded, so the client gets them in its reset packet without toasts.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        UUID uuid = hp.uuid();
        var active = index();
        var history = new AchievementHistory(active, hp.get(COMPONENT));
        history.restore(engine, hp, this);
        AchievementData data = history.finish();
        if (!data.equals(hp.get(COMPONENT))) hp.set(COMPONENT, data);
        var earned = history.earned();
        var counts = history.counts();
        if (!earned.isEmpty() || !counts.isEmpty()) {
            engine.api
                    .writeBehind()
                    .enqueue(
                            queueKey(uuid, "history:join"),
                            c -> {
                                if (!earned.isEmpty())
                                    AchievementRepository.saveDone(c, uuid, earned);
                                for (var item : counts.entrySet())
                                    AchievementRepository.saveProgress(
                                            c, uuid, item.getKey(), item.getValue());
                            });
            engine.api.players().saveSoon(uuid);
        }
        for (AchievementDef.Tab tab : active.def.tabs())
            award(player, AdvancementJson.rootPath(tab.id()));
        for (var id : data.done())
            if (active.byId.containsKey(id)) award(player, AdvancementJson.path(id));
    }

    // ------------------------------------------------------------------ Progress

    /** Whether any achievement listens to this objective type. */
    public boolean wants(String type) {
        return index().byType.containsKey(type);
    }

    /** Same call as quest objective progress (QuestEngine.progress). */
    public void progress(
            Player player, String type, Predicate<Objective> match, int amount, boolean gauge) {
        List<Achievement> list = type.equals("quest") ? index().questTotals : index().of(type);
        advance(player, list, match, amount, gauge);
    }

    private void advance(
            Player player,
            List<Achievement> list,
            Predicate<Objective> match,
            int amount,
            boolean gauge) {
        if (amount <= 0 || list.isEmpty()) {
            return;
        }
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        for (Achievement a : list) {
            AchievementData data = hp.get(COMPONENT);
            Objective o = a.objective();
            if (data.isDone(a.id()) || !match.test(o)) {
                continue;
            }
            int value =
                    gauge
                            ? amount
                            : (int) Math.min(Integer.MAX_VALUE, (long) data.count(a.id()) + amount);
            if (value <= data.count(a.id())) continue;
            if (value >= o.count()) {
                complete(player, hp, a, true);
            } else {
                hp.set(COMPONENT, data.withCount(a.id(), value));
                UUID uuid = hp.uuid();
                String id = a.id();
                engine.api
                        .writeBehind()
                        .enqueue(
                                queueKey(uuid, id),
                                c -> AchievementRepository.saveProgress(c, uuid, id, value));
            }
        }
    }

    /**
     * Gauge objectives (job level and tier, reputation, affinity, collection, flags) are read from
     * the current value: on join, level up, collection entry and flag change.
     */
    public void refreshGauges(Player player) {
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) {
            return;
        }
        HarborPlayer hp = found.get();
        for (Achievement a : index().gauges) {
            if (hp.get(COMPONENT).isDone(a.id())) {
                continue;
            }
            int value = gaugeValue(hp, a.objective());
            if (value >= 0 && value >= a.objective().count()) {
                complete(player, hp, a, true);
            }
        }
    }

    /** Current value of a gauge objective (-1 if not a gauge). */
    int gaugeValue(HarborPlayer hp, Objective o) {
        UUID uuid = hp.uuid();
        return switch (o.type()) {
            case "title" -> engine.deps.titles().has(uuid, TitleId.of(o.target().raw())) ? 1 : 0;
            case "job_level" -> hp.level();
            case "job_tier" -> hp.jobTier().level();
            case "reputation" -> engine.deps.reputation().tier(uuid);
            case "affinity" -> {
                HarborId target = o.target().id();
                NpcId npc = target != null && o.target().isId("npc") ? new NpcId(target) : o.npc();
                yield npc == null ? 0 : engine.deps.affinity().level(uuid, npc);
            }
            case "collection" -> {
                HarborId region = o.target().kind() == Target.Kind.REGION ? o.target().id() : null;
                double percent =
                        engine.deps
                                .collection()
                                .percent(
                                        uuid,
                                        o.scope().equals("total")
                                                ? CollectionScope.TOTAL
                                                : CollectionScope.SEASON,
                                        region == null ? null : new RegionId(region));
                yield (int) Math.floor(percent);
            }
            case "flag" -> {
                String flag = o.target().raw();
                boolean on =
                        o.server()
                                ? engine.api.flags().hasServer(flag)
                                : engine.api.flags().hasPlayer(uuid, flag);
                yield on ? o.count() : 0;
            }
            default -> -1;
        };
    }

    /** Quest completions feed the achievement-only types quest and board. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuest(QuestCompletedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player == null) {
            return;
        }
        HarborId quest = event.quest().id();
        record(event.player(), index().quests.get(quest));
        progress(player, "quest", o -> Matchers.matchesId(o, quest), 1, false);
        if (QuestEngine.boardKind(event.type()).isPresent()) {
            progress(player, "board", o -> true, 1, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegistered(CollectionRegisteredEvent event) {
        if (event.scope() == CollectionScope.TOTAL)
            record(event.player(), index().fish.get(event.fish().id()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAllocated(SkillAllocatedEvent event) {
        if (event.rank() > 0) record(event.player(), index().skills.get(event.node().id()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTitle(TitleGrantedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player != null)
            progress(player, "title", o -> Matchers.matchesId(o, event.title().id()), 1, false);
    }

    private void record(UUID uuid, @Nullable Achievement achievement) {
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && achievement != null)
            engine.api.players().get(uuid).ifPresent(hp -> complete(player, hp, achievement, true));
    }

    void activity(Player player, String target) {
        advance(player, index().activities.getOrDefault(target, List.of()), o -> true, 1, false);
    }

    private void complete(Player player, HarborPlayer hp, Achievement a, boolean announce) {
        UUID uuid = hp.uuid();
        String id = a.id();
        if (hp.get(COMPONENT).isDone(id)) return;
        int value = a.objective().count();
        hp.set(COMPONENT, hp.get(COMPONENT).withDone(id, value));
        // Coalesce with pending progress, and flush under the same player lock before a handoff.
        engine.api
                .writeBehind()
                .enqueue(
                        queueKey(uuid, id),
                        c -> AchievementRepository.saveDone(c, uuid, Map.of(id, value)));
        engine.api.players().saveSoon(uuid);
        award(player, AdvancementJson.path(id));
        for (var group : index().related.getOrDefault(id, List.of())) {
            if (index().distinct(group.id(), hp.get(COMPONENT).done()) >= group.objective().count())
                complete(player, hp, group, announce);
        }
        if (!announce || AdvancementJson.quiet(a)) return;
        Component title = MiniMessage.miniMessage().deserialize(a.title());
        Component description =
                QualityStars.decorate(
                        MiniMessage.miniMessage().deserialize(a.description()),
                        QualityStars.enabled(engine.api));
        engine.api
                .messages()
                .send(
                        player,
                        "quest.achievement.done",
                        Placeholder.component("title", title),
                        Placeholder.component("description", description));
        if (a.frame().equals("challenge")) {
            Component line =
                    engine.api
                            .messages()
                            .get(
                                    "quest.achievement.broadcast",
                                    Placeholder.unparsed("player", player.getName()),
                                    Placeholder.component("title", title));
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.equals(player)) {
                    other.sendMessage(line);
                }
            }
        }
    }

    // ------------------------------------------------------------------ Admin

    /** Admin: marks one achieved (no chat line for others, toast for the player). */
    public boolean grant(Player player, String id) {
        Optional<Achievement> a = Optional.ofNullable(index().byId.get(id));
        Optional<HarborPlayer> hp = engine.api.players().get(player.getUniqueId());
        if (a.isEmpty() || hp.isEmpty() || hp.get().get(COMPONENT).isDone(id)) {
            return false;
        }
        complete(player, hp.get(), a.get(), false);
        return true;
    }

    /** Admin: removes one achievement and its progress. */
    public boolean revoke(Player player, String id) {
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty() || !index().byId.containsKey(id)) {
            return false;
        }
        HarborPlayer hp = found.get();
        UUID uuid = hp.uuid();
        hp.set(COMPONENT, hp.get(COMPONENT).without(id));
        engine.api
                .writeBehind()
                .enqueue(queueKey(uuid, id), c -> AchievementRepository.delete(c, uuid, id));
        engine.api.players().saveSoon(uuid);
        unaward(player, AdvancementJson.path(id));
        for (var group : index().related.getOrDefault(id, List.of())) {
            if (hp.get(COMPONENT).isDone(group.id())
                    && index().distinct(group.id(), hp.get(COMPONENT).done())
                            < group.objective().count()) revoke(player, group.id());
        }
        return true;
    }

    /** Achieved count and total (for the admin info line). */
    public Map.Entry<Integer, Integer> summary(Player player) {
        int total = index().byId.size();
        int done =
                engine.api
                        .players()
                        .get(player.getUniqueId())
                        .map(
                                hp ->
                                        (int)
                                                hp.get(COMPONENT).done().stream()
                                                        .filter(index().byId::containsKey)
                                                        .count())
                        .orElse(0);
        return Map.entry(done, total);
    }

    public List<String> ids() {
        return List.copyOf(index().byId.keySet());
    }

    static String queueKey(UUID uuid, String id) {
        return "player:" + uuid + ":achievement:" + id;
    }
}
