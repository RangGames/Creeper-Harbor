package wiki.creeper.harbor.quest.logic;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.quest.content.QuestDef;

/** READY excludes delivery objectives, so a request with missing items must not consume a click. */
public final class NpcTurnIn {
    private NpcTurnIn() {}

    public static Optional<QuestDef> select(
            List<QuestDef> ready, NpcId npc, Predicate<QuestDef> deliverable) {
        return ready.stream()
                .filter(def -> def.turnInNpc().map(npc::equals).orElse(false))
                .sorted(Comparator.comparingInt(def -> def.main() ? 0 : def.type().board() ? 2 : 1))
                .filter(deliverable)
                .findFirst();
    }
}
