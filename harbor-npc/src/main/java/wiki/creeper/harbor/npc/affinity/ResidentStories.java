package wiki.creeper.harbor.npc.affinity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.npc.content.ResidentDef;
import wiki.creeper.harbor.npc.entity.NpcManager;

/** A conversation per relationship milestone. Replays never overwrite the first reply. */
final class ResidentStories {
    private final HarborApi api;
    private final NpcManager npcs;
    private final DialogService dialogs;
    private final AffinityManager affinity;
    private final ResidentMemory memory;

    ResidentStories(
            HarborApi api,
            NpcManager npcs,
            DialogService dialogs,
            AffinityManager affinity,
            ResidentMemory memory) {
        this.api = api;
        this.npcs = npcs;
        this.dialogs = dialogs;
        this.affinity = affinity;
        this.memory = memory;
    }

    /** Keep connected episodes in sequence even when a veteran already has all four levels. */
    static List<Integer> available(int level, IntPredicate read) {
        List<Integer> results = new ArrayList<>();
        for (int i = 1; i <= ResidentDef.STORIES; i++) {
            if (read.test(i)) results.add(i);
            else {
                if (level >= i) results.add(i);
                break;
            }
        }
        results.sort(Comparator.reverseOrder());
        return List.copyOf(results);
    }

    private List<Integer> available(Player p, NpcId id) {
        return available(
                affinity.level(p.getUniqueId(), id),
                i -> memory.choice(p.getUniqueId(), id, i).isPresent());
    }

    List<Component> notes(Player p, NpcId id) {
        var msg = api.messages();
        List<Component> lore = new ArrayList<>();
        var profile = affinity.profile(id).orElse(null);
        if (profile == null) return List.of(msg.get("resident.come_closer"));
        var levels = affinity.levels(id);
        for (int i = 1; i <= ResidentDef.STORIES && i < levels.size(); i++) {
            var answer = memory.choice(p.getUniqueId(), id, i);
            if (answer.isPresent()) {
                String root = profile.lines() + ".story." + i + ".";
                lore.add(msg.get(root + "ask"));
                lore.add(
                        msg.get(
                                "resident.story.saved",
                                Placeholder.component("answer", msg.get(root + answer.get()))));
            } else {
                var next = levels.get(i);
                int left = next.points() - affinity.points(p.getUniqueId(), id);
                if (left > 0)
                    lore.add(
                            msg.get(
                                    "resident.story.locked",
                                    Placeholder.unparsed("level", next.name()),
                                    Placeholder.unparsed("points", Integer.toString(left))));
                else lore.add(msg.get("resident.story.new"));
                break;
            }
        }
        lore.add(msg.get("resident.story.near"));
        return lore;
    }

    void open(Player p, NpcId id) {
        var npc = npcs.def(id).orElse(null);
        var profile = affinity.profile(id).orElse(null);
        if (npc == null
                || profile == null
                || !npcs.isNear(p, id, affinity.balance().optionDistance())) return;
        affinity.greet(p, npc);
        var msg = api.messages();
        String hello =
                profile.lines()
                        + ((api.time().gameDay().toEpochDay() + id.hashCode()) % 2 == 0
                                ? ".hello_a"
                                : ".hello_b");
        var topics = available(p, id);
        List<SpeechChoice> choices = new ArrayList<>();
        for (int i : topics) {
            var read = memory.choice(p.getUniqueId(), id, i);
            String root = profile.lines() + ".story." + i + ".";
            choices.add(
                    new SpeechChoice(
                            msg.get(root + "ask"),
                            read.map(
                                            a ->
                                                    msg.get(
                                                            "resident.story.saved",
                                                            Placeholder.component(
                                                                    "answer", msg.get(root + a))))
                                    .orElseGet(() -> msg.get("resident.story.new"))));
        }
        var notes = notes(p, id);
        choices.add(
                new SpeechChoice(
                        msg.get("resident.book"),
                        topics.isEmpty() ? notes.getFirst() : Component.empty()));
        boolean gift = affinity.giftsLeft(p, npc, api.time().gameDay()) > 0;
        if (gift) choices.add(SpeechChoice.of(msg.get("npc.dialog.option.gift")));
        choices.add(SpeechChoice.of(msg.get("resident.back_talk")));
        say(
                p,
                id,
                msg.get(hello),
                choices,
                choice -> {
                    if (choice < 0) return;
                    if (choice < topics.size()) share(p, id, profile, topics.get(choice));
                    else if (choice == topics.size()) affinity.book().profile(p, id);
                    else if (gift && choice == topics.size() + 1) {
                        if (affinity.openGift(p, id) instanceof ActionResult.Fail fail) {
                            var reason = fail.messageKey();
                            if (reason != null) msg.send(p, reason);
                        }
                    } else dialogs.open(p, id);
                });
    }

    private void share(Player p, NpcId id, ResidentDef resident, int episode) {
        if (!available(p, id).contains(episode)
                || !resident.equals(affinity.profile(id).orElse(null))) return;
        String root = resident.lines() + ".story." + episode + ".";
        var msg = api.messages();
        var first = memory.choice(p.getUniqueId(), id, episode);
        List<SpeechChoice> replies = new ArrayList<>();
        for (String key : List.of("a", "b")) {
            replies.add(
                    new SpeechChoice(
                            msg.get(root + key),
                            first.filter(key::equals).isPresent()
                                    ? msg.get("resident.story.previous")
                                    : Component.empty()));
        }
        say(
                p,
                id,
                msg.get(root + "line"),
                replies,
                choice -> {
                    if ((choice != 0 && choice != 1)
                            || !resident.equals(affinity.profile(id).orElse(null))) return;
                    String key = choice == 0 ? "a" : "b";
                    memory.answer(p.getUniqueId(), id, episode, key);
                    say(
                            p,
                            id,
                            msg.get(root + "reply_" + key),
                            List.of(
                                    SpeechChoice.of(msg.get("resident.story.more")),
                                    SpeechChoice.of(msg.get("resident.back_talk"))),
                            next -> {
                                if (next == 0) open(p, id);
                                if (next == 1) dialogs.open(p, id);
                            });
                });
    }

    private void say(
            Player p, NpcId npc, Component line, List<SpeechChoice> options, IntConsumer action) {
        dialogs.present(p, npc, new Speech(null, null, List.of(line), options), action);
    }
}
