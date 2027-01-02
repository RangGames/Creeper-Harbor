package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.QuestId;

/** Per-connection presentation state. Quest progress and tracking are independent of this map. */
final class VoyageGuides {
    private final Map<UUID, Guide> sessions = new HashMap<>();

    private Predicate<UUID> encounter = id -> false;

    void encounterCheck(Predicate<UUID> check) {
        encounter = check;
    }

    boolean fighting(UUID id) {
        return encounter.test(id);
    }

    static final class Guide {
        boolean waiting;
        @Nullable BossBar bar;
        TutorialStep.@Nullable Display last;
        private final java.util.EnumSet<TutorialStep> prompted =
                java.util.EnumSet.noneOf(TutorialStep.class);
        boolean manual;
        private boolean attempted;
        private boolean interrupted;

        void resetIntro() {
            attempted = false;
            interrupted = false;
        }

        boolean beginIntro(boolean ready, boolean busy) {
            if (attempted || !ready || busy) return false;
            attempted = true;
            return true;
        }

        void interruptIntro() {
            attempted = true;
            interrupted = true;
        }

        TutorialStep.Display display(TutorialStep.Display current) {
            return interrupted ? current.interrupted() : current;
        }

        @Nullable Location marker;
        private @Nullable Component hint;
        private long nextRefresh;

        boolean needsHint(Component current, long now) {
            return !current.equals(hint) || now >= nextRefresh;
        }

        void sentHint(Component current, long expires) {
            hint = current;
            nextRefresh = expires;
        }

        void clearHint() {
            hint = null;
        }

        void dialogPrompt(TutorialStep step) {
            prompted.add(step);
        }

        boolean shouldPrompt(TutorialStep step) {
            return switch (step) {
                case WAIT, BITE, REEL, DONE -> false;
                default -> prompted.add(step);
            };
        }
    }

    boolean covers(UUID id, QuestId quest) {
        return sessions.containsKey(id)
                && (FirstVoyage.DRIFT.equals(quest) || ReoIntro.includes(quest));
    }

    // A manual tracking request needs feedback even if the tutorial already owns the HUD.
    boolean announceTracking(UUID id, QuestId quest, boolean automatic) {
        return !automatic || !covers(id, quest);
    }

    boolean autoTrack(UUID id, QuestId quest, @Nullable QuestId current) {
        return current == null || !covers(id, quest) || covers(id, current);
    }

    Guide start(UUID id, boolean waiting) {
        Guide guide = sessions.computeIfAbsent(id, ignored -> new Guide());
        guide.waiting = waiting;
        return guide;
    }

    @Nullable Guide get(UUID id) {
        return sessions.get(id);
    }

    List<UUID> players() {
        return List.copyOf(sessions.keySet());
    }

    @Nullable Guide remove(UUID id) {
        return sessions.remove(id);
    }

    void clear() {
        sessions.clear();
    }
}
