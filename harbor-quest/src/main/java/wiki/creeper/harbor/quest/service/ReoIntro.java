package wiki.creeper.harbor.quest.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private final Map<UUID, Instant> greetings = new HashMap<>();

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
                || FirstVoyage.dock(engine)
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

    // Opening the book or equipping via /보관함 can bypass the speech choice. Retire only
    // the introductory exchange, leaving other quest offers and ordinary NPC dialog untouched.
    void closeGreeting(Player p) {
        Instant started = greetings.remove(p.getUniqueId());
        if (started == null) return;
        var dialogs = engine.deps.dialogs();
        var session = dialogs.session(p).orElse(null);
        if (session != null && REO.equals(session.npc()) && started.equals(session.openedAt()))
            dialogs.close(p);
    }

    void forget(UUID id) {
        greetings.remove(id);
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
        if (engine.isBusy(hp.uuid()) || engine.payer().completing(hp.uuid(), quest)) {
            engine.api.messages().send(p, "quest.error.busy");
            return true;
        }
        // A very fast first click can beat next-tick enrollment. Keep the original interaction,
        // but never finish it after a move, disconnect, content change, or a second turn-in.
        var availability = engine.avail(hp, definition.get());
        if (availability.atLimit()) {
            engine.explainLocked(p, definition.get(), availability);
            return true;
        }
        if (availability.state() == QuestState.AVAILABLE) {
            var _ =
                    engine.accept(p, quest)
                            .thenAcceptAsync(
                                    ok -> {
                                        if (!ok
                                                || !p.isOnline()
                                                || p.isDead()
                                                || engine.api.players().frozen(hp.uuid())
                                                || engine.api
                                                        .players()
                                                        .get(hp.uuid())
                                                        .filter(hp::equals)
                                                        .isEmpty()
                                                || step(engine, hp.uuid()) != stage
                                                || !definition.equals(engine.def(quest))) return;
                                        if (!engine.deps
                                                .npcs()
                                                .isNear(
                                                        p,
                                                        REO,
                                                        engine.balance()
                                                                .number(
                                                                        "npc.dialog.option_distance",
                                                                        6))) return;
                                        greet(p, hp, stage, definition.get());
                                    },
                                    engine.tasks.main());
        } else greet(p, hp, stage, definition.get());
        return true;
    }

    private void greet(Player p, HarborPlayer hp, TutorialStep stage, QuestDef def) {
        QuestId quest = def.id();
        if (engine.isBusy(hp.uuid()) || engine.payer().completing(hp.uuid(), quest)) return;
        engine.progressWith(
                p,
                "talk",
                (candidate, o) ->
                        candidate.id().equals(quest)
                                && o.node() == null
                                && QuestEngine.npcOf(candidate, o).filter(REO::equals).isPresent(),
                1,
                false);
        if (engine.state(hp.uuid(), quest) != QuestState.READY) {
            queue(p);
            return;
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
                                            def.description().stream()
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
                                    engine.deps
                                            .dialogs()
                                            .session(p)
                                            .filter(session -> REO.equals(session.npc()))
                                            .ifPresent(
                                                    session ->
                                                            greetings.put(
                                                                    hp.uuid(), session.openedAt()));
                                },
                                engine.tasks.main());
    }
}
