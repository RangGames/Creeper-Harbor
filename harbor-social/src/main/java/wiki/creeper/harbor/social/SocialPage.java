package wiki.creeper.harbor.social;

import static wiki.creeper.harbor.social.Social.text;

import java.util.List;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.MessageService;

/** Re-evaluate eligibility on each page change. Never use a list index to commit an action. */
public record SocialPage(int number, int pages, int first, int end) {
    // Four pairs of choices leave room for the current request and the navigation controls.
    private static final int SIZE = 8;

    public static SocialPage of(int size, int requested) {
        return of(size, requested, SIZE);
    }

    public static SocialPage of(int size, int requested, int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("Invalid page size");
        int pages = Math.max(1, Math.ceilDiv(size, capacity));
        int number = Math.clamp(requested, 0, pages - 1);
        int first = number * capacity;
        return new SocialPage(number, pages, first, Math.min(first + capacity, size));
    }

    public void controls(
            DialogMenu menu, MessageService messages, List<Component> body, IntConsumer show) {
        if (pages <= 1) return;
        body.add(messages.get("social_menu.page", text("page", number + 1), text("pages", pages)));
        if (number > 0) menu.add(messages.get("social.prev"), () -> show.accept(number - 1));
        if (number + 1 < pages)
            menu.add(messages.get("social.next"), () -> show.accept(number + 1));
    }
}
