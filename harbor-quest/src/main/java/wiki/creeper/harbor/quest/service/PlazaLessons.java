package wiki.creeper.harbor.quest.service;

import java.util.Map;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.content.Objective;

/** Lobby counter interactions only. No Shop dependency or translated inventory titles. */
final class PlazaLessons {
    static final Map<NpcId, QuestId> COUNTERS =
            Map.of(
                    NpcId.parse("npc/plaza_naru"), QuestId.parse("quest/region/plaza_naru"),
                    NpcId.parse("npc/plaza_lua"), QuestId.parse("quest/region/plaza_lua"),
                    NpcId.parse("npc/plaza_mone"), QuestId.parse("quest/region/plaza_mone"),
                    NpcId.parse("npc/plaza_ian"), QuestId.parse("quest/region/plaza_ian"));

    private PlazaLessons() {}

    static boolean matches(Objective objective, boolean paged, int slots) {
        // The wardrobe grows with the number of owned categories.
        return switch (objective.key()) {
            case "furniture", "pearl" -> paged && slots == 54;
            case "wardrobe" -> !paged && slots >= 18 && slots <= 54;
            case "pass" -> !paged && slots == 45;
            default -> false;
        };
    }
}
