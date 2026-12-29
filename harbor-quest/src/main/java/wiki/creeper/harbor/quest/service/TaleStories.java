package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.ClickHints;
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

    /** A missing prior reply is skipped on acceptance and must not lead the preview. */
    public static boolean skipsPromise(QuestEngine engine, Player player, QuestDef def) {
        if (def.objective("promise").isEmpty()) return false;
        var story = branch(engine, def);
        return story != null && previous(engine, engine.data(player.getUniqueId()), story) == 0;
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
            return QuestLines.taleSpeech(
                            visibleDescription(engine, player, def),
                            RegionCoordinates.filter(engine.api, player, intro))
                    .stream()
                    .map(line -> ClickHints.decorate(Component.text(line)))
                    .toList();
        }
        var voice = new QuestExchange(def, messages).voice();
        List<Component> pages = new ArrayList<>();
        for (String line : voice.map(List::of).orElse(visibleDescription(engine, player, def))) {
            for (String page : QuestLines.pages(RegionCoordinates.filter(engine.api, player, line)))
                pages.add(ClickHints.decorate(Component.text(page)));
        }
        return List.copyOf(pages);
    }

    /** Preserve the initial request in the archive as well as in the active journal. */
    public static List<String> description(QuestEngine engine, Player player, QuestDef def) {
        var story = branch(engine, def);
        var desc = visibleDescription(engine, player, def);
        if (story == null) {
            if (def.type().board()) return desc;
            var voice = QuestExchange.read(engine, def).voice();
            List<String> paragraphs = new ArrayList<>();
            voice.filter(v -> !desc.contains(v))
                    .ifPresent(
                            v ->
                                    paragraphs.add(
                                            QuestLines.quoted(
                                                    RegionCoordinates.filter(
                                                            engine.api, player, v))));
            for (var line : desc)
                paragraphs.add(
                        def.main() || voice.isPresent()
                                ? QuestLines.printed(line)
                                : QuestLines.quoted(line));
            return List.copyOf(paragraphs);
        }
        var data = engine.data(player.getUniqueId());
        var progress = accepted(data, def);
        int prior =
                progress == null ? previous(engine, data, story) : progress.count(TaleMemory.PRIOR);
        List<String> paragraphs = new ArrayList<>();
        if (!desc.isEmpty()) paragraphs.add("(" + desc.getFirst() + ")");
        if (prior != 0) {
            engine.snapshot()
                    .single(Messages.TYPE)
                    .get(story.path() + ".intro" + suffix(prior))
                    .ifPresent(
                            line ->
                                    paragraphs.add(
                                            QuestLines.quoted(
                                                    RegionCoordinates.filter(
                                                            engine.api, player, line))));
        }
        if (desc.size() > 1)
            paragraphs.add(QuestLines.quoted(String.join(" ", desc.subList(1, desc.size()))));
        return List.copyOf(paragraphs);
    }

    /** A recorded answer is the only source for a branch. No guessed choices on older saves. */
    static List<String> recalled(Messages messages, QuestDef def, Progress progress, Objective o) {
        int side = TaleMemory.answer(progress, o.key());
        if (side == 0 || progress.count(o.key()) < 1) return List.of();
        String key = QuestScenes.key(def, o);
        var prompt = messages.get(key + ".line");
        var picked = messages.get(key + (side == 1 ? ".a" : ".b"));
        var reply = messages.get(key + ".reply" + suffix(side));
        if (prompt.isEmpty() || picked.isEmpty() || reply.isEmpty()) return List.of();
        return List.of(prompt.get(), picked.get(), reply.get());
    }

    public static List<Component> journal(
            QuestEngine engine, Player player, QuestDef def, QuestState state) {
        var msg = engine.api.messages();
        var messages = engine.snapshot().single(Messages.TYPE);
        var paragraphs = new ArrayList<Component>();
        var exchange = QuestExchange.read(engine, def);
        boolean firstSpeech = true;
        for (String line : description(engine, player, def)) {
            boolean voice = line.startsWith("“");
            var text = journalLine(engine, player, voice ? "voice" : "note", line);
            if (voice && firstSpeech && def.startNpc() != null) {
                firstSpeech = false;
                var speaker = engine.deps.npcs().displayName(player, def.startNpc());
                text =
                        msg.get("quest.read.speaker", Placeholder.component("name", speaker))
                                .append(Component.newline())
                                .append(text);
            }
            paragraphs.add(text);
        }
        if (state == QuestState.AVAILABLE) return List.copyOf(paragraphs);
        var progress = accepted(engine.data(player.getUniqueId()), def);
        if (progress == null) return List.copyOf(paragraphs);
        for (var objective : def.objectives()) {
            var lines = recalled(messages, def, progress, objective);
            if (!lines.isEmpty()) {
                Component speaker =
                        QuestEngine.npcOf(def, objective)
                                .map(id -> engine.deps.npcs().displayName(player, id))
                                .orElse(Component.empty());
                paragraphs.add(
                        msg.get("quest.read.speaker", Placeholder.component("name", speaker))
                                .append(Component.newline())
                                .append(
                                        journalLine(
                                                engine,
                                                player,
                                                "voice",
                                                QuestLines.quoted(lines.get(0)))));
                paragraphs.add(journalLine(engine, player, "you", QuestLines.quoted(lines.get(1))));
                paragraphs.add(
                        journalLine(engine, player, "voice", QuestLines.quoted(lines.get(2))));
            }
            if (objective.type().equals("fieldwork") && progress.count(objective.key()) > 0) {
                var story = branch(engine, def);
                // A skipped promise without a prior answer did not produce a discovery.
                if (objective.key().equals("promise") && progress.count(TaleMemory.PRIOR) == 0)
                    continue;
                if (story != null
                        && objective.key().equals("interlude")
                        && TaleMemory.answer(progress, story.decisions().getFirst().key()) == 0)
                    continue;
                messages.get(discovery(engine, def, progress, objective))
                        .ifPresent(
                                line ->
                                        paragraphs.add(
                                                journalLine(
                                                        engine, player, "note", "(" + line + ")")));
            }
        }
        if (state == QuestState.COMPLETED) {
            var story = branch(engine, def);
            int side = story == null ? 0 : TaleMemory.ending(story, progress);
            Optional<String> ending = Optional.empty();
            if (story != null && side != 0) {
                ending = messages.get(story.path() + ".end" + suffix(side));
            } else if (story == null) {
                ending =
                        exchange.ending()
                                .map(e -> QuestEngine.plain(e.line()))
                                .or(
                                        () ->
                                                messages.get(
                                                        "quest_reply."
                                                                + def.id()
                                                                        .id()
                                                                        .path()
                                                                        .replace('/', '.')));
            }
            if (ending.isPresent()) {
                var text = QuestLines.quoted(ending.get());
                var speaker = def.turnInNpc();
                if (speaker.isPresent()) {
                    paragraphs.add(
                            msg.get(
                                    "quest.read.closing_line",
                                    Placeholder.component(
                                            "name",
                                            engine.deps.npcs().displayName(player, speaker.get())),
                                    Placeholder.component(
                                            "text",
                                            ClickHints.decorate(
                                                    Component.text(
                                                            RegionCoordinates.filter(
                                                                    engine.api, player, text))))));
                } else paragraphs.add(journalLine(engine, player, "voice", text));
            }
        } else if (def.startNpc() != null) {
            exchange.fullHint(def.startNpc())
                    .ifPresent(line -> paragraphs.add(journalLine(engine, player, "hint", line)));
        }
        return List.copyOf(paragraphs);
    }

    private static Component journalLine(
            QuestEngine engine, Player player, String key, String line) {
        var text =
                ClickHints.decorate(
                        Component.text(RegionCoordinates.filter(engine.api, player, line)));
        return engine.api.messages().get("quest.read." + key, Placeholder.component("text", text));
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
