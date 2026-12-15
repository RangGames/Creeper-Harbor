package wiki.creeper.harbor.boss.encounter;

import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;

/** /보스 카메라: turns the boss camera shots off or back on for one player (proposed). */
public final class CameraToggle {

    private CameraToggle() {}

    /** Command entry: toggles for a player executor. */
    public static int run(HarborApi api, org.bukkit.entity.@Nullable Entity executor) {
        if (executor instanceof Player p) {
            toggle(api, p);
            return 1;
        }
        return 0;
    }

    public static void toggle(HarborApi api, Player p) {
        boolean off = api.flags().hasPlayer(p.getUniqueId(), BossCamera.OFF_FLAG);
        if (off) {
            var _ = api.flags().unsetPlayer(p.getUniqueId(), BossCamera.OFF_FLAG);
        } else {
            var _ =
                    api.flags()
                            .setPlayer(
                                    p.getUniqueId(), FlagService.Scope.PERM, BossCamera.OFF_FLAG);
        }
        api.messages().send(p, off ? "boss.camera.on" : "boss.camera.off");
    }
}
