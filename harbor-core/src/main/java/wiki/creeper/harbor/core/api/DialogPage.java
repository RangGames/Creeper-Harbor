package wiki.creeper.harbor.core.api;

import java.util.List;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

/** A stable copy of one page, even if the last row disappeared between requests. */
public record DialogPage<T>(List<T> items, int index, int pages) {
    public DialogPage {
        items = List.copyOf(items);
        if (index < 0 || index >= pages) throw new IllegalArgumentException("Invalid dialog page");
    }

    public static <T> DialogPage<T> of(List<T> all, int requested, int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("Invalid page size");
        int pages = Math.max(1, Math.ceilDiv(all.size(), capacity));
        int index = Math.clamp(requested, 0, pages - 1);
        int from = index * capacity;
        return new DialogPage<>(
                all.subList(from, from + Math.min(capacity, all.size() - from)), index, pages);
    }

    public Component title(MessageService messages, Component heading) {
        if (pages == 1) return heading;
        return messages.get(
                "dialog_menu.page",
                Placeholder.component("heading", heading),
                Placeholder.unparsed("current", Integer.toString(index + 1)),
                Placeholder.unparsed("pages", Integer.toString(pages)));
    }

    public void navigation(DialogMenu menu, MessageService messages, IntConsumer open) {
        if (index > 0) menu.add(messages.get("dialog_menu.previous"), () -> open.accept(index - 1));
        if (index + 1 < pages)
            menu.add(messages.get("dialog_menu.next"), () -> open.accept(index + 1));
    }
}
