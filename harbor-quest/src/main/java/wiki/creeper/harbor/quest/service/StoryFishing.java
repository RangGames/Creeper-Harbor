package wiki.creeper.harbor.quest.service;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.fishing.api.event.FishingTargetEvent;
import wiki.creeper.harbor.fishing.api.event.QualityRolledEvent;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.StoryLuck;

/** Assist one eligible objective per fresh roll, respecting tracked quests and delivery stock. */
public final class StoryFishing implements Listener {
    private final QuestEngine engine;
    private final DeliverCheck delivery;

    public StoryFishing(QuestServices services) {
        engine = services.engine();
        delivery = new DeliverCheck(engine);
    }

    private record Goal(QuestEntry entry, FishDef fish, String key, int priority) {}

    private @Nullable Goal goal(Player player, HarborPlayer hp, FishingTargetEvent event) {
        Goal hint = null;
        Goal best = null;
        var tracked = hp.get(QuestEngine.COMPONENT).tracked();
        for (var pair : engine.open(hp)) {
            var def = pair.getKey();
            if (!def.main() && def.type() != QuestType.JOB && def.type() != QuestType.REGION)
                continue;
            var entry = pair.getValue();
            var p = entry.progress();
            var current = QuestMachine.current(def, p);
            for (var o : def.objectives()) {
                var id = o.target().id();
                if (id == null) continue;
                var candidate = engine.snapshot().get(FishDef.TYPE, id);
                if (candidate.isEmpty()) continue;
                var fish = candidate.get();
                if (!StoryLuck.supports(def.type(), def.repeat(), fish.grade())
                        && !(def.type() == QuestType.REGION
                                && fish.id().toString().equals("harbor:fish/rock_mandarin_perch")
                                && def.id().toString().equals("harbor:quest/region/swamp_journal")))
                    continue;
                int caught = p.count(o.key());
                if (o.type().equals("deliver")) {
                    if (def.mode() == ObjectiveMode.SEQUENCE && entry.state() != QuestState.READY)
                        continue;
                    int missing = delivery.plan(player, def).missing().getOrDefault(o.key(), 0);
                    if (missing == 0) continue;
                    caught = Math.max(o.count() - missing, p.count("@landed/" + o.key()));
                    if (caught >= o.count()) continue;
                } else if (!o.type().equals("catch") || !current.contains(o)) continue;
                int priority =
                        StoryLuck.priority(
                                def.id().equals(tracked), def.type(), o.type().equals("deliver"));
                var goal = new Goal(entry, fish, StoryLuck.key(o.key(), caught), priority);
                if (event.accepts(fish)) {
                    if (priority == 0) return goal;
                    if (best == null || priority < best.priority()) best = goal;
                } else if ((fish.region().equals(event.region()) || priority <= 1)
                        && (hint == null || priority < hint.priority())) {
                    hint = goal;
                }
            }
        }
        return best == null ? hint : best;
    }

    @EventHandler
    public void roll(FishingTargetEvent event) {
        if (engine.isViewOnly() || !engine.balance().bool("quest.story_luck.enabled", true)) return;
        Player player = event.getPlayer();
        var found = engine.api.players().get(player.getUniqueId());
        if (found.isEmpty()) return;
        var g = goal(player, found.get(), event);
        if (g == null) return;
        var fish = g.fish();
        if (!event.accepts(fish)) {
            String reason;
            if (!event.region().equals(fish.region())) reason = "region";
            else if (!fish.area().isEmpty()
                    && fish.area().stream().noneMatch(event.areas()::contains)) reason = "area";
            else if (!fish.time().isEmpty() && !fish.time().contains(event.time()))
                reason = "hours";
            else if (!fish.bait().isEmpty()) reason = "bait";
            else if (!fish.weather().isEmpty()) reason = fish.weather().getFirst();
            else reason = "conditions";
            hint(player, g, reason, 0);
            return;
        }
        if (event.fish().grade().isAtLeast(Grade.LEGENDARY)) return;
        int count = g.entry().progress().count(g.key());
        var b = engine.balance();
        boolean perch =
                fish.id().toString().equals("harbor:fish/rock_mandarin_perch")
                        && g.entry().quest().toString().equals("harbor:quest/region/swamp_journal");
        int limit =
                perch
                        ? Math.clamp(b.integer("quest.story_luck.perch_limit", 5), 1, 100)
                        : StoryLuck.limit(b, fish.grade());
        boolean fixedWeather =
                !fish.weather().isEmpty()
                        && Boolean.FALSE.equals(
                                player.getWorld()
                                        .getGameRuleValue(org.bukkit.GameRules.ADVANCE_WEATHER));
        double rescue = StoryLuck.rescue(b, fish.grade(), count);
        boolean goby =
                fish.id().toString().equals("harbor:fish/dock_goby")
                        && g.entry()
                                .quest()
                                .toString()
                                .equals("harbor:quest/region/harbor_tackle_errand");
        if (perch || goby)
            rescue = Math.max(rescue, StoryLuck.regionalChance(b, perch, count, limit));
        if (fixedWeather)
            rescue = Math.max(rescue, b.number("quest.story_luck.weather_chance", 0.1));
        boolean select = ThreadLocalRandom.current().nextDouble() < rescue;
        UUID uuid = player.getUniqueId();
        event.assist(fish, select, () -> bite(uuid, g, limit));
        if (goby || perch) return;
        hint(
                player,
                g,
                count >= limit - 1 ? "guaranteed" : fixedWeather ? "weather" : "valid",
                Math.min(count + 1, limit));
    }

