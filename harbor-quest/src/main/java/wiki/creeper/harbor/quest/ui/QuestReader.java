package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.MenuLore;

/** Paginate wrapped body lines, independently of the number of actions on the screen. */
final class QuestReader {
    // Page budget: leave room for three rows of actions at the smallest GUI height.
    static final int ROWS = 10;

    record Action(Component label, Component hint, Runnable handler) {
        Action(Component label, Runnable handler) {
            this(label, Component.empty(), handler);
        }

        Dialogs.Choice button() {
            return new Dialogs.Choice(label, hint);
        }
    }

    private final HarborApi api;
    private final Player player;
    private final Component title;
    private final List<List<Component>> pages;
    private final List<Action> actions;

    QuestReader(
            HarborApi api,
            Player player,
            Component title,
            List<Component> body,
            List<Action> actions) {
        this.api = api;
        this.player = player;
        this.title = title;
        this.pages = paginate(body);
        this.actions = List.copyOf(actions);
    }

    /** Preserve short paragraphs as a unit, but let a single long one span any number of pages. */
    static List<List<Component>> paginate(List<Component> body) {
        List<List<Component>> pages = new ArrayList<>();
        List<Component> page = new ArrayList<>();
        boolean gap = false;
        for (Component paragraph : body) {
            if (paragraph.equals(Component.empty())) {
                gap = !page.isEmpty();
                continue;
            }
            var lines = MenuLore.tidy(List.of(paragraph));
            if (lines.isEmpty()) continue;
            if (!page.isEmpty()
                    && page.size() + (gap ? 1 : 0) + lines.size() > ROWS
                    && (gap || lines.size() <= ROWS)) {
                pages.add(List.copyOf(page));
                page.clear();
            }
            if (gap && !page.isEmpty()) page.add(Component.empty());
            gap = false;
            for (var line : lines) {
                if (page.size() == ROWS) {
                    pages.add(List.copyOf(page));
                    page.clear();
                }
                page.add(line);
            }
        }
        if (!page.isEmpty() || pages.isEmpty()) pages.add(List.copyOf(page));
        return List.copyOf(pages);
    }

    /** The final action always leaves the reader. Keep page turns in fixed columns. */
    static List<Action> buttons(
            List<Action> actions, int index, int pages, Action previous, Action next) {
        if (pages == 1) return actions;
        var buttons = new ArrayList<>(actions);
        var leave = buttons.removeLast();
        if (index > 0 && index + 1 < pages) buttons.add(leave);
        buttons.addFirst(index + 1 < pages ? next : leave);
        buttons.addFirst(index > 0 ? previous : leave);
        return List.copyOf(buttons);
    }

    void open() {
        open(0);
    }

    private void open(int index) {
        var msg = api.messages();
        var buttons =
                buttons(
                        actions,
                        index,
                        pages.size(),
                        new Action(msg.get("quest.menu.previous"), () -> open(index - 1)),
                        new Action(msg.get("quest.menu.next"), () -> open(index + 1)));
        Component heading = title;
        if (pages.size() > 1) {
            heading =
                    heading.append(
                            msg.get(
                                    "quest.read.page",
                                    Placeholder.unparsed("page", String.valueOf(index + 1)),
                                    Placeholder.unparsed("pages", String.valueOf(pages.size()))));
        }
        // Paper callbacks are single-use per button. Only one action may leave this page.
        var selected = new AtomicBoolean();
        api.dialogs()
                .afterRegistration()
                .choose(
                        player,
                        heading,
                        pages.get(index),
                        buttons.stream().map(Action::button).toList(),
                        Math.min(2, buttons.size()),
                        116,
                        choice -> {
                            if (choice >= 0
                                    && choice < buttons.size()
                                    && selected.compareAndSet(false, true))
                                buttons.get(choice).handler().run();
                        });
    }
}
