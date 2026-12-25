package wiki.creeper.harbor.npc.dialog.present;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.MessageService;

/** CHAT: chat line + button row. */
final class ChatPresenter implements DialogPresenter {

    private final MessageService messages;
    private final ChatButtons buttons;

    ChatPresenter(MessageService messages, ChatButtons buttons) {
        this.messages = messages;
        this.buttons = buttons;
    }

    @Override
    public void show(Player player, Frame frame) {
        transcript(player, frame);
        buttons.send(player, frame);
    }

    void transcript(Audience player, Frame frame) {
        Component text = frame.text();
        if (text != null && !text.equals(Component.empty())) {
            player.sendMessage(line(frame.speaker(), text));
        }
    }

    Component line(Component speaker, Component text) {
        if (speaker.equals(Component.empty())) return text;
        return messages.get(
                "npc.dialog.style.chat",
                Placeholder.component("speaker", speaker),
                Placeholder.component("text", text));
    }
}
