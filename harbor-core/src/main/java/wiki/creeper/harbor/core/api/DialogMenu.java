package wiki.creeper.harbor.core.api;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;

/**
 * A small action list for player-initiated dialogs. Keep every action paired with its label as
 * permissions and page boundaries change. Only the selected action may run on the main thread.
 */
public final class DialogMenu {
    private record Button(Dialogs.Choice choice, Runnable action) {}

    private final HarborApi api;
    private final Player player;
    private final @Nullable String permission;
    private final List<Button> buttons = new ArrayList<>();
    private @Nullable GuideTopic guide;

    /** The guide hint is sent only if this menu reaches the player. */
    public DialogMenu guide(GuideTopic topic) {
        guide = topic;
        return this;
    }

    public DialogMenu(HarborApi api, Player player) {
        this(api, player, null);
    }

    public DialogMenu(HarborApi api, Player player, @Nullable String permission) {
        this.api = api;
        this.player = player;
        this.permission = permission;
    }

    public DialogMenu add(Component label, Runnable action) {
        return add(label, Component.empty(), action);
    }

    public DialogMenu add(Component label, Component tooltip, Runnable action) {
        buttons.add(new Button(new Dialogs.Choice(label, tooltip), action));
        return this;
    }

    /** Center a final close action when the last grid row would otherwise be incomplete. */
    public void closeButton(Component label, int columns) {
        boolean footer = separateClose(buttons.size(), columns);
        buttons.add(new Button(new Dialogs.Choice(label, Component.empty(), footer), () -> {}));
    }

    static boolean separateClose(int actions, int columns) {
        return columns > 1 && actions > 0 && actions % columns == 0;
    }

    private boolean available() {
        return player.isOnline()
                && !api.players().frozen(player.getUniqueId())
                && (permission == null || player.hasPermission(permission));
    }

    public void show(Component title, List<Component> body, int columns) {
        show(title, body, columns, 0);
    }

    /** A picture-backed action needs a click target exactly as wide as its sprite. */
    public void show(Component title, List<Component> body, int columns, int buttonWidth) {
        if (!available()) return;
        if (columns < 1 || columns > 8 || buttons.isEmpty())
            throw new IllegalArgumentException("Invalid dialog layout");
        var options = List.copyOf(buttons);
        int width = buttonWidth == 0 ? 292 / columns - 4 : buttonWidth;
        if (width < 1 || width > (320 - 2 * (columns - 1)) / columns)
            throw new IllegalArgumentException("Invalid dialog button width");
        var dialogs = api.dialogs().afterRegistration();
        var topic = guide;
        if (topic != null) dialogs = dialogs.onShown(() -> api.guide(player, topic));
        dialogs.choose(
                player,
                title,
                List.copyOf(body),
                options.stream().map(Button::choice).toList(),
                columns,
                width,
                index -> {
                    if (index >= 0 && index < options.size() && available())
                        options.get(index).action().run();
                });
    }
}
