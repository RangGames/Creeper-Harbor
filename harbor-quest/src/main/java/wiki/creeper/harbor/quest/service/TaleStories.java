package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.RegionCoordinates;
import wiki.creeper.harbor.npc.api.AffinitySource;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.CutsceneAt;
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

    public static List<String> visibleDescription(QuestEngine engine, Player player, QuestDef def) {
        return def.description().stream()
                .map(line -> RegionCoordinates.filter(engine.api, player, line))
                .toList();
    }

    /** Only lines addressed to the player belong over the NPC's head. */
    public static List<Component> offer(QuestEngine engine, Player player, QuestDef def) {
        var story = branch(engine, def);
        var messages = engine.snapshot().single(Messages.TYPE);
        if (story != null) {
            int prior = previous(engine, engine.data(player.getUniqueId()), story);
            String intro =
                    prior == 0
                            ? ""
                            : messages.get(story.path() + ".intro" + suffix(prior)).orElse("");
            return QuestLines.taleSpeech(visibleDescription(engine, player, def), intro).stream()
                    .map(line -> (Component) Component.text(line))
                    .toList();
        }
        var voice = new QuestExchange(def, messages).voice();
        List<Component> pages = new ArrayList<>();
        for (String line : voice.map(List::of).orElse(visibleDescription(engine, player, def))) {
            for (String page : QuestLines.pages(RegionCoordinates.filter(engine.api, player, line)))
                pages.add(Component.text(page));
        }
        return List.copyOf(pages);
    }

    public static List<String> description(QuestEngine engine, Player player, QuestDef def) {
        var story = branch(engine, def);
        if (story == null) {
            if (def.type().board()) return visibleDescription(engine, player, def);
            boolean mixed = def.main() || QuestExchange.read(engine, def).voice().isPresent();
            return visibleDescription(engine, player, def).stream()
                    .map(line -> mixed ? QuestLines.printed(line) : QuestLines.quoted(line))
                    .flatMap(line -> QuestLines.wrap(line).stream())
                    .toList();
        }
        var data = engine.data(player.getUniqueId());
        var progress = accepted(data, def);
        int prior =
                progress == null ? previous(engine, data, story) : progress.count(TaleMemory.PRIOR);
        var messages = engine.snapshot().single(Messages.TYPE);
        var entry = data.entries().get(def.id());
        List<String> history = new ArrayList<>();
        var desc = visibleDescription(engine, player, def);
        if (!desc.isEmpty()) history.add("(" + desc.getFirst() + ")");
        if (progress != null
                && entry != null
                && entry.state() == QuestState.COMPLETED
                && TaleMemory.ending(story, progress) != 0) {
            int side = TaleMemory.ending(story, progress);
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
                                                                                "line",
                                                                                QuestLines.quoted(
                                                                                        value))))));
            }
            messages.get(story.path() + ".end" + suffix(side))
                    .ifPresent(value -> history.addAll(QuestLines.wrap(QuestLines.quoted(value))));
            return history;
        }
        if (prior != 0) {
            messages.get(story.path() + ".intro" + suffix(prior))
                    .ifPresent(line -> history.addAll(QuestLines.wrap(QuestLines.quoted(line))));
        }
        if (desc.size() > 1)
            history.addAll(
                    QuestLines.wrap(
                            QuestLines.quoted(String.join(" ", desc.subList(1, desc.size())))));
        return history;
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

    static void sendEnding(QuestEngine engine, Player player, QuestDef def, boolean chat) {
        var story = branch(engine, def);
        if (story != null) {
            var progress = accepted(engine.data(player.getUniqueId()), def);
            int side = progress == null ? 0 : TaleMemory.ending(story, progress);
            if (side != 0) {
                var messages = engine.api.messages();
                Component line = messages.get(story.path() + ".end" + suffix(side));
                var dialogs = engine.deps.dialogs();
                var npc = def.turnInNpc();
                if (npc.isPresent() && !engine.deps.cutscenes().isPlaying(player)) {
                    dialogs.say(player, npc.get(), line, DialogStyle.HOLOGRAM);
                }
                return;
            }
        }
        var ending = QuestExchange.read(engine, def).ending();
        if (ending.isPresent()) {
            // Do not speak over a cinematic or greet a player recovering a payout elsewhere.
            if ((def.cutscene() != null && def.cutsceneAt().kind() == CutsceneAt.Kind.COMPLETE)
                    || engine.deps.cutscenes().isPlaying(player)) return;
            var closing = ending.get();
            double range = engine.balance().number("npc.dialog.option_distance", 6);
            if (engine.deps.npcs().isNear(player, closing.npc(), range)) {
                engine.deps
                        .dialogs()
                        .say(player, closing.npc(), closing.line(), DialogStyle.HOLOGRAM);
            }
            return;
        }
        String reply = "quest_reply." + def.id().id().path().replace('/', '.');
        if (chat
                && engine.api.messages().has(reply)
                && !engine.deps.cutscenes().isPlaying(player)) {
            def.turnInNpc()
                    .ifPresent(
                            npc ->
                                    engine.deps
                                            .dialogs()
                                            .say(
                                                    player,
                                                    npc,
                                                    engine.api.messages().get(reply),
                                                    DialogStyle.HOLOGRAM));
        }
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
