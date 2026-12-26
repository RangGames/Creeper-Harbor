package wiki.creeper.harbor.quest.content;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.common.content.ContentCheck;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.QuestId;

/**
 * Quest content types and checks. Uses no server API, so harbor-tools (CI) checks with the same
 * code.
 */
public final class QuestContent {

    public static final List<ContentType<?>> TYPES =
            List.of(
                    QuestDef.TYPE,
                    TaleBranch.TYPE,
                    BoardRules.TYPE,
                    ChronicleDef.TYPE,
                    AchievementDef.TYPE,
                    ProgressRules.TYPE,
                    StoryFxRules.TYPE);

    private QuestContent() {}

    /**
     * Registers the types and the checks that need no server API (harbor-tools). Only the built-in
     * objective types are known.
     */
    public static void register(ContentLoader loader) {
        TYPES.forEach(loader::register);
        loader.addCheck(QuestDef.TYPE, QUEST_CHECK);
        loader.addCheck(TaleBranch.TYPE, TaleBranch.CHECK);
        loader.addCheck(QuestDef.TYPE, objectiveTypes(Objective.BUILTIN));
        loader.addCheck(ChronicleDef.TYPE, CHRONICLE_CHECK);
        loader.addCheck(AchievementDef.TYPE, achievementCheck(Objective.BUILTIN));
        loader.addCheck(ProgressRules.TYPE, PROGRESS_CHECK);
    }

    /**
     * The climax counts clears of {@code climax.chapter}, so that chapter must be in the chronicle
     * with a final quest that exists; otherwise the climax can never open.
     */
    public static final ContentCheck<ProgressRules> PROGRESS_CHECK =
            (rules, check) -> {
                ContentSnapshot snapshot = check.snapshot();
                if (!snapshot.typeNames().contains(ChronicleDef.TYPE.name())) {
                    return;
                }
                ChronicleDef chronicle = snapshot.single(ChronicleDef.TYPE);
                if (chronicle.chapters().isEmpty()) {
                    return; // no story content at all (test fixtures, tools without chronicle)
                }
                var chapter = chronicle.chapter(rules.chapter());
                if (chapter.isEmpty()) {
                    check.error(
                            "progress.yml climax.chapter "
                                    + rules.chapter()
                                    + "장이 chronicle.yml chapters에 없습니다 (클라이맥스가 열리지 않습니다)");
                    return;
                }
                HarborId fin = chapter.get().finalQuest().id();
                if (snapshot.get(QuestDef.TYPE, fin).isEmpty()) {
                    check.error("클라이맥스 장의 final 퀘스트가 없습니다: " + fin);
                }
            };

    /**
     * Checks one quest (docs 20 6.6 content check): circular prerequisites, quality cap violations,
     * chronicle piece IDs, deliver/talk target NPCs, job_advance only on the job type.
     */
    public static final ContentCheck<QuestDef> QUEST_CHECK =
            (quest, check) -> {
                ContentSnapshot snapshot = check.snapshot();
                Map<HarborId, QuestDef> all = snapshot.all(QuestDef.TYPE);
                if (hasCycle(quest.id(), all)) {
                    check.error("선행 퀘스트(requires.quests)가 순환합니다: " + quest.id());
                }
                if (!quest.type().board()) {
                    int cap = qualityCap(snapshot, quest.requires().jobTier());
                    for (Objective o : quest.objectives()) {
                        var q = o.qualityMin();
                        if (q != null && q.stars() > cap) {
                            check.error(
                                    "목표 "
                                            + o.key()
                                            + "의 quality_min ★"
                                            + q.stars()
                                            + "가 직업 "
                                            + quest.requires().jobTier()
                                            + "차 품질 상한 ★"
                                            + cap
                                            + "를 넘습니다");
                        }
                    }
                }
                String piece = quest.rewards().chronicle();
                if (piece != null) {
                    boolean known =
                            snapshot.typeNames().contains(ChronicleDef.TYPE.name())
                                    && snapshot.single(ChronicleDef.TYPE).piece(piece).isPresent();
                    if (!known) {
                        check.error("rewards.chronicle 조각이 chronicle.yml에 없습니다: " + piece);
                    }
                }
                for (Objective o : quest.objectives()) {
                    boolean needsNpc = o.type().equals("deliver") || o.type().equals("talk");
                    boolean hasNpc =
                            o.npc() != null
                                    || o.target().isId("npc")
                                    || quest.turnInNpc().isPresent();
                    if (needsNpc && !hasNpc) {
                        check.error(
                                o.type() + " 목표 " + o.key() + "에 대상 NPC(npc·target·end_npc)가 없습니다");
                    }
                }
                if (quest.rewards().jobAdvance() != 0 && quest.type() != QuestType.JOB) {
                    check.error("rewards.job_advance는 type: job 퀘스트에만 쓸 수 있습니다");
                }
                if (quest.type() == QuestType.JOB
                        && quest.rewards().jobAdvance() != 0
                        && quest.turnInNpc().isEmpty()) {
                    check.error("전직 퀘스트는 보고 NPC(end_npc)가 필요합니다");
                }
                if (quest.donateDelivered() && quest.type() != QuestType.COLLECT) {
                    check.error("donate_delivered는 수집 의뢰(type: collect)에만 쓸 수 있습니다");
                }
            };

