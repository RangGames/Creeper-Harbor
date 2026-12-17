package wiki.creeper.harbor.quest.service;

import java.util.UUID;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;

/** Lobby-only onboarding. Permanent milestones outlive the seasonal region quest rows. */
final class ReoIntro {
    static final NpcId REO = NpcId.parse("npc/reo");
    private static final QuestId MEET = QuestId.parse("quest/region/reo_meet");
    private static final QuestId WEAR = QuestId.parse("quest/region/reo_wear");
    private static final QuestId TOOLS = QuestId.parse("quest/region/reo_tools");
    private static final ItemId ROD = ItemId.parse("item/rod/apprentice_bamboo");
    private static final String START = "tutorial/reo_started";
    private static final String DONE = "tutorial/reo_supplied";
    private final QuestEngine engine;

    ReoIntro(QuestEngine engine) {
        this.engine = engine;
    }

    static boolean includes(QuestId id) {
        return id.equals(MEET) || id.equals(WEAR) || id.equals(TOOLS);
    }

    static boolean skipRod(QuestEngine engine, UUID id, QuestId quest, ItemId item) {
        if (!item.equals(ROD)) return false;
        if (quest.equals(FirstVoyage.DRIFT)) return engine.api.flags().hasPlayer(id, DONE);
        return quest.equals(TOOLS) && engine.isCompleted(id, FirstVoyage.DRIFT);
    }

    static boolean enroll(QuestEngine engine, Player player, HarborPlayer hp) {
        UUID id = hp.uuid();
        var flags = engine.api.flags();
        if (flags.hasPlayer(id, DONE) || engine.def(MEET).isEmpty()) return false;
        if (flags.hasPlayer(id, START)) return true;
        if (player.hasPlayedBefore()
                || flags.hasPlayer(id, "help/welcomed")
                || engine.isCompleted(id, FirstVoyage.DRIFT)
                || hp.playtime().toSeconds()
                        >= engine.balance().integer("quest.tutorial.new_seconds", 600))
            return false;
        var _ =
                flags.setPlayer(id, FlagService.Scope.PERM, START)
                        .exceptionally(
                                error -> {
                                    engine.log.warn("Could not enroll {}", id, error);
                                    return null;
                                });
        return true;
    }

    static TutorialStep step(QuestEngine engine, UUID id) {
        var flags = engine.api.flags();
        return TutorialStep.lobby(
                flags.hasPlayer(id, START),
                flags.hasPlayer(id, "tutorial/reo_met"),
                flags.hasPlayer(id, "tutorial/reo_dressed"),
                flags.hasPlayer(id, DONE));
    }

    void queue(Player p) {
        var _ = engine.tasks.later(1, () -> advance(p, 0));
    }

    private void advance(Player p, int retry) {
        UUID id = p.getUniqueId();
        if (!p.isOnline()
                || engine.api.players().get(id).isEmpty()
                || engine.api.players().frozen(id)) return;
        QuestId quest =
                switch (step(engine, id)) {
                    case MEET -> MEET;
                    case WEAR -> WEAR;
                    case TOOLS -> TOOLS;
                    default -> null;
                };
        if (quest == null) return;
        if (engine.isBusy(id)) {
            if (retry < 5) {
                var _ = engine.tasks.later(10, () -> advance(p, retry + 1));
            }
            return;
        }
        engine.invalidate(id);
        QuestState state = engine.state(id, quest);
        if (state == QuestState.AVAILABLE) {
            var _ = engine.accept(p, quest);
        } else if (state == QuestState.READY
                && WEAR.equals(quest)
                && !engine.payer().completing(id, quest)) {
            var _ = engine.turnIn(p, quest);
        } else if (state == QuestState.ACTIVE
                && engine.tracked(id).filter(quest::equals).isEmpty()) {
            engine.track(p, quest);
        }
    }

    boolean interact(NpcInteractEvent event, HarborPlayer hp) {
        if (!REO.equals(event.npc())) return false;
        Player p = event.player();
        var stage = step(engine, hp.uuid());
        if (stage != TutorialStep.MEET && stage != TutorialStep.TOOLS) return false;
        QuestId quest = stage == TutorialStep.MEET ? MEET : TOOLS;
        var definition = engine.def(quest).filter(QuestDef::lobby);
        if (definition.isEmpty()) return false;
        event.setCancelled(true);
        if (engine.isBusy(hp.uuid()) || engine.payer().completing(hp.uuid(), quest)) return true;
        engine.progressWith(
                p,
                "talk",
                (def, o) ->
                        def.id().equals(quest)
                                && o.node() == null
                                && QuestEngine.npcOf(def, o).filter(REO::equals).isPresent(),
                1,
                false);
        if (engine.state(hp.uuid(), quest) != QuestState.READY) {
            queue(p);
            return true;
        }
        var _ =
                engine.turnIn(p, quest)
                        .thenAcceptAsync(
                                ok -> {
                                    if (!ok
                                            || !p.isOnline()
                                            || engine.api.players().frozen(hp.uuid())) return;
                                    engine.api
                                            .dialogs()
                                            .notice(
                                                    p,
                                                    engine.deps.npcs().displayName(p, REO),
                                                    definition.get().description().stream()
                                                            .map(
                                                                    line ->
                                                                            engine.api
                                                                                    .messages()
                                                                                    .get(
                                                                                            "quest.dialog.description",
                                                                                            net
                                                                                                    .kyori
                                                                                                    .adventure
                                                                                                    .text
                                                                                                    .minimessage
                                                                                                    .tag
                                                                                                    .resolver
                                                                                                    .Placeholder
                                                                                                    .unparsed(
                                                                                                            "text",
                                                                                                            line)))
                                                            .toList());
                                },
                                engine.tasks.main());
        return true;
    }
}
