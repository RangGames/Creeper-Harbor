package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.logic.Matchers;
import wiki.creeper.harbor.quest.logic.QuestMachine;

/** Match a missed partner capture to the exact quest attempt held at disconnect. */
final class CatfishQuestCredit implements Listener {
    static final HarborId BOSS = HarborId.parse("boss/swamp_catfish");
    private static final QuestId QUEST = QuestId.parse("quest/main/ch2_the_thing");
    private static final String FLAG = "quest/ch2_catfish_captured";
    private final QuestEngine engine;
    private final Map<UUID, Departure> away = new HashMap<>();

    CatfishQuestCredit(QuestEngine engine) {
        this.engine = engine;
    }

    private record Departure(long acceptedAt, int tick) {}

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        if (!"harbor_raft".equals(p.getWorld().getName())) return;
        UUID id = p.getUniqueId();
        var row = engine.data(id).entry(QUEST).orElse(null);
        if (row == null || row.state() != QuestState.ACTIVE) return;
        var def = engine.def(QUEST).orElse(null);
        if (def == null
                || QuestMachine.current(def, row.progress()).stream()
                        .noneMatch(o -> o.key().equals("boss") && Matchers.matchesId(o, BOSS)))
            return;
        var token = new Departure(row.progress().acceptedAt(), Bukkit.getCurrentTick());
        away.put(id, token);
        long hold =
                Math.max(1L, engine.balance().integer("boss.leave.slot_hold_seconds", 60) * 20L);
        var _ = engine.tasks.later(hold, () -> away.remove(id, token));
    }

    /** Only a successful result naming this participant can issue a receipt. */
    void captured(UUID id) {
        var token = away.remove(id);
        if (token == null || Bukkit.getPlayer(id) != null) return;
        // The season flag outlives both a server transfer and a restart. The acceptance time
        // prevents a late write from completing a later attempt or a different objective.
        var value = Long.toString(token.acceptedAt());
        var _ =
                engine.api
                        .flags()
                        .setPlayer(id, FlagService.Scope.SEASON, FLAG, value)
                        .whenCompleteAsync(
                                (v, error) -> {
                                    if (error != null) {
                                        engine.log.warn("그놈 포획 기록 저장 실패 · {}", id, error);
                                        return;
                                    }
                                    // A reconnect may already have loaded flags while the write was
                                    // in flight.
                                    var p = Bukkit.getPlayer(id);
                                    if (p != null) apply(p, value);
                                },
                                engine.tasks.main());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        var id = p.getUniqueId();
        away.remove(id);
        engine.api.flags().playerValue(id, FLAG).ifPresent(value -> apply(p, value));
    }

    static boolean matches(QuestState state, long acceptedAt, String receipt) {
        return state == QuestState.ACTIVE && Long.toString(acceptedAt).equals(receipt);
    }

    private void apply(Player player, String value) {
        var id = player.getUniqueId();
        var row = engine.data(id).entry(QUEST).orElse(null);
        if (row == null || !matches(row.state(), row.progress().acceptedAt(), value)) return;
        engine.progressWith(
                player,
                "boss",
                (d, o) ->
                        d.id().equals(QUEST)
                                && o.key().equals("boss")
                                && Matchers.matchesId(o, BOSS),
                1,
                false);
    }
}
