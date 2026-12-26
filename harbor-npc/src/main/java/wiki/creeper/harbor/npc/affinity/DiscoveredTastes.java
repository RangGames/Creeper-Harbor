package wiki.creeper.harbor.npc.affinity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.npc.api.GiftReaction;

/** A public-facing row contains no undiscovered IDs or labels. */
record DiscoveredTastes(List<String> names, int unknown) {
    DiscoveredTastes {
        names = List.copyOf(names);
    }

    static DiscoveredTastes of(
            Map<HarborId, Integer> tastes,
            GiftReaction group,
            IntFunction<GiftReaction> reaction,
            Predicate<HarborId> known,
            Function<HarborId, String> label) {
        List<String> names = new ArrayList<>();
        int hidden = 0;
        for (var id : tastes.keySet().stream().sorted().toList()) {
            if (reaction.apply(java.util.Objects.requireNonNull(tastes.get(id))) != group) continue;
            if (known.test(id)) names.add(label.apply(id));
            else hidden++;
        }
        return new DiscoveredTastes(names, hidden);
    }

    String text(String empty, String mystery, String separator) {
        if (names.isEmpty()) return empty;
        List<String> visible = new ArrayList<>(names);
        for (int i = 0; i < unknown; i++) visible.add(mystery);
        return String.join(separator, visible);
    }
}
