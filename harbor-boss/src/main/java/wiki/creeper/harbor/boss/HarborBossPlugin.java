package wiki.creeper.harbor.boss;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.Objects;
import java.util.Optional;
import org.bukkit.plugin.ServicePriority;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRecordService;
import wiki.creeper.harbor.boss.api.BossService;
import wiki.creeper.harbor.boss.api.WorldBossService;
import wiki.creeper.harbor.boss.command.BossCommands;
import wiki.creeper.harbor.boss.command.PartyCommands;
import wiki.creeper.harbor.boss.content.BossContent;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.data.BossRecords;
import wiki.creeper.harbor.boss.dungeon.DungeonCommands;
import wiki.creeper.harbor.boss.dungeon.DungeonListener;
import wiki.creeper.harbor.boss.dungeon.DungeonManager;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.instance.InstanceManager;
import wiki.creeper.harbor.boss.party.PartyActions;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.boss.party.PartyReady;
import wiki.creeper.harbor.boss.party.PartySync;
import wiki.creeper.harbor.boss.party.PartyWaypoints;
import wiki.creeper.harbor.boss.world.WorldBossManager;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.PartyService;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.NpcService;

/**
 * Harbor-Boss (docs 20 chapter 10): boss definitions, encounter lifecycle, arenas (field, instance,
 * world), boss rigs and part hit detection, pattern telegraphs, phase state machine, final
 * tug-of-war QTE, parties (Core PartyService implementation), contribution, loot, fastest records,
 * world bosses, raid instances.
 */
public final class HarborBossPlugin extends HarborModule {

    private @Nullable EncounterManager encounters;
    private @Nullable WorldBossManager world;
    private @Nullable DungeonManager dungeons;

    @Override
    public String moduleId() {
        return "boss";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        BossContent.TYPES.forEach(ctx::contentType);
        ctx.contentCheck(BossDef.TYPE, BossContent.RIG_CHECK);
        ctx.contentCheck(BossDef.TYPE, BossContent.FISH_CHECK);
        ctx.playerComponent(EncounterManager.PROFILE);

        FishingService fishing =
                Objects.requireNonNull(
                        getServer().getServicesManager().load(FishingService.class),
                        "Harbor-Fishing이 켜져 있어야 합니다");
        EncounterManager[] holder = new EncounterManager[1];
        PartyReady votes = new PartyReady(api, ctx.tasks());
        ctx.listen(votes);
        PartyManager parties =
                new PartyManager(
                        uuid ->
                                holder[0] != null
                                        && (votes.pending(uuid)
                                                || holder[0].inEncounter(uuid)
                                                || (dungeons != null && dungeons.inDungeon(uuid))));
        EncounterManager mgr =
                new EncounterManager(api, this, ctx.tasks(), getSLF4JLogger(), parties, fishing);
        holder[0] = mgr;
        encounters = mgr;
        WorldBossManager worldBoss = new WorldBossManager(api, ctx.tasks(), getSLF4JLogger(), mgr);
        world = worldBoss;
        InstanceManager instances =
                new InstanceManager(api, ctx.tasks(), getSLF4JLogger(), mgr, parties, votes);
        mgr.setWorldHooks(worldBoss);
        mgr.setInstanceHooks(instances);
        ctx.listen(mgr.listener());
        ctx.listen(instances);
        ctx.listen(instances.guard());
        ctx.listen(worldBoss);
        ctx.listen(new wiki.creeper.harbor.boss.encounter.SupportItems(api, mgr));
        ctx.listen(new wiki.creeper.harbor.boss.encounter.WorldBossSky(mgr));
        ctx.handoffBlocker(
                (player, destination) ->
                        mgr.blocksHandoff(player)
                                ? new HandoffBlocker.Deny("encounter")
                                : HandoffBlocker.ALLOW);
        mgr.start();
        worldBoss.start();
        instances.start();
        // Undersea ruins dungeon (proposed runtime, see docs/boss.md)
        DungeonManager dungeon =
                new DungeonManager(api, this, ctx.tasks(), getSLF4JLogger(), mgr, parties, votes);
        dungeons = dungeon;
        ctx.listen(new DungeonListener(dungeon));
        ctx.listen(dungeon.bossListener());
        ctx.handoffBlocker(
                (player, destination) ->
                        dungeon.inDungeon(player.getUniqueId())
                                ? new HandoffBlocker.Deny("dungeon")
                                : HandoffBlocker.ALLOW);
        dungeon.start();

        BossRecords records = new BossRecords(api.database(), ctx.tasks().main());
        var services = getServer().getServicesManager();
        // Parties shared by all Boss servers over Redis (proposed, docs/boss.md)
        PartySync partySync =
                new PartySync(
                        api,
                        ctx.tasks(),
                        getSLF4JLogger(),
                        parties,
                        () -> mgr.balance().slotHoldTicks());
        partySync.start();
        ctx.listen(partySync);
        PartyActions partyActions = new PartyActions(api, parties, partySync);
        services.register(PartyService.class, partyActions, this, ServicePriority.Normal);
        new PartyWaypoints(api, ctx.tasks(), parties).start();
        services.register(BossService.class, mgr, this, ServicePriority.Normal);
        services.register(BossRecordService.class, records, this, ServicePriority.Normal);
        services.register(WorldBossService.class, worldBoss, this, ServicePriority.Normal);

        BossCommands commands = new BossCommands(api, mgr, records, worldBoss, instances);
        PartyCommands partyCommands = new PartyCommands(api, parties, partyActions, partySync);
        var departures =
                new wiki.creeper.harbor.boss.party.Departures(
                        api,
                        ctx.tasks(),
                        partyActions,
                        id -> mgr.inEncounter(id) || dungeon.inDungeon(id));
        if (api.infra().role() == wiki.creeper.harbor.common.config.ServerRole.MAIN)
            ctx.listen(departures);
        ctx.adminCommand(commands.adminCommand());
        DungeonCommands dungeonCommands = new DungeonCommands(dungeon);
        ctx.listen(dungeonCommands.guideListener());
        ctx.adminCommand(dungeonCommands.adminCommand());
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> {
                            commands.registerPlayerCommands(event.registrar());
                            partyCommands.register(event.registrar());
                            if (api.infra().role()
                                    == wiki.creeper.harbor.common.config.ServerRole.MAIN)
                                departures.register(event.registrar());
                            new wiki.creeper.harbor.boss.encounter.FieldNotes(api, mgr)
                                    .register(event.registrar());
                            dungeonCommands.registerPlayerCommands(event.registrar());
                        });

