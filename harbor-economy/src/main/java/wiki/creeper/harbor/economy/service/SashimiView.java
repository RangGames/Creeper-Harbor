package wiki.creeper.harbor.economy.service;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.*;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.MessageService;

final class SashimiView {
    private SashimiView() {}

    static Component prompt(Sashimi s, MessageService messages) {
        if (s.complete())
            return messages.get(
                    "sashimi.complete",
                    unparsed("score", String.valueOf(s.score())),
                    unparsed("widths", s.slice(0) + " · " + s.slice(1) + " · " + s.slice(2)));
        if (s.showingResult())
            return messages.get(
                    "sashimi.result",
                    component("comment", messages.get("sashimi." + s.feedback)),
                    unparsed("score", String.valueOf(s.lastScore)));
        var piece = unparsed("piece", String.valueOf(s.count + 1));
        if (s.drawing())
            return messages.get(
                    "sashimi.draw",
                    piece,
                    unparsed("depth", String.valueOf(s.depth())),
                    unparsed("stop", String.valueOf(s.stop())));
        return messages.get(
                "sashimi.ready",
                piece,
                unparsed("goal", String.valueOf(s.target())),
                unparsed("width", String.valueOf(s.width)));
    }

    static void show(Player player, Sashimi s, MessageService messages) {
        player.showTitle(SashimiBoard.title(s));
        player.sendActionBar(prompt(s, messages));
    }
}
