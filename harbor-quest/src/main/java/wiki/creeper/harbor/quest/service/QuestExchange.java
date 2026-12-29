package wiki.creeper.harbor.quest.service;

import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.quest.content.QuestDef;

/** Optional lines for one request. A question is conversational and never changes progress. */
public final class QuestExchange {
    public record Question(Component label, List<Component> answer) {}

    public record Closing(NpcId npc, Component line) {}

    private final QuestDef def;
    private final Messages messages;
    private final String prefix;

    QuestExchange(QuestDef def, Messages messages) {
        this.def = def;
        this.messages = messages;
        this.prefix = "quest_exchange." + def.id().id().path().replace('/', '.') + ".";
    }

    public static QuestExchange read(QuestEngine engine, QuestDef def) {
        return new QuestExchange(def, engine.snapshot().single(Messages.TYPE));
    }

    private Optional<String> line(String key) {
        if (QuestLines.tale(def)) return Optional.empty();
        return messages.get(prefix + key).map(String::strip).filter(s -> !s.isEmpty());
    }

    Optional<String> voice() {
        return messages.get(QuestLines.voiceKey(def))
                .filter(s -> !s.isBlank())
                .or(() -> line("voice"));
    }

    public Optional<Question> question(NpcId npc) {
        if (!npc.equals(def.startNpc())) return Optional.empty();
        var ask = line("ask");
        var answer = line("answer");
        if (ask.isEmpty() || answer.isEmpty()) return Optional.empty();
        return Optional.of(new Question(Component.text(ask.get()), pages(answer.get())));
    }

    Optional<String> fullHint(NpcId npc) {
        return npc.equals(def.startNpc()) ? line("hint") : Optional.empty();
    }

    public Optional<List<Component>> hint(NpcId npc) {
        return hint(npc, java.util.function.UnaryOperator.identity());
    }

    public Optional<List<Component>> hint(
            NpcId npc, java.util.function.UnaryOperator<String> display) {
        return fullHint(npc).map(display).map(QuestExchange::pages);
    }

    Optional<Closing> ending() {
        return line("ending")
                .flatMap(
                        text -> def.turnInNpc().map(npc -> new Closing(npc, Component.text(text))));
    }

    private static List<Component> pages(String text) {
        return QuestLines.pages(text).stream().<Component>map(Component::text).toList();
    }
}
