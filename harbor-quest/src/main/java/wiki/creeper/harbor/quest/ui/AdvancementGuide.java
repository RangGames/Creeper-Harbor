package wiki.creeper.harbor.quest.ui;

import com.mojang.brigadier.Command;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Optional;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestServices;

/** Show live requirements and route through the normal NPC, never accept or turn in remotely. */
record AdvancementGuide(HarborApi api, QuestServices services) {
    void register(Commands commands) {
        commands.register(
                Commands.literal("전직")
                        .requires(
                                src ->
                                        src.getExecutor() instanceof Player
                                                && src.getSender().hasPermission("harbor.quest"))
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player player)
                                        show(player, false);
                                    return Command.SINGLE_SUCCESS;
                                })
                        .then(
                                Commands.literal("길찾기")
                                        .executes(
                                                ctx -> {
                                                    if (ctx.getSource().getExecutor()
                                                            instanceof Player player)
                                                        show(player, true);
                                                    return Command.SINGLE_SUCCESS;
                                                }))
                        .build(),
                "전직 시험 조건과 길찾기",
                java.util.List.of());
    }

    private void show(Player player, boolean guide) {
        var hp = api.players().get(player);
        QuestEngine engine = services.engine();
        int tier = hp.jobTier().level();
        var msg = api.messages();
        // A paid advancement interrupted before quest completion must still be reportable.
        QuestDef def =
                engine.open(hp).stream()
                        .filter(
                                e ->
                                        e.getValue().state() == QuestState.READY
                                                && e.getKey().rewards().jobAdvance() > 0
                                                && e.getKey().rewards().jobAdvance() <= tier)
                        .map(java.util.Map.Entry::getKey)
                        .findFirst()
                        .orElseGet(
                                () ->
                                        engine.defs().stream()
                                                .filter(q -> q.rewards().jobAdvance() == tier + 1)
                                                .findFirst()
                                                .orElse(null));
        if (def == null) {
            msg.send(player, tier == 3 ? "quest.job.final_tier" : "quest.job.unavailable");
            return;
        }
        int target = def.rewards().jobAdvance();
        var avail = engine.avail(hp, def);
        var state = engine.visibleState(player, def, avail.state());
        long cost =
                tier >= target
                        ? 0
                        : (long) engine.balance().number("jobs.advance_cost." + target, 0);
        var npc = state.open() ? def.endNpc() : def.startNpc();
        msg.send(
                player,
                tier >= target ? "quest.job.paid_summary" : "quest.job.summary",
                Placeholder.unparsed("name", def.name()),
                Placeholder.unparsed("level", String.valueOf(def.requires().level())),
                Placeholder.unparsed("current", String.valueOf(hp.level())),
                Placeholder.unparsed("cost", String.valueOf(cost)),
                Placeholder.unparsed("balance", String.valueOf(hp.balance(Currency.GOLD))));
        if (def.requires().week() > 0)
            msg.send(
                    player,
                    "quest.job.week",
                    Placeholder.unparsed("week", String.valueOf(def.requires().week())));
        var counts =
                engine.visibleCounts(
                        player,
                        def,
                        Optional.ofNullable(engine.data(hp.uuid()).entries().get(def.id()))
                                .map(QuestEntry::progress));
        for (var o : def.objectives()) {
            int count = counts.getOrDefault(o.key(), 0);
            msg.send(
                    player,
                    count >= o.count() ? "quest.job.goal_done" : "quest.job.goal",
                    Placeholder.unparsed("goal", engine.objectiveText(player, def, o)),
                    Placeholder.unparsed("count", String.valueOf(count)),
                    Placeholder.unparsed("total", String.valueOf(o.count())));
        }
        if (!engine.runsHere(def)) {
            msg.send(player, "quest.main_only");
            return;
        }
        if (!state.open() && state != QuestState.AVAILABLE) {
            engine.explainLocked(player, def, avail);
            return;
        }
        if (npc != null) {
            msg.send(
                    player,
                    switch (state) {
                        case AVAILABLE -> "quest.job.accept";
                        case READY -> tier >= target ? "quest.job.paid_report" : "quest.job.report";
                        default -> "quest.job.progress";
                    },
                    Placeholder.component("npc", services.npcName(player, npc)));
        }
        if (guide) {
            if (state == QuestState.AVAILABLE) engine.guideOffer(player, def);
            else if (state == QuestState.ACTIVE || state == QuestState.READY)
                engine.track(player, def.id());
        }
    }
}
