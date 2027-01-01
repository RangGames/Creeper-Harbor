package wiki.creeper.harbor.core.message;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.core.api.DecisionButton;
import wiki.creeper.harbor.core.api.DialogHeader;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.message.DialogReplies.Ticket;
import wiki.creeper.harbor.core.task.Tasks;

/** Paper Dialog API wrapper. If the API changes, only this class needs fixing. */
@SuppressWarnings("UnstableApiUsage")
public final class DialogManager implements Dialogs, Listener {

    // Paper stores callbacks until their timeout. Store only the ticket and index there.
    // A foreign click cannot consume the intended player's answer; the first valid answer
    // atomically invalidates all sibling actions and releases the screen's captured state.
    private static final ClickCallback.Options CALLBACK =
            ClickCallback.Options.builder()
                    .uses(ClickCallback.UNLIMITED_USES)
                    .lifetime(DialogReplies.LIFETIME)
                    .build();

    private final Tasks tasks;
    private final boolean buffered;
    private final DialogReplies replies;
    private final Runnable shown;

    public DialogManager(Tasks tasks) {
        this.tasks = tasks;
        buffered = false;
        shown = () -> {};
        replies = new DialogReplies();
        var _ = tasks.timer(1200, 1200, replies::prune);
    }

    private DialogManager(DialogManager parent, boolean buffered, Runnable shown) {
        tasks = parent.tasks;
        this.buffered = buffered;
        this.shown = shown;
        replies = parent.replies;
        frozen = id -> parent.frozen.test(id);
    }

    @Override
    public Dialogs afterRegistration() {
        return buffered ? this : new DialogManager(this, true, shown);
    }