    private void hint(Player player, Goal g, String reason, int number) {
        engine.api
                .ui()
                .actionBar(
                        player,
                        engine.api
                                .messages()
                                .get(
                                        "quest.story_luck." + reason,
                                        Placeholder.unparsed("fish", g.fish().name()),
                                        Placeholder.unparsed(
                                                "hours",
                                                wiki.creeper.harbor.core.api.FishHours.display(
                                                        g.fish().time())),
                                        Placeholder.unparsed("step", Integer.toString(number)),
                                        Placeholder.unparsed(
                                                "limit",
                                                Integer.toString(
                                                        StoryLuck.limit(
                                                                engine.balance(),
                                                                g.fish().grade())))));
    }

    private void bite(UUID uuid, Goal goal, int limit) {
        var found = engine.api.players().get(uuid);
        if (found.isEmpty() || engine.isViewOnly()) return;
        var hp = found.get();
        var data = hp.get(QuestEngine.COMPONENT);
        var e = data.entries().get(goal.entry().quest());
        if (engine.isBusy(uuid)
                || e == null
                || (e.state() != QuestState.ACTIVE && e.state() != QuestState.READY)
                || e.progress().acceptedAt() != goal.entry().progress().acceptedAt()
                || e.progress().index() != goal.entry().progress().index()) return;
        var next = StoryLuck.increment(e.progress(), goal.key(), limit);
        if (next.equals(e.progress())) return;
        var updated = e.withProgress(next);
        engine.put(hp, data.with(updated));
        engine.saveLater(uuid, updated);
    }

    /** Selling or storing a delivery cannot renew its assist budget. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void landed(wiki.creeper.harbor.fishing.api.event.FishCaughtEvent event) {
        if (engine.isViewOnly()
                || event.source() != wiki.creeper.harbor.fishing.api.CatchSource.ROD
                || !engine.balance().bool("quest.story_luck.enabled", true)) return;
        UUID uuid = event.getPlayer().getUniqueId();
        var player = engine.api.players().get(uuid);
        if (player.isEmpty() || engine.isBusy(uuid)) return;
        var hp = player.get();
        for (var pair : engine.open(hp)) {
            var def = pair.getKey();
            var e = pair.getValue();
            if (!StoryLuck.supports(def.type(), def.repeat(), event.fish().grade())) continue;
            if (def.mode() == ObjectiveMode.SEQUENCE && e.state() != QuestState.READY) continue;
            for (var o : def.objectives()) {
                if (!o.type().equals("deliver") || !event.fish().id().id().equals(o.target().id()))
                    continue;
                String key = "@landed/" + o.key();
                var next = StoryLuck.increment(e.progress(), key, o.count());
                if (next.equals(e.progress())) continue;
                var updated = e.withProgress(next);
                engine.put(hp, hp.get(QuestEngine.COMPONENT).with(updated));
                engine.saveLater(uuid, updated);
                break;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void quality(QualityRolledEvent event) {
        if (engine.isViewOnly() || !engine.balance().bool("quest.story_luck.enabled", true)) return;
        var found = engine.api.players().get(event.getPlayer().getUniqueId());
        if (found.isEmpty()) return;
        var hp = found.get();
        for (var pair : engine.open(hp)) {
            var def = pair.getKey();
            if (def.type() != QuestType.JOB) continue;
            var p = pair.getValue().progress();
            for (var o : QuestMachine.current(def, p)) {
                var min = o.qualityMin();
                if (min == null
                        || !o.type().equals("catch")
                        || !event.fish().id().id().equals(o.target().id())) continue;
                if (min.stars()
                                <= engine.balance()
                                        .integer("jobs.quality_cap." + hp.jobTier().level(), 3)
                        && event.quality().stars() < min.stars()
                        && p.count(StoryLuck.key(o.key(), p.count(o.key())))
                                >= StoryLuck.limit(engine.balance(), event.fish().grade()))
                    event.setQuality(min);
            }
        }
    }
}
