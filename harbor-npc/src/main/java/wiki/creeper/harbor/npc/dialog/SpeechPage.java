package wiki.creeper.harbor.npc.dialog;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.api.SpeechChoice;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Button;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Choose;
import wiki.creeper.harbor.npc.dialog.ActiveSession.CloseButton;
import wiki.creeper.harbor.npc.dialog.ActiveSession.Next;
import wiki.creeper.harbor.npc.dialog.present.Frame;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.DialogEval;

/** The current page of an external NPC speech, and the reply selector for speech bubbles. */
record SpeechPage(
        Component title,
        @Nullable Component body,
        List<Dialogs.Choice> choices,
        List<Button> buttons) {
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
        }

        return new SpeechPage(title, body, choices, buttons);
    }

    static boolean advance(
            HarborApi api,
            Player player,
            ActiveSession s,
            java.util.function.Consumer<Button> onClick) {
        Frame frame = s.frame;
        if (s.buttons.size() == 1
                && (s.buttons.getFirst() instanceof Next
                        || (s.style == DialogStyle.HOLOGRAM
                                && s.buttons.getFirst() instanceof CloseButton))) {
            onClick.accept(s.buttons.getFirst());
            return true;
        }
        if (s.style != DialogStyle.HOLOGRAM || frame == null) return false;
        var theme = ChoiceMenu.Theme.NPC;
        var speech = s.speech;
        if (speech != null && speech.style() != null) {
            if (speech.pages().size() == 1) theme = ChoiceMenu.Theme.REQUESTS;
            else if (speech.choices().size() == 2) theme = ChoiceMenu.Theme.OFFER;
        }
        var line = frame.text();
        ChoiceMenu.show(
                api,
                theme,
                player,
                frame.speaker(),
                line == null ? List.of() : List.of(line),
                frame.choices(),
                frame.onClick());
        return true;
    }
}