    @Override
    public Dialogs onShown(Runnable action) {
        return new DialogManager(this, buffered, action);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        replies.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void inventoryOpened(InventoryOpenEvent event) {
        replies.forget(event.getPlayer().getUniqueId());
    }

    @Override
    public BooleanSupplier reserve(Player player) {
        var ticket = replies.begin(player.getUniqueId());
        return () -> replies.active(ticket) && player.isOnline() && !frozen.test(ticket.owner());
    }

    private void show(Player player, Dialog dialog, Ticket ticket) {
        UUID id = player.getUniqueId();
        if (!buffered) {
            player.showDialog(dialog);
            shown.run();
            return;
        }
        // Paper enqueues new custom callbacks until its next tick. A local client can
        // otherwise answer a freshly opened command prompt before the callback is active.
        var _ =
                tasks.later(
                        1,
                        () -> {
                            if (!replies.active(ticket)) return;
                            if (player.isOnline() && !frozen.test(id)) {
                                player.showDialog(dialog);
                                shown.run();
                            }
                        });
    }

    private volatile Predicate<UUID> frozen = uuid -> false;

    /**
     * Check for players whose server-transfer snapshot has been taken (PlayerManager.frozen). Set
     * at Core startup.
     */
    public void setFrozen(Predicate<UUID> frozen) {
        this.frozen = frozen;
    }

    private DialogAction action(Ticket ticket, int index, boolean input) {
        return DialogAction.customClick(
                (response, audience) -> {
                    String value = input ? response.getText(INPUT_KEY) : null;
                    answer(ticket, audience, index, value == null ? "" : value.strip());
                },
                CALLBACK);
    }

    private void answer(Ticket ticket, Audience audience, int index, String value) {
        if (!(audience instanceof Player sender) || !ticket.owner().equals(sender.getUniqueId()))
            return;
        tasks.main()
                .execute(
                        () -> {
                            // Never commit a trade, party change or other answer after a transfer
                            // snapshot.
                            if (sender.isOnline() && !frozen.test(ticket.owner()))
                                replies.answer(ticket, sender.getUniqueId(), index, value);
                        });
    }

    @Override
    public void notice(Player player, Component title, List<Component> body) {
        Ticket ticket = replies.begin(player.getUniqueId());
        Dialog dialog =
                Dialog.create(
                        factory ->
                                factory.empty().base(base(title, body)).type(DialogType.notice()));
        show(player, dialog, ticket);
    }

    @Override
    public void notice(
            Player player,
            Component title,
            List<Component> body,
            Component button,
            Runnable pressed) {
        Ticket ticket = replies.begin(player.getUniqueId(), (_, _) -> pressed.run());
        ActionButton ok =
                ActionButton.builder(DialogStyle.button(button))
                        .action(action(ticket, 0, false))
                        .build();
        Dialog dialog =
                Dialog.create(
                        factory ->
                                factory.empty()
                                        .base(base(title, body))
                                        .type(DialogType.notice(ok)));
        show(player, dialog, ticket);
    }

    @Override
    public void confirm(
            Player player,
            Component title,
            List<Component> body,
            Component yes,
            Component no,
            Consumer<Boolean> result) {
        Ticket ticket =
                replies.begin(player.getUniqueId(), (index, _) -> result.accept(index == 0));
        ActionButton yesButton =
                ActionButton.builder(DecisionButton.face(DialogStyle.button(yes), 150, true))
                        .action(action(ticket, 0, false))
                        .build();
        ActionButton noButton =
                ActionButton.builder(DecisionButton.face(DialogStyle.button(no), 150, false))
                        .action(action(ticket, 1, false))
                        .build();
        Dialog dialog =
                Dialog.create(
                        factory ->
                                factory.empty()
                                        .base(base(title, body))
                                        .type(DialogType.confirmation(yesButton, noButton)));
        show(player, dialog, ticket);
    }

    @Override
    public void choose(
            Player player,
            Component title,
            List<Component> body,
            List<Choice> choices,
            int columns,
            Consumer<Integer> result) {
        choose(player, title, body, choices, columns, 0, result);
    }

    @Override
    public void choose(
            Player player,
            Component title,
            List<Component> body,
            List<Choice> choices,
            int columns,
            int buttonWidth,
            Consumer<Integer> result) {
        Ticket ticket = replies.begin(player.getUniqueId(), (index, _) -> result.accept(index));
        int width = buttonWidth > 0 ? Math.clamp(buttonWidth, 1, 1024) : 150;
        List<ActionButton> buttons = new ArrayList<>();
        for (int i = 0; i < choices.size(); i++) {
            int index = i;
            Choice choice = choices.get(i);
            var builder =
                    ActionButton.builder(
                            DecisionButton.choice(DialogStyle.button(choice.label()), width));
            if (!choice.tooltip().equals(Component.empty())) builder.tooltip(choice.tooltip());
            // The client can open a URL directly from a button, without a server round trip.
            var click = choice.label().clickEvent();
            var action =
                    click != null && click.action().equals(ClickEvent.Action.OPEN_URL)
                            ? DialogAction.staticAction(click)
                            : action(ticket, index, false);
            buttons.add(builder.width(width).action(action).build());
        }
        boolean footer = choices.size() > 1 && choices.getLast().footer();
        var layout =
                DialogType.multiAction(footer ? buttons.subList(0, buttons.size() - 1) : buttons)
                        .columns(columns);
        if (footer) layout.exitAction(buttons.getLast());
        Dialog dialog =
                Dialog.create(
                        factory -> factory.empty().base(base(title, body)).type(layout.build()));
        show(player, dialog, ticket);
    }

    @Override
    public void input(
            Player player,
            Component title,
            List<Component> body,
            Component label,
            String initial,
            int maxLength,
            boolean multiline,
            Component confirm,
            Component cancel,
            Consumer<String> result) {
        input(
                player, title, body, label, initial, maxLength, multiline, confirm, cancel, result,
                () -> {});
    }

    @Override
    public void input(
            Player player,
            Component title,
            List<Component> body,
            Component label,
            String initial,
            int maxLength,
            boolean multiline,
            Component confirm,
            Component cancel,
            Consumer<String> result,
            Runnable cancelled) {
        Ticket ticket =
                replies.begin(
                        player.getUniqueId(),
                        (index, value) -> {
                            if (index == 0) result.accept(value);
                            else cancelled.run();
                        });
        TextDialogInput.Builder text =
                DialogInput.text(INPUT_KEY, DialogStyle.message(label))
                        .initial(initial)
                        .maxLength(Math.max(1, maxLength))
                        .width(300);
        if (multiline) {
            text.multiline(TextDialogInput.MultilineOptions.create(8, 120));
        }
        ActionButton ok =
                ActionButton.builder(DecisionButton.face(DialogStyle.button(confirm), 150, true))
                        .action(action(ticket, 0, true))
                        .build();
        ActionButton no =
                ActionButton.builder(DecisionButton.face(DialogStyle.button(cancel), 150, false))
                        .action(action(ticket, 1, false))
                        .build();
        Dialog dialog =
                Dialog.create(
                        factory ->
                                factory.empty()
                                        .base(
                                                DialogHeader.builder(DialogStyle.message(title))
                                                        .canCloseWithEscape(true)
                                                        .body(bodyRows(body))
                                                        .inputs(List.of(text.build()))
                                                        .build())
                                        .type(DialogType.confirmation(ok, no)));
        show(player, dialog, ticket);
    }

    private static final String INPUT_KEY = "value";

    private List<DialogBody> bodyRows(List<Component> body) {
        return buffered
                ? DialogStyle.body(body)
                : body.stream().<DialogBody>map(DialogBody::plainMessage).toList();
    }

    private DialogBase base(Component title, List<Component> body) {
        return DialogHeader.builder(DialogStyle.message(title))
                .canCloseWithEscape(true)
                .body(bodyRows(body))
                .build();
    }
}
