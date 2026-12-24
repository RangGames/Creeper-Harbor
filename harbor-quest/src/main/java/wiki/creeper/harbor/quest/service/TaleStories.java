package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.npc.api.AffinitySource;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.TaleBranch;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.TaleMemory;

/** Resolves an individual player's story without mutating the shared content snapshot. */
public final class TaleStories {
    private TaleStories() {}

    private static @Nullable TaleBranch branch(QuestEngine engine, QuestDef def) {
        if (!def.id().id().path().startsWith(TaleBranch.PREFIX)) return null;
        return engine.snapshot().get(TaleBranch.TYPE, def.id().id()).orElse(null);
    }

    private static int previous(QuestEngine engine, QuestData data, TaleBranch branch) {
        var id = branch.previous();
        if (id == null) return 0;
        var entry = data.entries().get(id);
        if (entry == null || entry.state() != QuestState.COMPLETED) return 0;
        return engine.snapshot()
                .get(TaleBranch.TYPE, id.id())
                .map(old -> TaleMemory.ending(old, entry.progress()))
                .orElse(0);
    }

    static Progress start(QuestEngine engine, QuestDef def, QuestData data, Progress fresh) {
        var story = branch(engine, def);
        if (story == null) return fresh;
        return TaleMemory.start(def, fresh, previous(engine, data, story));
    }

    private static @Nullable Progress accepted(QuestData data, QuestDef def) {
        var entry = data.entries().get(def.id());
        return entry != null && (entry.state().open() || entry.state() == QuestState.COMPLETED)
                ? entry.progress()
                : null;
    }

    private static String suffix(int side) {
        return side == 1 ? "_a" : "_b";
    }

    public static List<String> description(QuestEngine engine, Player player, QuestDef def) {
        var story = branch(engine, def);
        if (story == null) return def.description();
        var data = engine.data(player.getUniqueId());
        var progress = accepted(data, def);
        int prior =
                progress == null ? previous(engine, data, story) : progress.count(TaleMemory.PRIOR);
        var messages = engine.snapshot().single(Messages.TYPE);
        var entry = data.entries().get(def.id());
        if (progress != null && entry != null && entry.state() == QuestState.COMPLETED) {
            int side = TaleMemory.ending(story, progress);
            if (side == 0) return def.description();
            List<String> history = new ArrayList<>();
            if (!def.description().isEmpty()) history.add(def.description().getFirst());
            for (var decision : story.decisions()) {
                int answer = TaleMemory.answer(progress, decision.key());
                if (answer == 0) continue;
                String key =
                        "quest_scene."
                                + def.id().id().path().replace('/', '.')
                                + "."
                                + decision.key()
                                + (answer == 1 ? ".a" : ".b");
                messages.get(key)
                        .ifPresent(
                                value ->
                                        history.add(
                                                QuestEngine.plain(
                                                        engine.api
                                                                .messages()
                                                                .get(
                                                                        "quest_fork.recalled",
                                                                        Placeholder.unparsed(
                                                                                "line", value)))));
            }
            messages.get(story.path() + ".end" + suffix(side))
                    .ifPresent(value -> history.addAll(wrap(value)));
            return history;
        }
        if (prior == 0) return def.description();
        List<String> lines = new ArrayList<>(def.description());
        var text = messages.get(story.path() + ".intro" + suffix(prior));
        text.ifPresent(value -> lines.addAll(Math.min(1, lines.size()), wrap(value)));
        return lines;
    }

    // Follow the existing quest book line width, keeping words together.
    private static List<String> wrap(String text) {
        List<String> result = new ArrayList<>();
        int start = 0;
        while (text.length() - start > 26) {
            int end = text.lastIndexOf(' ', start + 26);
            if (end <= start) break;
            result.add(text.substring(start, end));
            start = end + 1;
        }
        result.add(text.substring(start));
        return result;
    }

    static @Nullable String actionLabel(
            QuestEngine engine, Player player, QuestDef def, Objective objective) {
        if (!objective.key().equals("interlude") && !objective.key().equals("promise")) return null;
        var story = branch(engine, def);
        if (story == null) return null;
        var data = engine.data(player.getUniqueId());
        var progress = accepted(data, def);
        int prior =
                progress == null ? previous(engine, data, story) : progress.count(TaleMemory.PRIOR);
        int side = TaleMemory.route(story, objective.key(), progress, prior);
        if (side == 0) {
            if (objective.key().equals("promise"))
                return engine.snapshot()
                        .single(Messages.TYPE)
                        .get("quest_fork.no_promise")
                        .orElse(null);
            if (progress == null || progress.count(story.decisions().getFirst().key()) == 0)
                return engine.snapshot()
                        .single(Messages.TYPE)
                        .get("quest_fork.pending")
                        .orElse(null);
        }
        return TaleMemory.action(story, objective, side).text();
    }

    static Objective action(QuestEngine engine, QuestDef def, Progress progress, Objective base) {
        var story = branch(engine, def);
        if (story == null) return base;
        int side = TaleMemory.route(story, base.key(), progress, progress.count(TaleMemory.PRIOR));
        return TaleMemory.action(story, base, side);
    }

    static String discovery(QuestEngine engine, QuestDef def, Progress progress, Objective action) {
        var story = branch(engine, def);
        if (story != null) {
            int side =
                    TaleMemory.route(
                            story, action.key(), progress, progress.count(TaleMemory.PRIOR));
            if (side == 2 || action.key().equals("promise"))
                return story.path() + "." + action.key() + suffix(side);
        }
        return QuestScenes.key(def, action) + ".found";
    }

    static void sendEnding(QuestEngine engine, Player player, QuestDef def) {
        var story = branch(engine, def);
        if (story != null) {
            var progress = accepted(engine.data(player.getUniqueId()), def);
            int side = progress == null ? 0 : TaleMemory.ending(story, progress);
            if (side != 0) {
                var messages = engine.api.messages();
                messages.send(
                        player,
                        story.path() + ".outro",
                        Placeholder.component(
                                "line", messages.get(story.path() + ".end" + suffix(side))));
                return;
            }
        }
        String reply = "quest_reply." + def.id().id().path().replace('/', '.');
        if (engine.api.messages().has(reply)) engine.api.messages().send(player, reply);
    }

    /** Called only by the existing paid-grant path, including recovery, never while choosing. */
    static void grant(QuestEngine engine, Player player, QuestDef def, Progress progress) {
        var story = branch(engine, def);
        if (story == null) return;
        for (var reward : TaleMemory.bonuses(story, progress)) {
            var delta =
                    engine.deps
                            .affinity()
                            .add(
                                    player.getUniqueId(),
                                    reward.npc(),
                                    reward.value(),
                                    AffinitySource.QUEST);
            int added = delta.newPoints() - delta.oldPoints();
            if (delta.applied() && added > 0)
                engine.api
                        .messages()
                        .send(
                                player,
                                "quest_fork.gained",
                                Placeholder.component(
                                        "name",
                                        engine.deps.npcs().displayName(player, reward.npc())),
                                Placeholder.unparsed("amount", String.valueOf(added)));
        }
    }
}