    /**
     * Whether the objective type is registered (the ObjectiveTypeRegistry list on the server, the
     * built-in types in harbor-tools).
     */
    public static ContentCheck<QuestDef> objectiveTypes(Set<String> known) {
        Set<String> types = Set.copyOf(known);
        return (quest, check) -> {
            for (Objective o : quest.objectives()) {
                if (!LifeObjective.reachable(check.snapshot(), o)) {
                    check.error("목표 " + o.key() + "에 해당하는 제작법·납품 대상이 없습니다: " + o.target().raw());
                }
                if (!types.contains(o.type())) {
                    check.error("등록되지 않은 목표 유형입니다: " + o.type() + " (목표 " + o.key() + ")");
                }
            }
        };
    }

    /**
     * Achievements: the objective type is known (quest types + achievement-only types) and a quest
     * target names an existing quest.
     */
    public static ContentCheck<AchievementDef> achievementCheck(Set<String> known) {
        Set<String> types = Set.copyOf(known);
        return (def, check) -> {
            Map<HarborId, QuestDef> quests = check.snapshot().all(QuestDef.TYPE);
            boolean full =
                    quests.keySet().stream().anyMatch(k -> k.hasPrefix("quest/region/tale_"));
            if (def.tabs().size() > 26) check.error("업적 탭은 26개까지 표시할 수 있습니다");
            var groups = AchievementSets.groups(def);
            boolean lobby = quests.values().stream().anyMatch(QuestDef::lobby);
            for (AchievementDef.Achievement a : def.achievements()) {
                Objective o = a.objective();
                if (!LifeObjective.reachable(check.snapshot(), o)) {
                    check.error("업적 " + a.id() + "에 해당하는 제작법·납품 대상이 없습니다: " + o.target().raw());
                }
                if (!types.contains(o.type()) && !AchievementDef.EXTRA_TYPES.contains(o.type())) {
                    check.error("업적 " + a.id() + ": 등록되지 않은 목표 유형입니다: " + o.type());
                }
                String prefix =
                        switch (o.type()) {
                            case "species" -> "fish";
                            case "skill" -> "skill";
                            case "title" -> "title";
                            case "network_quest", "lobby_quest" -> "quest";
                            case "set" -> "set";
                            default -> "";
                        };
                if (!prefix.isEmpty() && !o.target().isId(prefix)) {
                    check.error("업적 " + a.id() + "의 대상은 " + prefix + "/ 형식이어야 합니다");
                }
                if (o.type().equals("set")
                        && groups.getOrDefault(a.id(), List.of()).size() != o.count()) {
                    check.error("업적 " + a.id() + "에 속하는 항목 수가 목표와 다릅니다");
                }
                // Only the gameplay server loads the regional story files.
                if ((o.type().equals("quest")
                                || (full && o.type().equals("network_quest"))
                                || (lobby && o.type().equals("lobby_quest")))
                        && o.target().kind() != Target.Kind.ANY) {
                    HarborId id = o.target().id();
                    if (id == null || !quests.containsKey(id)) {
                        check.error("업적 " + a.id() + ": 없는 퀘스트입니다: " + o.target().raw());
                    }
                }
            }
        };
    }

    /**
     * Whether a chapter's final is a main quest, and whether a piece's chapter is in the chapter
     * list.
     */
    public static final ContentCheck<ChronicleDef> CHRONICLE_CHECK =
            (chronicle, check) -> {
                Map<HarborId, QuestDef> quests = check.snapshot().all(QuestDef.TYPE);
                Set<Integer> chapters = new HashSet<>();
                for (ChronicleDef.Chapter c : chronicle.chapters()) {
                    if (!chapters.add(c.chapter())) {
                        check.error("장 번호가 중복됩니다: " + c.chapter());
                    }
                    QuestDef fin = quests.get(c.finalQuest().id());
                    if (fin != null && (!fin.main() || fin.chapter() != c.chapter())) {
                        check.error(
                                c.chapter()
                                        + "장의 final("
                                        + c.finalQuest()
                                        + ")은 같은 장의 메인 퀘스트여야 합니다");
                    }
                }
                for (ChronicleDef.Piece p : chronicle.pieces()) {
                    if (!chapters.contains(p.chapter())) {
                        check.error("조각 " + p.id() + "의 장 " + p.chapter() + "이 chapters에 없습니다");
                    }
                }
            };

    /**
     * Quality cap per job tier (balance.yml jobs.quality_cap, default tier 1 ★3 · tier 2 ★4 · tier
     * 3 ★5).
     */
    static int qualityCap(ContentSnapshot snapshot, int tier) {
        int fallback = Math.min(5, 2 + tier);
        if (!snapshot.typeNames().contains(Balance.TYPE.name())) {
            return fallback;
        }
        return snapshot.single(Balance.TYPE).integer("jobs.quality_cap." + tier, fallback);
    }

    static boolean hasCycle(QuestId start, Map<HarborId, QuestDef> all) {
        Map<HarborId, Integer> color = new HashMap<>();
        return visit(start.id(), all, color);
    }

    /**
     * DFS (0 unvisited, 1 visiting, 2 done). Meeting a node that is being visited means a cycle.
     */
    private static boolean visit(
            HarborId id, Map<HarborId, QuestDef> all, Map<HarborId, Integer> color) {
        int c = color.getOrDefault(id, 0);
        if (c == 1) {
            return true;
        }
        if (c == 2) {
            return false;
        }
        color.put(id, 1);
        QuestDef q = all.get(id);
        if (q != null) {
            for (QuestId next : q.requires().quests()) {
                if (visit(next.id(), all, color)) {
                    return true;
                }
            }
        }
        color.put(id, 2);
        return false;
    }
}
