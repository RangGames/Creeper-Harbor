package wiki.creeper.harbor.core.fx;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.ContentService;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.MessageService;

/**
 * Player /설정 (proposed): graphics settings for weak PCs. A Dialog with the presets (High, Medium,
 * Low, off), the presentation intensity and one button per {@link FxOption} with its GPU cost.
 * Clicking saves, applies at once ({@link FxManager#refresh}) and reopens the screen.
 */
public final class FxSettingsCommand {

    private static final int COLUMNS = 2;
    private static final int BUTTON_WIDTH = 200;
    private static final FxSettings.Preset[] PRESETS = FxSettings.Preset.values();

    private final FlagService flags;
    private final MessageService messages;
    private final Dialogs dialogs;
    private final ContentService content;
    private final FxManager fx;

    public FxSettingsCommand(
            FlagService flags,
            MessageService messages,
            Dialogs dialogs,
            ContentService content,
            FxManager fx) {
        this.flags = flags;
        this.messages = messages;
        this.dialogs = dialogs;
        this.content = content;
        this.fx = fx;
    }

    /** Registered in LifecycleEvents.COMMANDS. */
    public void register(Commands commands) {
        commands.register(
                Commands.literal("설정").executes(this::run).build(), "그래픽(셰이더 연출) 설정", List.of());
    }

    private int run(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getSender() instanceof Player player)) {
            messages.send(ctx.getSource().getSender(), "fx_settings.players_only");
            return Command.SINGLE_SUCCESS;
        }
        open(player);
        return Command.SINGLE_SUCCESS;
    }

    /** Shows the settings screen. */
    public void open(Player player) {
        Balance balance = content.snapshot().single(Balance.TYPE);
        FxSettings s = FxSettings.of(flags, player.getUniqueId());
        FxSettings.@Nullable Preset current = s.matching(balance);
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (FxSettings.Preset p : PRESETS) {
            choices.add(
                    new Dialogs.Choice(
                            messages.get(
                                    p == current
                                            ? "fx_settings.preset_current"
                                            : "fx_settings.preset",
                                    Placeholder.component(
                                            "name",
                                            messages.get(
                                                    "fx_settings.presets." + p.key() + ".name"))),
                            messages.get("fx_settings.presets." + p.key() + ".tip")));
        }
        choices.add(
                new Dialogs.Choice(
                        messages.get("fx_settings.intensity." + s.intensity()),
                        messages.get("fx_settings.intensity_tip")));
        choices.add(new Dialogs.Choice(messages.get("fx_settings.close"), Component.empty()));
        FxOption[] options = FxOption.values();
        for (FxOption o : options) {
            Component cost = messages.get(o.cost().messageKey());
            choices.add(
                    new Dialogs.Choice(
                            messages.get(
                                    s.on(o) ? "fx_settings.row_on" : "fx_settings.row_off",
                                    Placeholder.component("name", messages.get(o.nameKey())),
                                    Placeholder.component("cost", cost)),
                            messages.get(
                                    "fx_settings.row_tip",
                                    Placeholder.component("tip", messages.get(o.tipKey())),
                                    Placeholder.component("cost", cost))));
        }
        List<Component> body = new ArrayList<>();
        body.add(
                messages.get(
                        "fx_settings.current",
                        Placeholder.component(
                                "preset",
                                current == null
                                        ? messages.get("fx_settings.custom")
                                        : messages.get(
                                                "fx_settings.presets."
                                                        + current.key()
                                                        + ".name"))));
        body.add(messages.get("fx_settings.body"));
        if (s.intensity() == 0) {
            body.add(messages.get("fx_settings.off_note"));
        }
        int presetCount = PRESETS.length;
        dialogs.choose(
                player,
                messages.get("fx_settings.title"),
                body,
                choices,
                COLUMNS,
                BUTTON_WIDTH,
                index -> {
                    FxSettings next;
                    if (index < presetCount) {
                        next = s.preset(PRESETS[index], balance);
                    } else if (index == presetCount) {
                        // Same cycle as /낚시 설정: full → reduced → off → full
                        next = s.withIntensity((s.intensity() + 2) % 3);
                    } else if (index == presetCount + 1) {
                        return;
                    } else {
                        int o = index - presetCount - 2;
                        if (o >= options.length) {
                            return;
                        }
                        next = s.toggle(options[o]);
                    }
                    save(player, next);
                });
    }

    private void save(Player player, FxSettings next) {
        var _ =
                next.save(flags, player.getUniqueId())
                        .handle(
                                (v, error) -> {
                                    if (!player.isOnline()) {
                                        return null;
                                    }
                                    fx.refresh(player);
                                    if (error != null) {
                                        messages.send(player, "fx_settings.save_failed");
                                    }
                                    open(player);
                                    return null;
                                });
        // The flag cache already holds the new values (set on the main thread): apply them now
        fx.refresh(player);
    }
}
