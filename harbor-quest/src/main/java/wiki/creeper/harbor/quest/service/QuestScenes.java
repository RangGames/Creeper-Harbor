package wiki.creeper.harbor.quest.service;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.QuestMachine;

/** Optional in-world exchanges. Only the chosen scene advances, after a valid NPC reply. */
final class QuestScenes {
    private final QuestEngine engine;

    QuestScenes(QuestEngine engine) {
        this.engine = engine;
    }

    static String key(QuestDef def, Objective o) {
        if (Lessons.isLesson(def))
            return "quest_lesson."
                    + def.id().id().path().substring(Lessons.PREFIX.length())
                    + "."
                    + o.key();
        return "quest_scene." + def.id().id().path().replace('/', '.') + "." + o.key();
    }

    boolean scripted(QuestDef def, Objective o) {
        return engine.api.messages().has(key(def, o) + ".line");
    }

    private record Scene(QuestDef quest, QuestEntry entry, Objective objective) {}

    boolean open(Player player, HarborPlayer hp, NpcId npc) {
        if (!engine.index(hp).containsKey("talk")) return false;
        var data = hp.get(QuestEngine.COMPONENT);
        Scene selected = null;
        for (var pair : engine.open(hp)) {
            QuestDef def = pair.getKey();
            QuestEntry entry = pair.getValue();
            if (entry.state() != QuestState.ACTIVE || !engine.runsHere(def)) continue;
            for (Objective o : QuestMachine.current(def, entry.progress())) {
                if (!o.type().equals("talk")
                        || o.node() != null
                        || QuestEngine.npcOf(def, o).filter(npc::equals).isEmpty()
                        || !scripted(def, o)) continue;
                if (selected == null || def.id().equals(data.tracked())) {
                    selected = new Scene(def, entry, o);
                }
            }
        }
        if (selected == null) return false;
        show(player, npc, selected);
        return true;
    }

    private void show(Player player, NpcId npc, Scene scene) {
        var messages = engine.api.messages();
        var dialogs = engine.deps.dialogs();
        String path = key(scene.quest(), scene.objective());
        Component line = messages.get(path + ".line");
        Component subject = Component.text(scene.quest().name());
        var choices =
                List.of(
                        new SpeechChoice(messages.get(path + ".a"), subject),
                        new SpeechChoice(messages.get(path + ".b"), subject),
                        SpeechChoice.of(messages.get("quest_scene.other")));
        dialogs.present(
                player,
                npc,
                new Speech(DialogStyle.HOLOGRAM, null, QuestLines.pages(line), choices),
                choice -> {
                    // The NPC service has checked the session nonce, timeout, viewer and distance.
                    if (choice < 0) return;
                    if (choice == 2) {
                        dialogs.open(player, npc);
                        return;
                    }
                    if (choice > 1 || !current(player, scene)) return;
                    if (Lessons.isLesson(scene.quest())
                            && messages.has(path + (choice == 0 ? ".retry_a" : ".retry_b"))) {
                        dialogs.say(
                                player,
                                npc,
                                messages.get(path + (choice == 0 ? ".retry_a" : ".retry_b")),
                                DialogStyle.HOLOGRAM);
                        return;
                    }
                    if (!engine.progressor()
                            .answer(
                                    player,
                                    scene.quest().id(),
                                    scene.objective().key(),
                                    choice + 1)) return;
                    Component reply = messages.get(path + (choice == 0 ? ".reply_a" : ".reply_b"));
                    var answer =
                            messages.get(
                                    "quest_scene.you",
                                    Placeholder.component("line", choices.get(choice).label()));
                    player.sendMessage(answer);
                    engine.api.ui().actionBar(player, answer);
                    dialogs.sayWithChat(
                            player,
                            npc,
                            reply,
                            messages.get(
                                    "quest_scene.reply",
                                    Placeholder.component(
                                            "speaker", engine.deps.npcs().displayName(player, npc)),
                                    Placeholder.component("line", reply)));
                    // A closing exchange takes place at the actual recipient. Use the ordinary
                    // payout path.
                    if (scene.objective().key().equals("home")
                            && scene.quest().turnInNpc().filter(npc::equals).isPresent()
                            && engine.state(player.getUniqueId(), scene.quest().id())
                                    == QuestState.READY) {
                        var _ = engine.turnIn(player, scene.quest().id());
                    }
                });
    }

    private boolean current(Player player, Scene scene) {
        var hp = engine.api.players().get(player.getUniqueId());
        if (player.isDead() || hp.isEmpty() || engine.deps.npcs().busyReason(player).isPresent())
            return false;
        // A new acceptance, progress, or content reload invalidates a still visible choice.
        return scene.entry()
                        .equals(
                                hp.get()
                                        .get(QuestEngine.COMPONENT)
                                        .entries()
                                        .get(scene.quest().id()))
                && engine.def(scene.quest().id()).filter(scene.quest()::equals).isPresent();
    }
}
