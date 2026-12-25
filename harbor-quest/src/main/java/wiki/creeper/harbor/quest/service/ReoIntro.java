package wiki.creeper.harbor.quest.service;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.StarterTools;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;

/** Lobby-only onboarding. Permanent milestones outlive the seasonal region quest rows. */
final class ReoIntro {
    static final NpcId REO = NpcId.parse("npc/reo");
    private static final QuestId MEET = QuestId.parse("quest/region/reo_meet");
    private static final QuestId WEAR = QuestId.parse("quest/region/reo_wear");
    private static final QuestId TOOLS = QuestId.parse("quest/region/reo_tools");
    private static final ItemId ROD = StarterTools.ROD;
    private static final ItemId NET = StarterTools.NET;
    private static final String DIRECT_NET = "tutorial/direct_bugnet";
    private static final String START = "tutorial/reo_started";
    private static final String DONE = "tutorial/reo_supplied";
    private final QuestEngine engine;

    ReoIntro(QuestEngine engine) {
        this.engine = engine;
    }

    static boolean includes(QuestId id) {
        return id.equals(MEET) || id.equals(WEAR) || id.equals(TOOLS);
    }

    static boolean needsDirectNet(boolean playedHere, boolean supplied, boolean alreadyGranted) {
        return !playedHere && !supplied && !alreadyGranted;
    }

    /** Replaces the unconditional CMI first-join grant. A mailed kit also counts as supplied. */
    static void onMainArrival(QuestEngine engine, Player player) {
        if (engine.api.infra().role() != ServerRole.MAIN
                || !engine.tracker().worldId(player.getWorld()).equals("harbor_main")) return;
        UUID id = player.getUniqueId();
        var flags = engine.api.flags();
        if (!needsDirectNet(
                player.hasPlayedBefore(),
                flags.hasPlayer(id, DONE),
                flags.hasPlayer(id, DIRECT_NET))) return;
        if (StarterTools.owned(engine.api, player).contains(NET)) return;
        engine.snapshot()
                .get(ItemDef.TYPE, NET.id())
                .ifPresent(
                        def -> {
                            engine.payer()
                                    .delivery()
                                    .deliverItem(
                                            player,
                                            engine.api.items().create(def, 1),
                                            "tutorial:direct_bugnet");
                            var _ = flags.setPlayer(id, FlagService.Scope.PERM, DIRECT_NET);
                            engine.api.players().saveSoon(id);
                        });
    }

    static boolean skipStarter(QuestEngine engine, Player player, QuestId quest, ItemId item) {
        if (!quest.equals(TOOLS) && !quest.equals(FirstVoyage.DRIFT)) return false;
        if (StarterTools.owned(engine.api, player).contains(item)) return true;
        UUID id = player.getUniqueId();
        if (item.equals(NET) && quest.equals(TOOLS))
            return engine.api.flags().hasPlayer(id, DIRECT_NET);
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
                && engine.tracker().guides.autoTrack(id, quest, engine.data(id).tracked())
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
        TutorialStep next = stage == TutorialStep.MEET ? TutorialStep.WEAR : TutorialStep.DEPART;
        VoyageGuides.Guide guide = engine.tracker().guides.get(hp.uuid());
        // Reward flags can advance the HUD before turnIn finishes. Let Reo introduce the next step.
        if (guide != null) guide.dialogPrompt(next);
        var _ =
                engine.turnIn(p, quest)
                        .thenAcceptAsync(
                                ok -> {
                                    if (!ok
                                            || !p.isOnline()
                                            || engine.api.players().frozen(hp.uuid())) return;
                                    var title = engine.deps.npcs().displayName(p, REO);
                                    var messages = engine.api.messages();
                                    var body =
                                            definition.get().description().stream()
                                                    .map(
                                                            line ->
                                                                    messages.get(
                                                                            "quest.dialog.description",
                                                                            Placeholder.component(
                                                                                    "text",
                                                                                    ClickHints
                                                                                            .decorate(
                                                                                                    net
                                                                                                            .kyori
                                                                                                            .adventure
                                                                                                            .text
                                                                                                            .Component
                                                                                                            .text(
                                                                                                                    line)))))
                                                    .toList();
                                    boolean guided =
                                            engine.tracker().guides.covers(hp.uuid(), quest);
                                    List<SpeechChoice> choices =
                                            guided
                                                    ? List.of(
                                                            SpeechChoice.of(
                                                                    messages.get(
                                                                            "voyage.action."
                                                                                    + next.key())))
                                                    : List.of();
                                    engine.deps
                                            .dialogs()
                                            .present(
                                                    p,
                                                    REO,
                                                    new Speech(null, title, body, choices),
                                                    choice -> {
                                                        if (!guided || choice != 0) return;
                                                        if (!p.isOnline()
                                                                || engine.api
                                                                        .players()
                                                                        .frozen(hp.uuid())
                                                                || step(engine, hp.uuid()) != next)
                                                            return;
                                                        if (next == TutorialStep.WEAR)
                                                            p.performCommand("보관함");
                                                        else
                                                            engine.api
                                                                    .proxy()
                                                                    .requestDepart(hp.uuid());
                                                    });
                                },
                                engine.tasks.main());
        return true;
    }
}
