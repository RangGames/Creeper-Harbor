package wiki.creeper.harbor.social.fortune;

import org.bukkit.Bukkit;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.talk.TalkService;

/** Sets today's fortune up in Harbor-Social: service, shell, hooks into other modules, ticks. */
public final class Fortunes {

    /** Lucky place / hour / matched friend check period (ticks). */
    private static final long TICK = 20L * 5;

    private Fortunes() {}

    public static FortuneService enable(
            ModuleContext ctx, Social social, FriendService friends, TalkService talk) {
        FortuneService fortunes =
                new FortuneService(social, new FortuneStore(ctx.api().database()), friends);
        FortuneMenu menu = new FortuneMenu(fortunes, talk, ctx.tasks());
        ctx.listen(new ShellListener(fortunes, menu));
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Fishing")) {
            ctx.listen(new FishingHooks(fortunes));
        }
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Collection")) {
            ctx.listen(new ReleaseHooks(fortunes));
        }
        var _ = ctx.tasks().timer(TICK, TICK, fortunes::tick);
        Bukkit.getOnlinePlayers().forEach(fortunes::load);
        return fortunes;
    }
}
