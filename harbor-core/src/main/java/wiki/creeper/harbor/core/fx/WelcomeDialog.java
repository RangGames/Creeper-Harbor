package wiki.creeper.harbor.core.fx;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.DecisionButton;
import wiki.creeper.harbor.core.api.DialogHeader;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.MessageService;

@SuppressWarnings("UnstableApiUsage")
public final class WelcomeDialog {
    private WelcomeDialog() {}

    public static final String PREFIX = "first_shader/";

    public static String action(UUID token, boolean enabled) {
        return PREFIX + token + (enabled ? "/on" : "/off");
    }

    private static ActionButton button(MessageService messages, UUID token, boolean enabled) {
        return ActionButton.builder(
                        DecisionButton.face(
                                messages.get(
                                        enabled
                                                ? "fx_settings.first.enable"
                                                : "fx_settings.first.disable"),
                                108,
                                enabled))
                .width(108)
                .action(DialogAction.customClick(Key.key("harbor", action(token, enabled)), null))
                .build();
    }

    public static void show(Player player, MessageService messages, UUID token) {
        List<DialogBody> body =
                List.of(
                        DialogBody.item(new ItemStack(Material.HEART_OF_THE_SEA))
                                .width(28)
                                .height(28)
                                .showTooltip(false)
                                .showDecorations(false)
                                .build(),
                        DialogBody.plainMessage(messages.get("fx_settings.first.question"), 300),
                        DialogBody.plainMessage(messages.get("fx_settings.first.details"), 300),
                        DialogBody.plainMessage(messages.get("fx_settings.first.performance"), 300),
                        DialogBody.plainMessage(messages.get("fx_settings.first.scale"), 300));
        var dialog =
                Dialog.create(
                        factory ->
                                factory.empty()
                                        .base(
                                                DialogHeader.builder(
                                                                messages.get(
                                                                        "fx_settings.first.title"))
                                                        .canCloseWithEscape(false)
                                                        .pause(false)
                                                        .afterAction(
                                                                DialogBase.DialogAfterAction.CLOSE)
                                                        .body(body)
                                                        .build())
                                        .type(
                                                DialogType.multiAction(
                                                                List.of(
                                                                        button(
                                                                                messages, token,
                                                                                true),
                                                                        button(
                                                                                messages, token,
                                                                                false)))
                                                        .columns(2)
                                                        .build()));
        player.showDialog(dialog);
    }

    public static CompletableFuture<Void> choose(
            UUID id, FlagService flags, Balance balance, boolean enabled) {
        var initial = FxSettings.presetValue(FxSettings.Preset.MEDIUM, balance);
        return FxSettings.of(flags, id, initial).switchEffects(enabled).save(flags, id);
    }
}
