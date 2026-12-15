package wiki.creeper.harbor.boss.encounter;

import java.time.Duration;
import java.util.List;
import java.util.SplittableRandom;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.ClearRank;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.FlagService;

/**
 * After a party clear (proposed): the clear rank (hull left, counters, knock-downs, time) shown to
 * everyone, a first S rank remembered per boss, and hard mode's extra cosmetic roll. Main thread
 * only.
 */
final class ClearBonus {

    private ClearBonus() {}

    static void apply(Encounter e, EncounterState result) {
        if (result != EncounterState.CLEARED || e.def.isWorld()) {
            return;
        }
        int downs = 0;
        int party = 0;
        for (Member m : e.members.values()) {
            downs += m.downs;
            if (!m.dropped) {
                party++;
            }
        }
        double limit = Math.max(1, e.fight.elapsed() + e.fight.remainingTicks());
        ClearRank.Input in =
                new ClearRank.Input(
                        (double) e.fight.hull() / Math.max(1, e.fight.hullMax()),
                        e.counters,
                        downs,
                        e.fight.elapsed() / limit,
                        Math.max(1, party));
        int score = ClearRank.score(in);
        ClearRank.Rank rank = ClearRank.rank(score);
        String name = e.def.id().id().name();
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || m.dropped) {
                continue;
            }
            p.showTitle(
                    Title.title(
                            e.msg("boss.rank.title." + rank.key()),
                            EncounterHud.subtitle(
                                    e.msg(
                                            e.hard
                                                    ? "boss.rank.subtitle_hard"
                                                    : "boss.rank.subtitle",
                                            Placeholder.unparsed("score", String.valueOf(score)))),
                            Title.Times.times(
                                    Duration.ofMillis(200),
                                    Duration.ofSeconds(3),
                                    Duration.ofMillis(500))));
            if (rank == ClearRank.Rank.S) {
                String flag = "boss_rank_s/" + name;
                if (!e.mgr.api().flags().hasPlayer(m.uuid, flag)) {
                    var _ = e.mgr.api().flags().setPlayer(m.uuid, FlagService.Scope.SEASON, flag);
                    e.send(m.uuid, "boss.rank.first_s");
                }
            }
            if (e.hard) {
                String flag = "boss_hard/" + name;
                if (!e.mgr.api().flags().hasPlayer(m.uuid, flag)) {
                    var _ = e.mgr.api().flags().setPlayer(m.uuid, FlagService.Scope.SEASON, flag);
                }
                // Hard mode doubles the cosmetic chance: one more roll
                SplittableRandom random =
                        new SplittableRandom(e.seed ^ m.uuid.getMostSignificantBits());
                List<HarborId> extra = e.mgr.cosmeticLoot().roll(m.uuid, e.def.loot(), random);
                if (!extra.isEmpty()) {
                    e.mgr.cosmeticLoot().grant(m.uuid, extra, e.id);
                }
            }
        }
        e.broadcast(
                "boss.rank.chat",
                Placeholder.component("rank", e.msg("boss.rank.title." + rank.key())),
                Placeholder.unparsed("score", String.valueOf(score)),
                Placeholder.unparsed("counters", String.valueOf(e.counters)),
                Placeholder.unparsed("downs", String.valueOf(downs)));
    }
}
