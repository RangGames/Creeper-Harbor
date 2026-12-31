package wiki.creeper.harbor.social;

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborModule;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.social.fortune.FortuneService;
import wiki.creeper.harbor.social.fortune.Fortunes;
import wiki.creeper.harbor.social.fortune.ShellLabels;
import wiki.creeper.harbor.social.friend.FriendMenu;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.friend.FriendStore;
import wiki.creeper.harbor.social.gather.Activity;
import wiki.creeper.harbor.social.gather.CookingActivity;
import wiki.creeper.harbor.social.gather.Gathering;
import wiki.creeper.harbor.social.hud.StatusHud;
import wiki.creeper.harbor.social.piano.Pianos;
import wiki.creeper.harbor.social.play.Companions;
import wiki.creeper.harbor.social.pop.PopService;
import wiki.creeper.harbor.social.pop.PopStore;
import wiki.creeper.harbor.social.profile.ProfileFacts;
import wiki.creeper.harbor.social.profile.ProfileMenu;
import wiki.creeper.harbor.social.profile.ProfileStore;
import wiki.creeper.harbor.social.profile.RegionNames;
import wiki.creeper.harbor.social.talk.BottleCourier;
import wiki.creeper.harbor.social.talk.BottleService;
import wiki.creeper.harbor.social.talk.BottleStore;
import wiki.creeper.harbor.social.talk.TalkBarListener;
import wiki.creeper.harbor.social.talk.TalkListMenu;
import wiki.creeper.harbor.social.talk.TalkService;
import wiki.creeper.harbor.social.talk.TalkStore;

/**
 * Harbor-Social (proposed, lobby and main): friends across servers, popularity (hearts, praise
 * cards, fans), the profile screen and the Sora Talk messenger with bottle letters, and the status
 * HUD (face, title, name and join notices, top left), and today's fortune at the lobby shell.
 */
public final class HarborSocialPlugin extends HarborModule {

    /** Presence refresh period (ticks). */
    private static final long PRESENCE_PERIOD = 20L * 30;

    /** Status change check period (ticks). */
    private static final long STATUS_PERIOD = 20L;

    /** Profile facts save period (ticks). */
    private static final long FACTS_PERIOD = 20L * 60 * 5;

    private @org.jspecify.annotations.Nullable BottleCourier courier;
    private @org.jspecify.annotations.Nullable Companions companions;
    private @org.jspecify.annotations.Nullable ShellLabels shellLabels;
    private @org.jspecify.annotations.Nullable Gathering gathering;
    private @org.jspecify.annotations.Nullable StatusHud hud;
    private @org.jspecify.annotations.Nullable TalkService talkService;

    @Override
    public String moduleId() {
        return "social";
    }

    @Override
    protected void enable(ModuleContext ctx) {
        HarborApi api = ctx.api();
        SocialContent.TYPES.forEach(ctx::contentType);
        ctx.migrate();
        Social social = new Social(api, ctx.tasks().main(), getSLF4JLogger());
        Function<Player, String> regionOf =
                Bukkit.getPluginManager().isPluginEnabled("Harbor-World")
                        ? p -> RegionNames.of(api, p)
                        : p -> "";
        Presence presence =
                new Presence(api.redis(), api.infra().serverId(), regionOf, getSLF4JLogger());

        FriendStore friendStore = new FriendStore(api.database());
        FriendService friends = new FriendService(social, friendStore);
        ctx.playerComponent(Activity.DATA);
        var companionService = new Companions(ctx, social, presence);
        companions = companionService;
        friends.onBlockChange(companionService::block);
        Bukkit.getServicesManager()
                .register(
                        wiki.creeper.harbor.core.api.CompanionService.class,
                        companionService,
                        this,
                        org.bukkit.plugin.ServicePriority.Normal);
        var fleet = api.service(wiki.creeper.harbor.core.api.FleetService.class).orElseThrow();
        wiki.creeper.harbor.social.fleet.FleetEvents.register(ctx, fleet);
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-World")) {
            Gathering service = new Gathering(ctx, social, friends, fleet);
            gathering = service;
            getLifecycleManager()
                    .registerEventHandler(
                            LifecycleEvents.COMMANDS, event -> service.register(event.registrar()));
        }
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Economy"))
            ctx.listen(new CookingActivity(api));
        PopService pop = new PopService(social, new PopStore(api.database()));
        ProfileStore profileStore = new ProfileStore(api.database());
        ProfileFacts facts = new ProfileFacts(api, profileStore);
        TalkService talk =
                new TalkService(
                        social, new TalkStore(api.database(), api.playerLog()), presence, friends);
        ProfileMenu profiles =
                new ProfileMenu(social, profileStore, facts, presence, friends, pop, talk::openDm);
        talk.profiles(profiles::open);
        BottleCourier delivery = new BottleCourier(social, ctx.tasks());
        courier = delivery;
        BottleService bottles =
                new BottleService(
                        social, new BottleStore(api.database(), api.playerLog()), talk, delivery);
        TalkListMenu talkList = new TalkListMenu(talk, bottles);
        talk.menu(talkList::open);
        getServer()
                .getServicesManager()
                .register(
                        wiki.creeper.harbor.core.chat.ChatModes.Sora.class,
                        talk,
                        this,
                        org.bukkit.plugin.ServicePriority.Normal);
        FriendMenu friendMenu =
                new FriendMenu(
                        social,
                        friends,
                        presence,
                        profileStore,
                        new FriendMenu.Links() {
                            @Override
                            public void talk(Player player, PlayerRef friend) {
                                talk.openDm(player, friend);
                            }

                            @Override
                            public void profile(Player player, PlayerRef friend) {
                                profiles.open(player, friend);
                            }
                        });

