package wiki.creeper.harbor.quest.service;

import java.util.Comparator;
import java.util.Optional;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;

/** Offer guidance without accepting a quest, changing the tracked quest, or skipping a gate. */
public final class Lessons {
    static final String PREFIX = "quest/region/lesson_";

    private Lessons() {}

    public static boolean isLesson(QuestDef d) {
        return d.id().id().path().startsWith(PREFIX);
    }

    private static int priority(QuestDef d) {
        if (d.main()) return 0;
        if (d.type() == QuestType.JOB) return 1;
        if (d.lobby()) return 2;
        if (isLesson(d)) return 3;
        return 4;
    }

    // The first digit of lesson_<chapter>_<order> identifies the voyage.
    public static final Comparator<QuestDef> ORDER =
            Comparator.comparingInt(Lessons::priority)
                    .thenComparingInt(
                            d ->
                                    isLesson(d) && d.id().id().path().length() > PREFIX.length()
                                            ? -Character.digit(
                                                    d.id().id().path().charAt(PREFIX.length()), 10)
                                            : 0)
                    .thenComparing(d -> d.id().id());

    public record Hint(String title, String reason, QuestDef quest) {}

    public static Optional<Hint> next(QuestEngine engine, Player player) {
        if (engine.isViewOnly()) return Optional.empty();
        HarborPlayer hp = engine.api.players().get(player);
        var data = hp.get(QuestEngine.COMPONENT);
        QuestDef gate = null;
        QuestDef offer = null;
        for (QuestDef d : engine.defs()) {
            if (d.main()) {
                var state = engine.avail(hp, d).state();
                if (state.open() || state == QuestState.AVAILABLE) return Optional.empty();
                if (state == QuestState.LOCKED
                        && !data.pastInsertion(d)
                        && !d.requires().quests().isEmpty()
                        && d.requires().quests().stream()
                                .allMatch(q -> engine.isCompleted(hp.uuid(), q))) {
                    gate = d;
                }
                continue;
            }
            if (!isLesson(d)
                    || d.startNpc() == null
                    || !engine.runsHere(d)
                    || engine.avail(hp, d).state() != QuestState.AVAILABLE
                    || (offer != null && ORDER.compare(offer, d) <= 0)) continue;
            var loc = engine.deps.npcs().location(d.startNpc()).orElse(null);
            if (loc != null && player.getWorld().equals(loc.getWorld())) offer = d;
        }
        if (gate == null || offer == null || offer.startNpc() == null) return Optional.empty();
        String why;
        int level = gate.requires().level();
        if (level > hp.level()) {
            why =
                    "‘"
                            + gate.name()
                            + "’까지 "
                            + (level - hp.level())
                            + "레벨 남았어요. (목표 Lv."
                            + level
                            + ")";
        } else if (gate.requires().jobTier() > hp.jobTier().level()) {
            why = gate.requires().jobTier() + "차 전직이 필요해요. /전직에서 시험을 확인하세요.";
        } else if (engine.avail(hp, gate).lockedWeek() > 0) {
            why = "‘" + gate.name() + "’은 " + engine.avail(hp, gate).lockedWeek() + "주차부터 열려요.";
        } else return Optional.empty();
        String name = QuestEngine.plain(engine.deps.npcs().displayName(player, offer.startNpc()));
        return Optional.of(new Hint(name + " · " + offer.name(), why, offer));
    }

    static void suggest(QuestEngine engine, Player player) {
        next(engine, player)
                .ifPresent(
                        h ->
                                player.sendMessage(
                                        net.kyori.adventure.text.Component.text(
                                                        h.reason() + " ",
                                                        net.kyori.adventure.text.format
                                                                .NamedTextColor.YELLOW)
                                                .append(
                                                        net.kyori.adventure.text.Component.text(
                                                                        "추천 의뢰  " + h.title()
                                                                                + "  [/오늘]",
                                                                        net.kyori.adventure.text
                                                                                .format
                                                                                .NamedTextColor
                                                                                .AQUA)
                                                                .clickEvent(
                                                                        net.kyori.adventure.text
                                                                                .event.ClickEvent
                                                                                .runCommand(
                                                                                        "/오늘")))));
    }
}
