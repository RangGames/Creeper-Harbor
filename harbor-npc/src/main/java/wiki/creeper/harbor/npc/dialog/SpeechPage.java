package wiki.creeper.harbor.npc.dialog;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.RegionCoordinates;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Button;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Choose;
import wiki.creeper.harbor.npc.dialog.ActiveSession.CloseButton;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Next;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.DialogEval;

/** The current page of an external NPC speech. */
record SpeechPage(
        Component title,
        @Nullable Component body,
        List<Dialogs.Choice> choices,
        List<Button> buttons) {
    SpeechPage {
        choices = List.copyOf(choices);
        buttons = List.copyOf(buttons);
    }

    /** The only clickable action while reading opens the real choices with a fresh nonce. */
    SpeechPage bubble(Component prompt, boolean review) {
        if (body == null
                || buttons.isEmpty()
                || !(buttons.getFirst() instanceof Choose)
                || (review && buttons.size() == 1)) return this;
        var answers = new SpeechPage(title, null, choices, buttons);
        return new SpeechPage(
                title,
                body,
                List.of(new Dialogs.Choice(prompt, Component.empty())),
                List.of(new ActiveSession.Replies(answers)));
    }

    static SpeechPage tree(
            HarborApi api,
            Player player,
            NpcManager npcs,
            ActiveSession s,
            wiki.creeper.harbor.npc.content.DialogDef.Node node,
            List<Dialogs.Choice> choices,
            List<Button> buttons) {
        Component title =
                node.speaker() != null
                        ? MiniMessage.miniMessage().deserialize(node.speaker())
                        : npcs.displayName(player, s.npc);
        Component body =
                node.pages().isEmpty()
                        ? null
                        : api.messages()
                                .get(
                                        node.pages().get(s.page),
                                        Placeholder.unparsed("player", player.getName()));
        if (body != null) body = RegionCoordinates.filter(api, player, body);
        if (body != null && node.pages().get(s.page).endsWith(".scene")) {
            title = Component.empty();
            body =
                    Component.text("(")
                            .append(body)
                            .append(Component.text(")"))
                            .color(net.kyori.adventure.text.format.NamedTextColor.GRAY);
        }
        return new SpeechPage(title, body, choices, buttons);
    }

    static SpeechPage of(
            HarborApi api, Player player, NpcManager npcs, ActiveSession s, Speech speech) {
        int pages = speech.pages().size();
        s.page = DialogEval.clampPage(pages, s.page);
        Component speaker = speech.speaker();
        Component title = speaker != null ? speaker : npcs.displayName(player, s.npc);
        Component body = pages == 0 ? null : speech.pages().get(s.page);
        List<Dialogs.Choice> choices = new ArrayList<>();
        List<Button> buttons = new ArrayList<>();
        if (!DialogEval.optionsOnPage(pages, s.page)) {
            choices.add(
                    new Dialogs.Choice(api.messages().get("npc.dialog.next"), Component.empty()));
            buttons.add(new Next());
        } else if (speech.choices().isEmpty()) {
            choices.add(
                    new Dialogs.Choice(api.messages().get("npc.dialog.close"), Component.empty()));
            buttons.add(new CloseButton());
        } else {
            for (int i = 0; i < speech.choices().size(); i++) {
                SpeechChoice c = speech.choices().get(i);
                choices.add(new Dialogs.Choice(c.label(), c.tooltip()));
                buttons.add(new Choose(i));
            }
            // Keep original answer indices. Going back never invokes the choice callback.
            if (s.page > 0) {
                choices.add(
                        new Dialogs.Choice(
                                api.messages().get("npc.dialog.previous_line"), Component.empty()));
                buttons.add(new ActiveSession.Previous());
            }
        }

        return new SpeechPage(title, body, choices, buttons);
    }
}