        FortuneService fortunes = Fortunes.enable(ctx, social, friends, talk);
        shellLabels = new ShellLabels(ctx, fortunes);
        Pianos.enable(ctx, social);
        pop.onHeart(fortunes::heartGiven);
        talk.onSent(fortunes::talkSent);

        var bus = api.bus();
        var tasks = ctx.tasks();
        bus.subscribe(SocialBus.ONLINE, env -> tasks.sync(() -> friends.onOnline(env.payload())));
        bus.subscribe(SocialBus.FRIEND, env -> tasks.sync(() -> friends.onChanged(env.payload())));
        bus.subscribe(SocialBus.REQUEST, env -> tasks.sync(() -> friends.onRequest(env.payload())));
        bus.subscribe(SocialBus.CHEERED, env -> tasks.sync(() -> pop.onCheered(env.payload())));
        bus.subscribe(SocialBus.POSTED, env -> tasks.sync(() -> talk.onPosted(env.payload())));
        bus.subscribe(SocialBus.READ, env -> tasks.sync(() -> talk.onRead(env.payload())));
        bus.subscribe(SocialBus.STATUS, env -> tasks.sync(() -> talk.onStatus(env.payload())));
        bus.subscribe(SocialBus.ROOM, env -> tasks.sync(() -> talk.onRoomChanged(env.payload())));
        bus.subscribe(SocialBus.BOTTLE, env -> tasks.sync(() -> bottles.onBottle(env.payload())));
        bus.subscribe(SocialBus.FORTUNE, env -> tasks.sync(() -> fortunes.onBrag(env.payload())));

        ctx.listen(new TalkBarListener(talk, tasks));
        ctx.listen(
                new SocialListener(
                        social, presence, friends, facts, profiles, talk, bottles, tasks));
        StatusHud statusHud = new StatusHud(social, friends);
        ctx.listen(statusHud);
        statusHud.start(tasks);
        hud = statusHud;
        talkService = talk;
        for (Player p : Bukkit.getOnlinePlayers()) {
            presence.active(p.getUniqueId());
            friends.load(p);
            talk.restore(p);
        }
        var _ =
                tasks.timer(
                        20L,
                        PRESENCE_PERIOD,
                        () -> {
                            SocialBalance bal = social.balance();
                            presence.refresh(
                                    Bukkit.getOnlinePlayers(),
                                    bal.presenceTtlSeconds(),
                                    bal.afkSeconds());
                        });
        // Status changes: every second, publishing (and writing) only what changed
        var _ =
                tasks.timer(
                        20L,
                        STATUS_PERIOD,
                        () -> {
                            SocialBalance bal = social.balance();
                            presence.changes(
                                            Bukkit.getOnlinePlayers(),
                                            bal.presenceTtlSeconds(),
                                            bal.afkSeconds())
                                    .forEach(
                                            (id, s) -> {
                                                bus.publish(
                                                        SocialBus.STATUS,
                                                        new SocialBus.Status(id + "", s));
                                                if (!s.equals(Presence.AWAY)) {
                                                    talk.resumed(id);
                                                }
                                            });
                        });
        var _ =
                tasks.timer(
                        FACTS_PERIOD,
                        FACTS_PERIOD,
                        () -> Bukkit.getOnlinePlayers().forEach(facts::save));

        SocialCommands commands =
                new SocialCommands(
                        social, friends, friendMenu, pop, profiles, talk, talkList, bottles);
        getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.COMMANDS, event -> commands.register(event.registrar()));
    }

    @Override
    protected void disable() {
        BottleCourier delivery = courier;
        if (delivery != null) delivery.close();
        Companions companionService = companions;
        if (companionService != null) companionService.close();
        ShellLabels labels = shellLabels;
        if (labels != null) labels.clear();
        Gathering service = gathering;
        if (service != null) service.stop();
        StatusHud statusHud = hud;
        if (statusHud != null) {
            statusHud.stop();
        }
        TalkService talk = talkService;
        if (talk != null) {
            talk.stop();
        }
    }
}
