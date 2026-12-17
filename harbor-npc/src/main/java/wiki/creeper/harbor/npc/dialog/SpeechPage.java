package wiki.creeper.harbor.npc.dialog;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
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
}
