package wiki.creeper.harbor.boss.encounter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.Contribution;
import wiki.creeper.harbor.boss.api.EncounterInfo;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.api.event.BossEncounterEndEvent;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.core.api.HarborApi;

/**
 * End presentation: result screen Dialog (ranking, contribution) and the clear cutscene. Main
 * thread only.
 */
final class EncounterResults {

    private final HarborApi api;

    EncounterResults(HarborApi api) {
        this.api = api;
    }

    /** Close the arena before publishing the result. Return even if a result handler fails. */
    void finish(
            Encounter e,
            EncounterState result,
            String cause,
            EncounterRecorder recorder,
            EncounterManager.@org.jspecify.annotations.Nullable WorldHooks hooks) {
        if (e.finished()) return;
        List<Contribution> contributions = e.contributions();
        EncounterInfo info = e.info();
        try {
            try {
                e.fx.hud.result(result);
            } catch (RuntimeException ex) {
                e.mgr.log().error("보스 결과 표시 실패 {}", e.id, ex);
            }
            e.mgr.detach(e);
            settle(e, info, result, contributions, recorder);
        } finally {
            e.mgr.returnRaid(e);
            if (e.def.isWorld() && hooks != null) hooks.ended(info, result);
        }
        e.mgr.log()
                .info(
                        "보스 조우 종료 {} {} {} ({}ms, {}명, {})",
                        e.def.id(),
                        e.id,
                        result,
                        e.fight.elapsed() * 50L,
                        contributions.size(),
                        cause);
    }

    private void settle(
            Encounter e,
            EncounterInfo info,
            EncounterState result,
            List<Contribution> contributions,
            EncounterRecorder recorder) {
        long durationMs = e.fight.elapsed() * 50L;
        Instant endedAt = Instant.now();
        boolean releaseOnly = false;
        var fishId = e.def.fish();
        if (fishId != null) {
            releaseOnly =
                    api.content()
                            .snapshot()
                            .get(FishDef.TYPE, fishId.id())
                            .map(FishDef::releaseOnly)
                            .orElse(false);
        }
        Bukkit.getPluginManager()
                .callEvent(
                        new BossEncounterEndEvent(
                                info,
                                result,
                                e.def.type(),
                                contributions,
                                fishId,
                                releaseOnly,
                                durationMs,
                                e.def.story()));
        recorder.recordEnd(e, result, endedAt, durationMs, contributions);
        // The result screen and effects are cosmetic, so an exception there must not block rewards
        // or follow-up handling
        try {
            showResult(e, result, contributions);
            playOutro(e, result);
            ClearBonus.apply(e, result);
        } catch (RuntimeException ex) {
            e.mgr.log().error("보스 결과 연출 오류 {}", e.id, ex);
        }
        try {
            e.mgr.rewards()
                    .settle(e, info, result, contributions, durationMs, endedAt, releaseOnly);
        } catch (RuntimeException ex) {
            // The instance return and world boss cleanup hooks must still run so players are not
            // left in the arena
            e.mgr.log().error("보스 보상 정산 오류 {}", e.id, ex);
        }
    }

    /** Clear cutscene (presentation.outro, only when the NPC module is present). */
    void playOutro(Encounter e, EncounterState result) {
        var outro = e.def.presentation().outro();
        if (outro == null
                || result != EncounterState.CLEARED
                || !Bukkit.getPluginManager().isPluginEnabled("Harbor-Npc")) {
            return;
        }
        api.service(wiki.creeper.harbor.npc.api.CutsceneService.class)
                .filter(c -> c.exists(outro))
                .ifPresent(
                        c -> {
                            List<Player> players = new ArrayList<>();
                            for (Member m : e.memberList()) {
                                Player p = Bukkit.getPlayer(m.uuid);
                                if (p != null && !m.dropped) {
                                    players.add(p);
                                }
                            }
                            var _ = c.playGroup(players, outro);
                        });
    }

    /**
     * Hoverable result receipt (ranking, contribution). Loot is announced separately in chat when
     * it is delivered.
     */
    void showResult(Encounter e, EncounterState result, List<Contribution> contributions) {
        List<Component> body = new ArrayList<>();
        body.add(
                api.messages()
                        .get(
                                "boss.result." + result.key(),
                                Placeholder.component("boss", e.bossName()),
                                Placeholder.unparsed(
                                        "time",
                                        EncounterManager.formatMs(e.fight.elapsed() * 50L))));
        if (e.catfish.enabled()) {
            body.add(
                    e.msg(
                            "raft.hull",
                            Placeholder.unparsed("hull", String.valueOf(e.fight.hull()))));
            for (Member m : e.memberList()) {
                body.add(
                        e.msg(
                                "raft.stats",
                                Placeholder.unparsed("player", m.name),
                                Placeholder.unparsed("braces", String.valueOf(m.braces)),
                                Placeholder.unparsed("hits", String.valueOf(m.countersLanded)),
                                Placeholder.unparsed("pools", String.valueOf(m.poolsCleared)),
                                Placeholder.unparsed("repairs", String.valueOf(m.repairsMade))));
            }
        }
        int shown = 0;
        Map<UUID, String> names = new HashMap<>();
        for (Member m : e.memberList()) {
            names.put(m.uuid, m.name);
        }
        for (Contribution c : contributions) {
            if (shown++ >= 10) {
                break;
            }
            body.add(
                    api.messages()
                            .get(
                                    "boss.result.line",
                                    Placeholder.unparsed("rank", String.valueOf(c.rank())),
                                    Placeholder.unparsed(
                                            "player", names.getOrDefault(c.player(), "?")),
                                    Placeholder.component(
                                            "role",
                                            api.messages().get("boss.role." + c.role().key())),
                                    Placeholder.unparsed(
                                            "score", String.valueOf(Math.round(c.score() * 100))),
                                    Placeholder.unparsed(
                                            "damage", String.valueOf(Math.round(c.damage()))),
                                    Placeholder.unparsed(
                                            "tension", String.valueOf(Math.round(c.tension()))),
                                    Placeholder.unparsed(
                                            "repair", String.valueOf(Math.round(c.repair()))),
                                    Placeholder.unparsed(
                                            "evasion", String.valueOf(Math.round(c.evasion()))),
                                    Placeholder.unparsed("top", c.top() ? "★" : "")));
        }
        Component title =
                api.messages()
                        .get("boss.result.title", Placeholder.component("boss", e.bossName()));
        List<Player> viewers = e.def.isWorld() ? e.viewers() : e.onlinePlayers();
        for (Player p : viewers) {
            if (e.def.isWorld() && !e.members.containsKey(p.getUniqueId())) {
                continue;
            }
            p.sendMessage(
                    body.getFirst()
                            .appendSpace()
                            .append(
                                    api.messages()
                                            .get("browse.report")
                                            .hoverEvent(
                                                    net.kyori.adventure.text.event.HoverEvent
                                                            .showText(
                                                                    title.appendNewline()
                                                                            .append(
                                                                                    Component.join(
                                                                                            net
                                                                                                    .kyori
                                                                                                    .adventure
                                                                                                    .text
                                                                                                    .JoinConfiguration
                                                                                                    .newlines(),
                                                                                            body))))));
        }
    }
}
