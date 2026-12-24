package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.FieldGesture;
import wiki.creeper.harbor.quest.logic.FieldGesture.Signal;
import wiki.creeper.harbor.quest.logic.QuestMachine;

/** Player-local, non-destructive gestures near a quest contact or workbench. */
final class Fieldwork {
    private static final double RANGE = 5;
    private final QuestEngine engine;
    private final Map<UUID, Attempt> attempts = new HashMap<>();

    private static final class Attempt {
        final QuestDef def;
        final QuestEntry entry;
        final Objective objective;
        final FieldGesture input = new FieldGesture();
        @Nullable Signal shown;
        int lastHint;
        int shownTaps;

        Attempt(QuestDef def, QuestEntry entry, Objective objective) {
            this.def = def;
            this.entry = entry;
            this.objective = objective;
        }
    }

    Fieldwork(QuestEngine engine) {
        this.engine = engine;
    }

    void forget(UUID id) {
        attempts.remove(id);
    }

    private boolean eligible(Player player) {
        UUID id = player.getUniqueId();
        return !player.isDead()
                && !engine.api.players().frozen(id)
                && !engine.deps.fishing().isFishing(id)
                && !engine.deps.cutscenes().isPlaying(player)
                && !engine.tracker().guides.fighting(id)
                && engine.deps.dialogs().session(player).isEmpty();
    }

    private boolean near(Player player, QuestDef def, Objective objective) {
        var site = engine.tracker().location(player, def, objective);
        return site != null
                && site.getWorld().equals(player.getWorld())
                && site.distanceSquared(java.util.Objects.requireNonNull(player.getLocation()))
                        <= RANGE * RANGE;
    }

    /** Only scan the current fieldwork objectives. A tracked quest wins at a shared workbench. */
    private @Nullable Attempt select(Player player, HarborPlayer hp) {
        var data = hp.get(QuestEngine.COMPONENT);
        var ids = engine.index(hp).get("fieldwork");
        if (ids == null || !eligible(player)) return null;
        Attempt current = attempts.get(hp.uuid());
        Attempt best = null;
        for (var id : ids) {
            var quest = engine.def(id);
            QuestEntry entry = data.entries().get(id);
            if (quest.isEmpty() || entry == null || entry.state() != QuestState.ACTIVE) continue;
            var def = quest.get();
            if (!engine.runsHere(def)) continue;
            for (var base : QuestMachine.current(def, entry.progress())) {
                var objective = TaleStories.action(engine, def, entry.progress(), base);
                if (!objective.type().equals("fieldwork") || !near(player, def, objective))
                    continue;
                Attempt next =
                        current != null
                                        && current.entry.equals(entry)
                                        && current.def.equals(def)
                                        && current.objective.equals(objective)
                                ? current
                                : new Attempt(def, entry, objective);
                if (id.equals(data.tracked())) return next;
                if (best == null || id.id().compareTo(best.def.id().id()) < 0) best = next;
            }
        }
        return best;
    }

    void tick() {
        int tick = Bukkit.getCurrentTick();
        for (HarborPlayer hp : engine.api.players().online()) {
            if (!engine.index(hp).containsKey("fieldwork")) {
                forget(hp.uuid());
                continue;
            }
            Player player = Bukkit.getPlayer(hp.uuid());
            if (player == null) {
                forget(hp.uuid());
                continue;
            }
            Attempt a = select(player, hp);
            if (a == null) {
                forget(hp.uuid());
                continue;
            }
            attempts.put(hp.uuid(), a);
            boolean down = java.util.Objects.requireNonNull(player.getLocation()).getPitch() >= 35;
            var signal =
                    a.input.sample(
                            java.util.Objects.requireNonNull(a.objective.target().id()).path(),
                            player.isSneaking(),
                            down,
                            tick);
            update(player, a, signal, tick);
        }
    }

    void tap(Player player) {
        UUID id = player.getUniqueId();
        Attempt a = attempts.get(id);
        if (a == null
                || !java.util.Objects.requireNonNull(a.objective.target().id())
                        .path()
                        .equals("gesture/tap")) return;
        var hp = engine.api.players().get(id);
        if (hp.isEmpty() || select(player, hp.get()) != a) return;
        int tick = Bukkit.getCurrentTick();
        update(player, a, a.input.tap(tick), tick);
    }

    private void update(Player player, Attempt a, Signal signal, int tick) {
        var messages = engine.api.messages();
        if (signal == Signal.DONE) {
            forget(player.getUniqueId());
            engine.progressWith(
                    player,
                    "fieldwork",
                    (def, o) -> def.id().equals(a.def.id()) && o.key().equals(a.objective.key()),
                    1,
                    false);
            String key = TaleStories.discovery(engine, a.def, a.entry.progress(), a.objective);
            if (messages.has(key)) {
                var found = QuestLines.aside(messages.get(key));
                messages.send(
                        player, "quest_scene.discovery", Placeholder.component("line", found));
                engine.api.ui().actionBar(player, found);
            }
            return;
        }
        int interval =
                switch (signal) {
                    case IDLE -> 36;
                    case TAP -> 12;
                    default -> 4;
                };
        if (a.shown == signal
                && tick - a.lastHint < interval
                && (signal != Signal.TAP || a.shownTaps == a.input.value())) return;
        if (signal == Signal.TAP) a.shownTaps = a.input.value();
        a.shown = signal;
        a.lastHint = tick;
        String key =
                switch (signal) {
                    case IDLE -> "hint";
                    case LOOK -> "looking";
                    case TAP -> "striking";
                    case HOLD -> "hold";
                    case RELEASE -> "release";
                    case RETRY -> "retry";
                    case DONE -> throw new IllegalStateException();
                };
        engine.api
                .ui()
                .actionBar(
                        player,
                        QuestLines.aside(
                                messages.get(
                                        "quest_scene." + key,
                                        Placeholder.unparsed(
                                                "task",
                                                engine.objectiveText(player, a.def, a.objective)),
                                        Placeholder.unparsed(
                                                "count", String.valueOf(a.input.value())),
                                        Placeholder.unparsed(
                                                "percent",
                                                String.valueOf(
                                                        a.input.value()
                                                                * 100
                                                                / FieldGesture.LOOK_TICKS)))));
    }
}
