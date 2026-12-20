package wiki.creeper.harbor.core.fx;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.ContentService;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;

/**
 * Player /설정 (proposed): graphics settings for weak PCs. A chest menu with the presets (High,
 * Medium, Low, off), the presentation intensity and one on/off icon per {@link FxOption} with its
 * GPU cost. Clicking saves, applies at once ({@link FxManager#refresh}) and redraws the menu.
 *
 * <ul>
 *   <li>top row (information only): the current preset and the explanation
 *   <li>row 1: the four presets, the current one glinting
 *   <li>rows 2-3, 7 columns with a margin on both sides: the option toggles
 *   <li>bottom row (controls): the intensity and the link to the fishing settings
 * </ul>
 */
public final class FxSettingsCommand {

    private static final FxSettings.Preset[] PRESETS = FxSettings.Preset.values();

    private final FlagService flags;
    private final MessageService messages;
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
        this.content = content;
        this.fx = fx;
    }

    /** Registered in LifecycleEvents.COMMANDS. */
    public void register(Commands commands) {
        commands.register(
                Commands.literal("설정")
                        .executes(this::run)
                        .then(
                                Commands.literal("배율")
                                        .then(
                                                Commands.argument(
                                                                "값",
                                                                IntegerArgumentType.integer(0, 8))
                                                        .executes(
                                                                ctx -> {
                                                                    if (ctx.getSource().getSender()
                                                                            instanceof Player p)
                                                                        saveScale(
                                                                                p,
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                ctx,
                                                                                                "값"),
                                                                                false);
                                                                    return Command.SINGLE_SUCCESS;
                                                                })))
                        .build(),
                "그래픽(셰이더 연출) 설정",
                List.of());
    }

    private int run(CommandContext<CommandSourceStack> ctx) {
        if (!(ctx.getSource().getSender() instanceof Player player)) {
            messages.send(ctx.getSource().getSender(), "fx_settings.players_only");
            return Command.SINGLE_SUCCESS;
        }
        open(player);
        return Command.SINGLE_SUCCESS;
    }

    /** Option slots: two rows of seven in the middle of the chest. */
    private static final int[] OPTION_SLOTS = {
        19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34
    };

    private static final int[] PRESET_SLOTS = {10, 12, 14, 16};

    /**
     * Shows the settings chest (proposed, was a Dialog): presets on the first row, one on/off icon
     * per {@link FxOption} below, intensity and a link to the fishing settings at the bottom.
     */
    public void open(Player player) {
        Balance balance = content.snapshot().single(Balance.TYPE);
        FxSettings s = fx.settings(player.getUniqueId());
        FxSettings.@Nullable Preset current = s.matching(balance);
        Menu menu = new Menu(messages.get("fx_settings.title"), 6);
        menu.band(0).band(5);
        // Info icon: current preset and the explanation
        List<Component> info = new ArrayList<>();
        info.add(messages.get("fx_settings.body"));
        if (s.intensity() == 0) {
            info.add(messages.get("fx_settings.off_note"));
        }
        menu.button(
                4,
                MenuIcons.of(
                        Material.SPYGLASS,
                        messages.get(
                                "fx_settings.current",
                                Placeholder.component(
                                        "preset",
                                        current == null
                                                ? messages.get("fx_settings.custom")
                                                : messages.get(
                                                        "fx_settings.presets."
                                                                + current.key()
                                                                + ".name"))),
                        info),
                null);
        Material[] presetIcons = {
            Material.DIAMOND, Material.GOLD_INGOT, Material.IRON_INGOT, Material.COAL
        };
        for (int i = 0; i < PRESETS.length && i < PRESET_SLOTS.length; i++) {
            FxSettings.Preset p = PRESETS[i];
            Component name =
                    messages.get(
                            p == current ? "fx_settings.preset_current" : "fx_settings.preset",
                            Placeholder.component(
                                    "name",
                                    messages.get("fx_settings.presets." + p.key() + ".name")));
            ItemStack icon =
                    MenuIcons.of(
                            presetIcons[i],
                            name,
                            List.of(
                                    messages.get("fx_settings.presets." + p.key() + ".tip"),
                                    Component.empty(),
                                    messages.get("fx_settings.click_preset")));
            if (p == current) {
                icon.setData(
                        io.papermc.paper.datacomponent.DataComponentTypes
                                .ENCHANTMENT_GLINT_OVERRIDE,
                        true);
            }
            menu.button(PRESET_SLOTS[i], icon, e -> save(player, s.preset(p, balance)));
        }
        FxOption[] options = FxOption.values();
        for (int i = 0; i < options.length && i < OPTION_SLOTS.length; i++) {
            FxOption o = options[i];
            Component cost = messages.get(o.cost().messageKey());
            menu.button(
                    OPTION_SLOTS[i],
                    MenuIcons.toggle(
                            s.on(o),
                            messages.get(
                                    s.on(o) ? "fx_settings.row_on" : "fx_settings.row_off",
                                    Placeholder.component("name", messages.get(o.nameKey())),
                                    Placeholder.component("cost", cost)),
                            List.of(
                                    messages.get(
                                            "fx_settings.row_tip",
                                            Placeholder.component("tip", messages.get(o.tipKey())),
                                            Placeholder.component("cost", cost)),
                                    Component.empty(),
                                    messages.get("fx_settings.click_toggle"))),
                    e -> save(player, s.toggle(o)));
        }
        // Bottom row: intensity and the fishing link either side of the centre; intensity alone
        // (no Harbor-Fishing on this server) sits in the centre
        boolean fishing = Bukkit.getCommandMap().getCommand("낚시") != null;
        menu.button(
                fishing ? 47 : 49,
                MenuIcons.of(
                        s.intensity() == 0
                                ? Material.REDSTONE_TORCH
                                : s.intensity() == 1 ? Material.TORCH : Material.GLOWSTONE,
                        messages.get("fx_settings.intensity." + s.intensity()),
                        List.of(
                                messages.get("fx_settings.intensity_tip"),
                                Component.empty(),
                                messages.get("fx_settings.click_change"))),
                // Same cycle as /낚시 설정: full → off → reduced → full
                e -> save(player, s.withIntensity((s.intensity() + 2) % 3)));
        if (fishing) {
            menu.button(
                    51,
                    MenuIcons.of(
                            Material.FISHING_ROD,
                            messages.get("fx_settings.fishing_link"),
                            List.of(messages.get("fx_settings.fishing_link_tip"))),
                    e -> {
                        player.closeInventory();
                        player.performCommand("낚시 설정");
                    });
        }
        int scale = FxSettings.guiScale(flags, player.getUniqueId());
        menu.button(
                45,
                MenuIcons.of(
                        Material.COMPASS,
                        scaleTitle(scale),
                        List.of(
                                messages.get("fx_settings.scale_tip"),
                                messages.get("fx_settings.click_change"))),
                e -> saveScale(player, (scale + 1) % 9, true));
        menu.open(player);
    }

    private Component scaleTitle(int scale) {
        return scale == 0
                ? messages.get("fx_settings.scale_auto")
                : messages.get(
                        "fx_settings.scale",
                        Placeholder.unparsed("value", Integer.toString(scale)));
    }

    private void saveScale(Player player, int scale, boolean redraw) {
        var _ =
                flags.setPlayer(
                                player.getUniqueId(),
                                FlagService.Scope.PERM,
                                FxSettings.SCALE_FLAG,
                                Integer.toString(scale))
                        .handle(
                                (v, error) -> {
                                    if (player.isOnline()) {
                                        if (error != null)
                                            messages.send(player, "fx_settings.save_failed");
                                        else if (!redraw) player.sendMessage(scaleTitle(scale));
                                        if (redraw && Menu.anyOpen(player)) open(player);
                                    }
                                    return null;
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
                                    // Only redraw for a player who is still in the menu
                                    if (Menu.anyOpen(player)) {
                                        open(player);
                                    }
                                    return null;
                                });
        // The flag cache already holds the new values (set on the main thread): apply them now
        fx.refresh(player);
    }
}
