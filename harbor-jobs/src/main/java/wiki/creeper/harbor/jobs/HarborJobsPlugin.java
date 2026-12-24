package wiki.creeper.harbor.jobs;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.ServicePriority;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.jobs.api.JobsService;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.content.JobsContent;
import wiki.creeper.harbor.jobs.service.CapstoneService;
import wiki.creeper.harbor.jobs.service.CatchUpService;
import wiki.creeper.harbor.jobs.service.JobHud;
import wiki.creeper.harbor.jobs.service.JobsManager;
import wiki.creeper.harbor.jobs.ui.JobCommands;
import wiki.creeper.harbor.jobs.ui.SkillMenu;

/**
 * Harbor-Jobs (docs 20 chapter 2): job tier, line, level, experience, skill tree and mulbineul
 * spending. Results are published as Core modifiers, and other modules only use {@link JobsService}
 * from the ServicesManager.
 */
public final class HarborJobsPlugin extends HarborModule {

    private @org.jspecify.annotations.Nullable JobsManager manager;
    private @org.jspecify.annotations.Nullable JobHud hud;

    @Override
    public String moduleId() {
        return "jobs";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        ctx.migrate();
        JobsContent.TYPES.forEach(ctx::contentType);
        ctx.contentCheck(Balance.TYPE, JobsContent.CURVE_CHECK);
        ctx.contentCheck(JobLineDef.TYPE, JobsContent.CAPSTONE_CHECK);
        ctx.playerComponent(JobsManager.COMPONENT);
        ctx.playerComponent(wiki.creeper.harbor.jobs.data.PracticeTotals.COMPONENT);

        JobsManager jobs = new JobsManager(this, api, ctx.tasks(), getSLF4JLogger());
        manager = jobs;
        CapstoneService capstones = new CapstoneService(api, jobs, ctx.tasks());
        CatchUpService catchUp = new CatchUpService(api, ctx.tasks(), getSLF4JLogger());
        jobs.attach(capstones, catchUp);
        // Lobby (proposed): job info and the skill tree can be used there (investing goes through
        // the ledger like anywhere else), but capstone items do nothing: their buffs only exist on
        // the server where they are used, so a use in the lobby would spend the cooldown for
        // nothing. Removed-node refunds and the advancement cutscene are left to the main server
        boolean lobby = api.infra().role() == ServerRole.LOBBY;
        if (lobby) {
            jobs.lobby();
        }
        ctx.listen(jobs);
        ctx.listen(jobs.techniques());
        ctx.listen(new wiki.creeper.harbor.jobs.service.TagPackets());
        ctx.listen(jobs.selectScreenListener());
        ctx.listen(catchUp);
        ctx.listen(capstones);
        if (!lobby) {
            capstones.start();
        }
        catchUp.start();
        // HUD level, experience bar and EXP line (proposed)
        JobHud jobHud = new JobHud(api, jobs);
        ctx.listen(jobHud);
        jobHud.start(ctx.tasks());
        hud = jobHud;

        JobCommands commands =
                new JobCommands(api, jobs, new SkillMenu(api, jobs), capstones, catchUp);
        ctx.adminCommand(commands.adminCommand());
        getServer()
                .getServicesManager()
                .register(
                        wiki.creeper.harbor.core.api.OfflineAdmin.class,
                        new wiki.creeper.harbor.jobs.service.OfflineJobs(jobs),
                        this,
                        ServicePriority.Normal);
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS,
                        event -> commands.registerPlayerCommands(event.registrar()));

        getServer()
                .getServicesManager()
                .register(JobsService.class, jobs, this, ServicePriority.Normal);
        // Optional NPC dependency: dialog actions job:change_line · job:reset_skill, job
        // advancement cutscene (the class is not loaded without NPC)
        var npc = getServer().getPluginManager().getPlugin("Harbor-Npc");
        if (!lobby && npc != null && npc.isEnabled()) {
            wiki.creeper.harbor.jobs.npc.JobsNpcHooks.register(this, api, jobs);
        }
    }

    @Override
    protected void disable() {
        if (manager != null) manager.stop();
        JobHud jobHud = hud;
        if (jobHud != null) {
            jobHud.stop();
            wiki.creeper.harbor.jobs.service.TagPackets.stop();
        }
        getServer().getServicesManager().unregisterAll(this);
    }
}