        // NPC (optional): block NPC clicks and cutscenes during boss fights, raid entry dialog
        // action boss:enter (argument boss)
        if (getServer().getPluginManager().getPlugin("Harbor-Npc") != null) {
            hookNpc(api, mgr, instances, dungeon);
        }
        // Shop (optional, enabled after Boss): hide cosmetic pets and ship decorations during boss
        // fights, grant cosmetic loot. Scheduled tasks run on the first tick after server startup
        // (all plugins enabled)
        var _ =
                ctx.tasks()
                        .later(
                                1,
                                () -> {
                                    if (getServer()
                                            .getPluginManager()
                                            .isPluginEnabled("Harbor-Shop")) {
                                        ShopHook.register(this, mgr);
                                    }
                                });
    }

    /** Shop classes are loaded only when Shop is present. */
    private static final class ShopHook {
        static void register(HarborBossPlugin plugin, EncounterManager mgr) {
            var service =
                    plugin.getServer()
                            .getServicesManager()
                            .load(wiki.creeper.harbor.shop.api.CosmeticService.class);
            if (service != null) {
                service.registerPetSuppressor(plugin, p -> mgr.inEncounter(p.getUniqueId()));
                // Cosmetic drops of boss loot (loot.cosmetics, proposed)
                mgr.cosmeticLoot()
                        .install(
                                (player, cosmetic, ref) -> {
                                    var _ = service.grant(player, cosmetic, "BOSS", ref);
                                },
                                service::owns);
            }
        }
    }

    private void hookNpc(
            HarborApi api,
            EncounterManager mgr,
            InstanceManager instances,
            DungeonManager dungeon) {
        Optional<NpcService> npc = api.service(NpcService.class);
        npc.ifPresent(
                n -> n.registerBusyCheck(this, "encounter", p -> mgr.inEncounter(p.getUniqueId())));
        npc.ifPresent(
                n -> n.registerBusyCheck(this, "dungeon", p -> dungeon.inDungeon(p.getUniqueId())));
        api.service(DialogService.class)
                .ifPresent(
                        dialogs ->
                                wiki.creeper.harbor.boss.npc.BossDialogActions.register(
                                        this, dialogs, mgr, instances));
        api.service(DialogService.class)
                .ifPresent(
                        dialogs ->
                                wiki.creeper.harbor.boss.npc.DungeonDialogActions.register(
                                        this, dialogs, dungeon));
    }

    @Override
    protected void disable() {
        DungeonManager d = dungeons;
        if (d != null) {
            d.shutdown();
        }
        WorldBossManager w = world;
        if (w != null) {
            w.shutdown();
        }
        EncounterManager m = encounters;
        if (m != null) {
            m.shutdown();
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
