package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.GlyphText;

/** Turns the active server's authored journey links into dialog buttons, in display order. */
record JourneyLinks(Component body, List<Link> links) {
    record Link(String command, Component label) {}

    private record Rendered(Component part, boolean prose) {}

    private static String plain(Component part) {
        return PlainTextComponentSerializer.plainText().serialize(part);
    }

    /**
     * Read commands only from the template. Runtime values are unparsed components, never source.
     * The normal chat renderer wraps commands in opaque callbacks, so its output cannot be used to
     * discover the destinations. No run-command event is sent to the dialog client.
     */
    static JourneyLinks read(String template, TagResolver... values) {
        Component rendered =
                MiniMessage.miniMessage().deserialize(ClickHints.template(template), values);
        List<Link> links = new ArrayList<>();
        var body = visit(rendered, NamedTextColor.AQUA, links);
        return new JourneyLinks(body.prose() ? body.part() : Component.empty(), List.copyOf(links));
    }

    private static Rendered visit(Component part, TextColor inherited, List<Link> links) {
        TextColor own = part.color();
        TextColor color = own == null ? inherited : own;
        var event = part.clickEvent();
        if (event != null
                && event.action().equals(ClickEvent.Action.RUN_COMMAND)
                && event.payload() instanceof ClickEvent.Payload.Text text) {
            String value = text.value();
            String line = value.startsWith("/") ? value.substring(1) : value;
            String name = plain(part).strip();
            if (name.startsWith("[") && name.endsWith("]"))
                name = name.substring(1, name.length() - 1).strip();
            if (!line.isBlank()
                    && !line.startsWith("/")
                    && !name.isBlank()
                    && line.chars().noneMatch(Character::isISOControl)) {
                Component label = Component.text(name, color);
                links.add(new Link(line, label));
                return new Rendered(label, false);
            }
        }
        var ownText = part.clickEvent(null).children(List.of());
        boolean prose = !plain(ownText).isBlank();
        var children = new ArrayList<Component>();
        for (var child : part.children()) {
            var result = visit(child, color, links);
            children.add(result.part());
            prose |= result.prose();
        }
        return new Rendered(ownText.children(children), prose);
    }

    /** The full text remains available on hover even for long quest and resident names. */
    static Component fit(Component label, int columns) {
        int max = 292 / columns - 16;
        if (GlyphText.width(label) <= max) return label;
        String text = plain(label);
        float width = GlyphText.advance('…');
        int end = 0;
        while (end < text.length()) {
            int cp = text.codePointAt(end);
            width += GlyphText.advance(cp);
            if (width > max) break;
            end += Character.charCount(cp);
        }
        return Component.text(text.substring(0, end).stripTrailing() + "…").color(label.color());
    }
}
