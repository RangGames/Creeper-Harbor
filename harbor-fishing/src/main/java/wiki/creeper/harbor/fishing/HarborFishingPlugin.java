package wiki.creeper.harbor.fishing;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.Objects;
import org.bukkit.Particle;
import org.bukkit.plugin.ServicePriority;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.fishing.api.TrapService;
import wiki.creeper.harbor.fishing.content.FishingContent;
import wiki.creeper.harbor.fishing.content.FishingPresets;
import wiki.creeper.harbor.fishing.food.FoodManager;
import wiki.creeper.harbor.fishing.present.CatchPresenter;
import wiki.creeper.harbor.fishing.rod.RodEnchanter;
import wiki.creeper.harbor.fishing.rod.RodLoreRefresher;
import wiki.creeper.harbor.fishing.rod.RodMenu;
import wiki.creeper.harbor.fishing.rod.RodNpcHooks;
import wiki.creeper.harbor.fishing.rpg.CrabAreas;
import wiki.creeper.harbor.fishing.session.FishingCommands;
import wiki.creeper.harbor.fishing.session.FishingManager;
import wiki.creeper.harbor.fishing.session.LobbyFishing;
import wiki.creeper.harbor.jobs.api.JobsService;

/**
 * Harbor-Fishing (docs 20 chapter 3): cast rolls, minigame, size/quality, bait/durability, junk,
 * mythic events, shadow presentation, traps, food buffs, anti-macro. Other modules receive results
 * via {@link FishingService} and {@link TrapService} in the ServicesManager and via events.
 */
public final class HarborFishingPlugin extends HarborModule {

    private @Nullable FishingManager fishing;
    private @Nullable CrabAreas areas;

    @Override
    public String moduleId() {
        return "fishing";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        FishingContent.TYPES.forEach(ctx::contentType);
        // Particle names can only be checked against the server enum
        ctx.contentCheck(
                FishingPresets.TYPE,
                (presets, check) ->
                        presets.grades()
                                .forEach(
                                        (grade, preset) -> {
                                            for (FishingPresets.Stage stage :
                                                    new FishingPresets.Stage[] {
                                                        preset.bite(), preset.caught()
                                                    }) {
                                                String name = stage.particle();
                                                if (name != null
                                                        && CatchPresenter.resolve(name) == null) {
                                                    check.error(
                                                            "presets.yml "
                                                                    + grade.key()
                                                                    + ": 알 수 없는 파티클 '"
                                                                    + name
                                                                    + "' ("
                                                                    + Particle.class.getSimpleName()
                                                                    + ")");
                                                }
                                            }
                                        }));
        ctx.playerComponent(FishingManager.COMPONENT);
        JobsService jobs =
                Objects.requireNonNull(
                        getServer().getServicesManager().load(JobsService.class),
                        "Harbor-Jobs가 켜져 있어야 합니다");
        fishing = new FishingManager(this, api, ctx.tasks(), jobs, getSLF4JLogger());
        FoodManager food = fishing.food();
        // The lobby exposes shared data to collection and aquarium views. Without the
        // gameplay listeners, explicitly block vanilla fishing and meal consumption.
        boolean lobby = api.infra().role() == ServerRole.LOBBY;
        if (lobby) {
            ctx.listen(new LobbyFishing(api));
            ctx.listen(new wiki.creeper.harbor.fishing.food.LobbyMeals(api));
        } else {
            CrabAreas crabs = new CrabAreas(this, api, jobs, fishing, ctx.tasks().main());
            areas = crabs;
            ctx.listen(crabs);
            ctx.adminCommand(crabs.command());
            var _ = ctx.tasks().timer(20, 20, crabs::tick);
            var _ = ctx.tasks().timer(20, CrabAreas.MOVE_TICKS, crabs::move);
            ctx.listen(fishing);
            ctx.listen(fishing.guards());
            ctx.listen(fishing.trapManager());
            ctx.listen(fishing.trapManager().views());
            ctx.listen(food);
            ctx.handoffBlocker(fishing.handoffBlocker());
            fishing.start();
            fishing.trapManager().registerSeasonHook(this);
        }
        var _ = ctx.tasks().timer(30, 30, new RelicRodEffects(api)::tick);
        var _ =
                ctx.tasks()
                        .timer(20, 1, () -> wiki.creeper.harbor.fishing.forge.ForgeGlow.tick(api));
        FishingManager f = fishing;
        ctx.listen(new RodLoreRefresher(api, f.rods(), ctx.tasks()));
        RodMenu rodMenu = new RodMenu(api, f.rods(), f::busy);
        RodEnchanter enchanter =
                new RodEnchanter(
                        this, api, f.rods(), f::busy, ctx.tasks().main(), getSLF4JLogger());
        var forge = new wiki.creeper.harbor.fishing.forge.Forge(ctx, f::busy, f.rods());
        var npc = getServer().getPluginManager().getPlugin("Harbor-Npc");
        if (!lobby && npc != null && npc.isEnabled()) {
            RodNpcHooks.forge(this, api, forge::open);
            RodNpcHooks.register(this, api, enchanter);
        }
        FishingCommands commands = new FishingCommands(api, ctx.tasks(), f, food, rodMenu);
        ctx.adminCommand(commands.adminCommand());
        if (!lobby) {
            getLifecycleManager()
                    .registerEventHandler(
                            LifecycleEvents.COMMANDS,
                            event -> {
                                commands.registerPlayerCommands(event.registrar());
                                forge.register(event.registrar());
                            });
        }
        var services = getServer().getServicesManager();
        services.register(
                wiki.creeper.harbor.core.api.ItemGuide.class,
                new FishingGuide(api),
                this,
                ServicePriority.Normal);
        services.register(FishingService.class, fishing, this, ServicePriority.Normal);
        services.register(
                wiki.creeper.harbor.core.api.OfflineAdmin.class,
                new OfflineFishing(api),
                this,
                ServicePriority.Normal);
        services.register(TrapService.class, fishing.trapManager(), this, ServicePriority.Normal);
    }

    @Override
    protected void disable() {
        if (areas != null) areas.close();
        FishingManager f = fishing;
        if (f != null) {
            f.shutdown();
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
