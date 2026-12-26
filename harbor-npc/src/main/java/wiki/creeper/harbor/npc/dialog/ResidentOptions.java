package wiki.creeper.harbor.npc.dialog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import wiki.creeper.harbor.npc.api.DialogArgs;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.npc.content.DialogRef;

/**
 * Add social actions to greeting menus only, leaving scripted first meetings and branches intact.
 */
final class ResidentOptions {
    private ResidentOptions() {}

    static DialogDef attach(DialogDef base) {
        var nodes = new LinkedHashMap<>(base.nodes());
        for (var entry : base.entries()) {
            var node = base.nodes().get(entry.node());
            if (node == null) continue;
            var options = new ArrayList<>(node.options());
            if (options.isEmpty() || !options.getLast().label().equals("npc.dialog.option.bye"))
                continue;
            add(options, node, "gift:open", "npc.dialog.option.gift");
            add(options, node, "resident:talk", "resident.story.talk");
            add(options, node, "resident:book", "resident.book");
            nodes.put(
                    node.id(),
                    new DialogDef.Node(
                            node.id(),
                            node.speaker(),
                            node.pages(),
                            options,
                            node.external(),
                            node.style(),
                            node.autoSeconds(),
                            node.pos()));
        }
        return new DialogDef(base.id(), base.entries(), nodes);
    }

    private static void add(
            List<DialogDef.Option> options, DialogDef.Node node, String key, String label) {
        if (options.stream().flatMap(o -> o.actions().stream()).anyMatch(a -> a.key().equals(key)))
            return;
        var action = new DialogRef(key, DialogArgs.EMPTY, node.pos());
        options.add(
                options.size() - 1,
                new DialogDef.Option(label, null, List.of(), List.of(action), null, node.pos()));
    }
}
