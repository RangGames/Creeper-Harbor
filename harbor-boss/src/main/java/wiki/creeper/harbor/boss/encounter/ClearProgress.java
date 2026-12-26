package wiki.creeper.harbor.boss.encounter;

import java.util.UUID;
import org.bukkit.Bukkit;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.InstanceProgress;
import wiki.creeper.harbor.npc.api.ReputationService;
import wiki.creeper.harbor.npc.api.ReputationSource;

/** Only eligible participants get a clear flag and deferred instance credit. */
final class ClearProgress {
    private ClearProgress() {}

    static void record(HarborApi api, UUID player, BossDef boss, boolean releaseOnly) {
        clearFlags(api, player, boss.id().id().name());
        if (api.infra().role() != ServerRole.INSTANCE) return;
        var member = Bukkit.getPlayer(player);
        if (member == null) return;
        InstanceProgress.OBJECTIVES.append(api, member, boss.id().id());
        var fish = boss.fish();
        if (!boss.story() && releaseOnly && fish != null) {
            InstanceProgress.COLLECTION.append(api, member, fish.id());
        }
    }

    private static void clearFlags(HarborApi api, UUID player, String bossName) {
        String flag = "boss_clear/" + bossName;
        boolean first = !api.flags().hasPlayer(player, flag);
        var written = api.flags().setPlayer(player, FlagService.Scope.SEASON, flag);
        api.players().holdSession(player, written);
        if (first && Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc")) {
            api.service(ReputationService.class)
                    .ifPresent(
                            rep -> {
                                var _ =
                                        rep.add(
                                                player,
                                                rep.defaultValue(ReputationSource.BOSS_FIRST_KILL),
                                                ReputationSource.BOSS_FIRST_KILL,
                                                "boss1:" + bossName);
                            });
        }
    }
}
