package wiki.creeper.harbor.quest.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.quest.api.event.QuestCompletedEvent;
import wiki.creeper.harbor.quest.content.AchievementDef;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.Target;
import wiki.creeper.harbor.quest.data.AchievementData;
import wiki.creeper.harbor.quest.data.AchievementRepository;
import wiki.creeper.harbor.quest.logic.Matchers;

/**
 * Server achievements (achievements.yml, proposed). Each achievement reuses the quest objective
 * notation and is fed from the same objective stream as quests ({@link QuestEngine#progress}), so
 * every objective type a quest understands also works here. Progress is permanent and kept in
 * quest_achievement through the player component, so it follows the player across servers.
 *
 * <p>The vanilla advancement screen shows them: the tab roots and every achievement are loaded in
 * memory once after startup ({@link AdvancementJson}), and on join the player's achieved ones are
 * awarded again before the first advancement packet, which the client applies without toasts.
 * Achieving one at runtime awards it (toast) and sends a chat line; a challenge is also announced
 * to the server. Advancements are loaded at startup only, so new achievements need a restart to
 * show in the screen (they still count and announce in chat). Main thread only.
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
        this.json = new AdvancementJson(engine.log);
    }

    private AchievementDef def() {
        var snapshot = engine.snapshot();
        if (!snapshot.typeNames().contains(AchievementDef.TYPE.name())) {
            return new AchievementDef(List.of(), List.of());
        }
        return snapshot.single(AchievementDef.TYPE);
    }

    // ------------------------------------------------------------------ Advancements

    /** Called once on the first tick after startup (no player is online yet). */
    public void register() {
        AchievementDef def = def();
        int count = 0;
        for (AchievementDef.Tab tab : def.tabs()) {
            String path = AdvancementJson.rootPath(tab.id());
            if (json.load(path, json.root(tab))) {
                loaded.add(path);
            }
        }
        for (Achievement a : def.achievements()) {
            String path = AdvancementJson.path(a.id());
            String parent =
                    a.parent() != null
                            ? AdvancementJson.path(a.parent())
                            : AdvancementJson.rootPath(a.tab());
            if (loaded.contains(parent) && json.load(path, json.child(a, parent))) {
                loaded.add(path);
                count++;
            }
        }
        engine.log.info("업적 {}개를 도전과제 화면에 등록했습니다", count);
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
        AchievementData data = found.get().get(COMPONENT);
        AchievementDef def = def();
        for (AchievementDef.Tab tab : def.tabs()) {
            award(player, AdvancementJson.rootPath(tab.id()));
        }
        for (Achievement a : def.achievements()) {
            if (data.isDone(a.id())) {
                award(player, AdvancementJson.path(a.id()));
            }
        }
        refreshGauges(player);
    }

    // ------------------------------------------------------------------ Progress

    /** Whether any achievement listens to this objective type. */
    public boolean wants(String type) {
        return def().byType().containsKey(type);
    }

    /** Same call as quest objective progress (QuestEngine.progress). */
    public void progress(
            Player player, String type, Predicate<Objective> match, int amount, boolean gauge) {
        List<Achievement> list = def().byType().get(type);
        if (list == null || list.isEmpty()) {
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
            if (gauge) {
                if (amount >= o.count()) {
                    complete(player, hp, a, o.count());
                }
                continue;
            }
            int value = (int) Math.min(Integer.MAX_VALUE, (long) data.count(a.id()) + amount);
            if (value >= o.count()) {
                complete(player, hp, a, o.count());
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
        for (Achievement a : def().achievements()) {
            if (hp.get(COMPONENT).isDone(a.id())) {
                continue;
            }
            int value = gaugeValue(hp, a.objective());
            if (value >= 0 && value >= a.objective().count()) {
                complete(player, hp, a, a.objective().count());
            }
        }
    }

    /** Current value of a gauge objective (-1 if not a gauge). */
    private int gaugeValue(HarborPlayer hp, Objective o) {
        UUID uuid = hp.uuid();
        return switch (o.type()) {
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
        progress(player, "quest", o -> Matchers.matchesId(o, quest), 1, false);
        if (QuestEngine.boardKind(event.type()).isPresent()) {
            progress(player, "board", o -> true, 1, false);
        }
    }

    private void complete(Player player, HarborPlayer hp, Achievement a, int value) {
        UUID uuid = hp.uuid();
        String id = a.id();
        hp.set(COMPONENT, hp.get(COMPONENT).withDone(id, value));
        // drop a pending progress write so it never lands after the done row
        engine.api.writeBehind().enqueue(queueKey(uuid, id), c -> {});
        CompletableFuture<Void> saved =
                engine.api
                        .database()
                        .asyncVoid(c -> AchievementRepository.saveDone(c, uuid, id, value));
        var _ =
                saved.exceptionally(
                        e -> {
                            engine.log.warn("업적 저장 실패 {} {}: {}", uuid, id, String.valueOf(e));
                            return null;
                        });
        award(player, AdvancementJson.path(id));
        Component title = MiniMessage.miniMessage().deserialize(a.title());
        Component description = MiniMessage.miniMessage().deserialize(a.description());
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
        Optional<Achievement> a = def().achievement(id);
        Optional<HarborPlayer> hp = engine.api.players().get(player.getUniqueId());
        if (a.isEmpty() || hp.isEmpty() || hp.get().get(COMPONENT).isDone(id)) {
            return false;
        }
        complete(player, hp.get(), a.get(), a.get().objective().count());
        return true;
    }

    /** Admin: removes one achievement and its progress. */
    public boolean revoke(Player player, String id) {
        Optional<HarborPlayer> found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty() || def().achievement(id).isEmpty()) {
            return false;
        }
        HarborPlayer hp = found.get();
        UUID uuid = hp.uuid();
        hp.set(COMPONENT, hp.get(COMPONENT).without(id));
        engine.api.writeBehind().enqueue(queueKey(uuid, id), c -> {});
        var _ = engine.api.database().asyncVoid(c -> AchievementRepository.delete(c, uuid, id));
        unaward(player, AdvancementJson.path(id));
        return true;
    }

    /** Achieved count and total (for the admin info line). */
    public Map.Entry<Integer, Integer> summary(Player player) {
        int total = def().achievements().size();
        int done =
                engine.api
                        .players()
                        .get(player.getUniqueId())
                        .map(hp -> hp.get(COMPONENT).done().size())
                        .orElse(0);
        return Map.entry(done, total);
    }

    public List<String> ids() {
        return def().achievements().stream().map(Achievement::id).toList();
    }

    static String queueKey(UUID uuid, String id) {
        return "player:" + uuid + ":achievement:" + id;
    }
}
