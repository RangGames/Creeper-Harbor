package wiki.creeper.harbor.quest;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.ServicePriority;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.quest.api.ChronicleService;
import wiki.creeper.harbor.quest.api.ObjectiveSignal;
import wiki.creeper.harbor.quest.api.ObjectiveTypeRegistry;
import wiki.creeper.harbor.quest.api.QuestHudService;
import wiki.creeper.harbor.quest.api.QuestService;
import wiki.creeper.harbor.quest.api.RegionProgressProvider;
import wiki.creeper.harbor.quest.api.ServerProgressService;
import wiki.creeper.harbor.quest.bridge.WorldRegionProgress;
import wiki.creeper.harbor.quest.content.ChronicleDef;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.TaleBranch;
import wiki.creeper.harbor.quest.service.FirstVoyage;
import wiki.creeper.harbor.quest.service.NpcLink;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestHud;
import wiki.creeper.harbor.quest.service.QuestListener;
import wiki.creeper.harbor.quest.service.QuestServices;
import wiki.creeper.harbor.quest.ui.QuestBook;
import wiki.creeper.harbor.quest.ui.QuestCommands;
import wiki.creeper.harbor.quest.ui.QuestDialogs;

/**
 * Harbor-Quest (docs 20 ch. 6): an engine that runs YAML quests as a state machine (requirements →
 * objectives → rewards), the fishermen's guild board (daily and weekly requests), collection
 * requests, the "Harbor Chronicle" with chronicle recaps (D9), and the climax unlock check. NPC
 * entities, dialog screens and cutscenes belong to NPC; job advancement is run by Jobs.
 */
public final class HarborQuestPlugin extends HarborModule {

    private @Nullable QuestServices services;
    private @Nullable FirstVoyage voyage;

