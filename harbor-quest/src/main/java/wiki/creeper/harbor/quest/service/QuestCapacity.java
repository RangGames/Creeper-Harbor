package wiki.creeper.harbor.quest.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.content.Repeat;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.data.QuestEntry;

/** Index open rows once per player snapshot, not once per candidate in the quest book. */
final class QuestCapacity {
    private static final Set<QuestId> LOBBY = read("lobby");
    private static final Set<QuestId> PLAY = read("play");

    private static Set<QuestId> read(String role) {
        try (var in =
                Objects.requireNonNull(
                        QuestCapacity.class.getResourceAsStream("/region-" + role + ".txt"))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(QuestId::parse)
                    .collect(Collectors.toUnmodifiableSet());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private final Map<QuestType, Integer> once = new EnumMap<>(QuestType.class);
    private final Map<QuestType, List<Map.Entry<QuestDef, QuestEntry>>> recurring =
            new EnumMap<>(QuestType.class);

    QuestCapacity(
            QuestData data,
            Function<QuestId, Optional<QuestDef>> lookup,
            boolean lobby,
            boolean dock) {
        for (var row : data.entries().values()) {
            if (!row.state().open()) continue;
            var def = lookup.apply(row.quest()).orElse(null);
            if (def == null) {
                if (((lobby || dock) && PLAY.contains(row.quest()))
                        || (!lobby && LOBBY.contains(row.quest())))
                    once.merge(QuestType.REGION, 1, Integer::sum);
            } else if (def.repeat() == Repeat.NONE) {
                once.merge(def.type(), 1, Integer::sum);
            } else {
                recurring
                        .computeIfAbsent(def.type(), ignored -> new ArrayList<>())
                        .add(Map.entry(def, row));
            }
        }
    }

    int count(QuestType type, Function<QuestDef, String> cycle) {
        int total = once.getOrDefault(type, 0);
        for (var pair : recurring.getOrDefault(type, List.of())) {
            if (pair.getValue().current(cycle.apply(pair.getKey()))) total++;
        }
        return total;
    }

    static QuestEngine.Avail apply(QuestEngine.Avail state, int count, int limit) {
        return state.state() == QuestState.AVAILABLE && count >= limit
                ? new QuestEngine.Avail(QuestState.LOCKED, 0, true)
                : state;
    }
}