    @Override
    public String moduleId() {
        return "quest";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        QuestContent.TYPES.forEach(ctx::contentType);
        ctx.playerComponent(QuestEngine.COMPONENT);
        ctx.playerComponent(wiki.creeper.harbor.quest.service.AchievementManager.COMPONENT);

        QuestServices s = QuestServices.create(this, api, ctx.tasks(), getSLF4JLogger());
        services = s;
        QuestEngine engine = s.engine();
        ctx.contentCheck(QuestDef.TYPE, QuestContent.QUEST_CHECK);
        ctx.contentCheck(TaleBranch.TYPE, TaleBranch.CHECK);
        // Objective types: the built-in types + types other modules registered through
        // ObjectiveTypeRegistry (each check looks at the current list)
        ctx.contentCheck(
                QuestDef.TYPE,
                (quest, check) -> {
                    QuestContent.objectiveTypes(engine.types()).check(quest, check);
                    engine.validateCustom(quest, check::error);
                });
        ctx.contentCheck(ChronicleDef.TYPE, QuestContent.CHRONICLE_CHECK);
        ctx.contentCheck(
                wiki.creeper.harbor.quest.content.AchievementDef.TYPE,
                (def, check) -> QuestContent.achievementCheck(engine.types()).check(def, check));

        // Share native advancement IDs across servers, including the lobby tutorial.
        ctx.listen(s.achievements());
        ctx.listen(
                new wiki.creeper.harbor.quest.service.AchievementEvents(engine, s.achievements()));
        var _ = ctx.tasks().later(1, s.achievements()::register);

        QuestDialogs dialogs = new QuestDialogs(api, s);
        // Lobby (proposed): the quest book and the chronicle only. Nothing that advances a quest
        // runs there (no objective events, NPC links, board, trackers, timers or season hook), and
        // the engine refuses accept, track, turn-in and abandon
        boolean lobby = api.infra().role() == ServerRole.LOBBY;
        FirstVoyage guide = new FirstVoyage(engine);
        voyage = guide;
        ctx.listen(guide);
        if (lobby) {
            engine.viewOnly();
            // Quests marked lobby (proposed) still run here: NPC links, their hooks and the
            // server-move guard while a reward is being paid
            new NpcLink(s, dialogs).register(this);
            ctx.listen(new wiki.creeper.harbor.quest.service.LobbyQuestListener(s));
            ctx.handoffBlocker(s::handoff);
        } else {
            new NpcLink(s, dialogs).register(this);
            ctx.listen(new QuestListener(s, dialogs));
            ctx.listen(new wiki.creeper.harbor.quest.service.StoryFishing(s));
            if (getServer().getPluginManager().isPluginEnabled("Harbor-Boss")) {
                ctx.listen(new wiki.creeper.harbor.quest.service.BossHudBridge(engine, guide));
            }
            if (getServer().getPluginManager().isPluginEnabled("Harbor-Economy")) {
                ctx.listen(new wiki.creeper.harbor.quest.service.EconomyObjectives(engine, guide));
            }
            ctx.listen(s.board());
            ctx.handoffBlocker(s::handoff);
            s.registerHooks(this);
            s.start(dialogs::boardRoot);
        }
        // Story shader presentation (lighthouse, chapter / chronicle beats)
        var cutscenes =
                getServer()
                        .getServicesManager()
                        .load(wiki.creeper.harbor.npc.api.CutsceneService.class);
        if (!lobby && cutscenes != null) {
            var lighthouse =
                    new wiki.creeper.harbor.quest.present.LighthouseFx(api, ctx.tasks(), cutscenes);
            ctx.listen(lighthouse);
            ctx.listen(new wiki.creeper.harbor.quest.present.StoryBeatFx(api, cutscenes));
            lighthouse.start();
        }

        QuestCommands commands =
                new QuestCommands(
                        api,
                        s,
                        dialogs,
                        new QuestBook(api, s, dialogs),
                        new wiki.creeper.harbor.quest.editor.EditorStore(
                                api.content(), ctx.tasks()));
        ctx.adminCommand(commands.adminCommand());
        boolean routes =
                api.infra().role() == ServerRole.MAIN
                        && getServer().getPluginManager().isPluginEnabled("Harbor-World");
        var journey = routes ? new wiki.creeper.harbor.quest.service.Journey(engine) : null;
        if (journey != null) ctx.listen(journey);
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            guide.register(event.registrar());
                            new wiki.creeper.harbor.quest.service.AchievementBook(
                                            engine, s.achievements())
                                    .register(event.registrar());
                            if (journey != null) journey.register(event.registrar());
                            if (lobby) {
                                commands.registerLobbyCommands(event.registrar());
                            } else {
                                commands.registerPlayerCommands(event.registrar());
                            }
                        });

        var registry = getServer().getServicesManager();
        registry.register(
                wiki.creeper.harbor.core.api.DeliveryReserve.class,
                wiki.creeper.harbor.quest.service.DeliverCheck.reserve(engine),
                this,
                ServicePriority.Normal);
        registry.register(QuestService.class, engine, this, ServicePriority.Normal);
        registry.register(
                wiki.creeper.harbor.npc.api.ResidentGuide.class,
                s.residentGuide(),
                this,
                ServicePriority.Normal);
        registry.register(
                QuestHudService.class, new QuestHud(engine), this, ServicePriority.Normal);
        registry.register(ObjectiveSignal.class, engine, this, ServicePriority.Normal);
        registry.register(ObjectiveTypeRegistry.class, engine, this, ServicePriority.Normal);
        // The default implementation has the lowest priority: if World registers with a higher
        // priority, its implementation is used
        registry.register(RegionProgressProvider.class, engine, this, ServicePriority.Lowest);
        if (!lobby && getServer().getPluginManager().isPluginEnabled("Harbor-World")) {
            ctx.listen(new wiki.creeper.harbor.quest.bridge.VoyagePractice(engine));
            var _ = WorldRegionProgress.register(this, engine);
        }
        registry.register(ChronicleService.class, s.chronicle(), this, ServicePriority.Normal);
        registry.register(
                ServerProgressService.class, s.serverProgress(), this, ServicePriority.Normal);
    }

    @Override
    protected void disable() {
        FirstVoyage guide = voyage;
        if (guide != null) guide.stop();
        QuestServices s = services;
        if (s != null) {
            s.stop();
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
