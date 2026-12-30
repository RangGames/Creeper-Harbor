package wiki.creeper.harbor.core.fx;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.ContentService;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.SoundPreferences;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.gui.SettingsMenu;

/** Graphics and audio preferences shared by every backend. */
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
                        .executes(ctx -> run(ctx, this::home))
                        .then(
                                Commands.literal("쉐이더")
                                        .executes(ctx -> run(ctx, this::open))
                                        .then(
                                                Commands.literal("켜기")
                                                        .executes(
                                                                ctx ->
                                                                        run(
                                                                                ctx,
                                                                                p ->
                                                                                        switchEffects(
                                                                                                p,
                                                                                                true))))
                                        .then(
                                                Commands.literal("끄기")
                                                        .executes(
                                                                ctx ->
                                                                        run(
                                                                                ctx,
                                                                                p ->
                                                                                        switchEffects(
                                                                                                p,
                                                                                                false)))))
                        .then(Commands.literal("소리").executes(ctx -> run(ctx, this::audio)))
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
                                                                                null);
                                                                    return Command.SINGLE_SUCCESS;
                                                                })))
                        .build(),
                "쉐이더 · 소리 설정",
                List.of());
    }

    private int run(CommandContext<CommandSourceStack> ctx, Consumer<Player> action) {
        if (!(ctx.getSource().getSender() instanceof Player player)) {
            messages.send(ctx.getSource().getSender(), "fx_settings.players_only");
            return Command.SINGLE_SUCCESS;
        }
        action.accept(player);
        return Command.SINGLE_SUCCESS;
    }

    private final java.util.Set<java.util.UUID> pending = new java.util.HashSet<>();

    private void home(Player player) {
        var menu = new SettingsMenu(SettingsMenu.panel(0xe100));
        menu.link(0, 4, 5, Material.SPYGLASS, "쉐이더 설정", "화질과 화면 연출을 조절합니다.", () -> open(player));
        menu.link(
                5,
                4,
                5,
                Material.NAUTILUS_SHELL,
                "소리 설정",
                "전체 소리와 선박·낚시·NPC 등장 효과음을 조절합니다.",
                () -> audio(player));
        menu.guide(GuideTopic.SETTINGS).open(player);
    }

    private void audio(Player player) {
        var state = SoundPreferences.current(player.getUniqueId());
        int mask = state.displayMuted();
        int glyph = mask < 8 ? 0xe104 + 2 * mask : 0xe160 + 2 * (mask - 8);
        var menu = new SettingsMenu(SettingsMenu.panel(glyph));
        menu.onBack(() -> audio(player));
        soundRow(
                player,
                menu,
                state,
                SoundPreferences.ALL,
                0,
                "전체 소리",
                "서버에서 보내는 소리를 모두 켜거나 끕니다. 개별 설정은 유지됩니다.");
        soundRow(
                player,
                menu,
                state,
                SoundPreferences.SHIP,
                18,
                "선박 소리",
                "내 배와 근처 배의 엔진, 출항, 충돌, 수리 소리입니다.");
        soundRow(
                player,
                menu,
                state,
                SoundPreferences.RECORD,
                27,
                "낚시 신기록",
                "개인 신기록, 서버 최대어, 낚시 1위 알림음입니다. 기록과 채팅은 유지됩니다.");
        soundRow(
                player,
                menu,
                state,
                SoundPreferences.NPC,
                36,
                "NPC 등장 효과음",
                "만복이가 광장에 나타날 때 나는 소리입니다. 꺼도 채팅 공지는 보여요.");
        menu.link(45, 3, 1, Material.COMPASS, "환경 설정", "설정 목록으로 돌아갑니다.", () -> home(player));
        menu.link(
                48,
                3,
                1,
                Material.BELL,
                "모두 켜기",
                "모든 소리를 켭니다.",
                () -> saveAudio(player, menu, SoundPreferences.DEFAULT));
        menu.link(51, 3, 1, Material.SPYGLASS, "쉐이더 설정", "화질과 화면 연출을 조절합니다.", () -> open(player));
        menu.guide(GuideTopic.SETTINGS).open(player);
    }

    private void soundRow(
            Player player,
            SettingsMenu menu,
            SoundPreferences state,
            int bit,
            int slot,
            String name,
            String tip) {
        boolean on = state.audible(bit);
        boolean blocked = bit != SoundPreferences.ALL && !state.selected(SoundPreferences.ALL);
        var lore = new java.util.ArrayList<Component>();
        lore.add(Component.text(tip, NamedTextColor.GRAY));
        if (blocked)
            lore.add(Component.text("전체 소리가 꺼져 있어요. 다시 켜면 이 설정이 적용돼요.", NamedTextColor.YELLOW));
        if (!blocked) lore.add(messages.get("fx_settings.click_toggle"));
        menu.area(
                slot,
                9,
                bit == SoundPreferences.ALL ? 2 : 1,
                MenuIcons.of(
                        on ? Material.LIME_DYE : Material.GRAY_DYE,
                        Component.text(
                                name + (on ? " · 켜짐" : " · 꺼짐"),
                                on ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                        lore),
                e -> {
                    if (blocked) messages.send(player, "inventory_ui.sound_disabled");
                    else menu.afterClick(player, () -> saveAudio(player, menu, state.toggle(bit)));
                });
    }

    private void saveAudio(Player player, SettingsMenu menu, SoundPreferences next) {
        var id = player.getUniqueId();
        if (!pending.add(id)) return;
        var _ =
                flags.setPlayer(
                                id,
                                FlagService.Scope.PERM,
                                SoundPreferences.FLAG,
                                Integer.toString(next.muted()))
                        .handle(
                                (v, error) -> {
                                    pending.remove(id);
                                    if (error != null && player.isOnline())
                                        messages.send(player, "fx_settings.save_failed");
                                    if (menu.showing(player)) audio(player);
                                    return null;
                                });
    }

    public void open(Player player) {
        Balance balance = content.snapshot().single(Balance.TYPE);
        FxSettings s = fx.settings(player.getUniqueId());
        FxSettings.@Nullable Preset current = s.matching(balance);
        int scale = FxSettings.guiScale(flags, player.getUniqueId());
        var menu = new SettingsMenu(SettingsMenu.shader(s, current, scale));
        menu.onBack(() -> open(player));
        Material[] presetIcons = {
            Material.DIAMOND, Material.GOLD_INGOT, Material.IRON_INGOT, Material.COAL
        };
        for (int i = 0; i < PRESETS.length; i++) {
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
            menu.area(
                    SettingsMenu.slot(i),
                    2,
                    1,
                    icon,
                    e -> save(player, menu, s.preset(p, balance)));
        }
        FxOption[] options = FxOption.values();
        for (int i = 0; i < options.length; i++) {
            FxOption o = options[i];
            Component cost = messages.get(o.cost().messageKey());
            menu.area(
                    SettingsMenu.slot(i + 4),
                    2,
                    1,
                    MenuIcons.toggle(
                            s.active(o),
                            messages.get(
                                    s.active(o) ? "fx_settings.row_on" : "fx_settings.row_off",
                                    Placeholder.component("name", messages.get(o.nameKey())),
                                    Placeholder.component("cost", cost)),
                            List.of(
                                    messages.get(
                                            "fx_settings.row_tip",
                                            Placeholder.component("tip", messages.get(o.tipKey())),
                                            Placeholder.component("cost", cost)),
                                    Component.empty(),
                                    messages.get(
                                            s.intensity() == 0
                                                    ? "inventory_ui.shader_disabled"
                                                    : "fx_settings.click_toggle"))),
                    e -> {
                        if (s.intensity() == 0)
                            messages.send(player, "inventory_ui.shader_disabled");
                        else save(player, menu, s.toggle(o));
                    });
        }
        menu.area(
                SettingsMenu.slot(18),
                2,
                1,
                MenuIcons.of(
                        Material.GLOWSTONE,
                        messages.get("fx_settings.intensity." + s.intensity()),
                        List.of(
                                messages.get("fx_settings.intensity_tip"),
                                messages.get("fx_settings.click_change"))),
                e -> save(player, menu, s.withIntensity((s.intensity() + 2) % 3)));
        menu.area(
                SettingsMenu.slot(19),
                2,
                1,
                MenuIcons.of(
                        Material.COMPASS,
                        scaleTitle(scale),
                        List.of(
                                messages.get("fx_settings.scale_tip"),
                                messages.get("fx_settings.click_change"))),
                e -> saveScale(player, (scale + 1) % 9, menu));
        menu.link(45, 3, 1, Material.COMPASS, "환경 설정", "설정 목록으로 돌아갑니다.", () -> home(player));
        menu.link(
                48,
                3,
                1,
                Material.FISHING_ROD,
                "낚시 설정",
                "조작과 낚시 연출을 설정합니다.",
                () -> player.performCommand("낚시 설정"));
        menu.link(
                51,
                3,
                1,
                Material.NAUTILUS_SHELL,
                "소리 설정",
                "전체 소리와 선박·낚시·NPC 등장 효과음을 조절합니다.",
                () -> audio(player));
        menu.guide(GuideTopic.SETTINGS).open(player);
    }

    private Component scaleTitle(int scale) {
        return scale == 0
                ? messages.get("fx_settings.scale_auto")
                : messages.get(
                        "fx_settings.scale",
                        Placeholder.unparsed("value", Integer.toString(scale)));
    }

    private void saveScale(Player player, int scale, @Nullable Menu menu) {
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
                                        else if (menu == null)
                                            player.sendMessage(scaleTitle(scale));
                                        if (menu != null && menu.showing(player)) open(player);
                                    }
                                    return null;
                                });
    }

    private void switchEffects(Player player, boolean enabled) {
        // Use the same initial selection across servers, independent of the lobby-only fallback.
        var initial =
                FxSettings.presetValue(
                        FxSettings.Preset.MEDIUM, content.snapshot().single(Balance.TYPE));
        var current = FxSettings.of(flags, player.getUniqueId(), initial);
        save(player, null, current.switchEffects(enabled));
    }

    private void save(Player player, @Nullable Menu menu, FxSettings next) {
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
                                    if (menu == null) {
                                        if (error == null
                                                && fx.settings(player.getUniqueId()).equals(next))
                                            messages.send(
                                                    player,
                                                    next.intensity() > 0
                                                            ? "fx_settings.enabled_notice"
                                                            : "fx_settings.disabled_notice");
                                    } else if (menu.showing(player)) {
                                        open(player);
                                    }
                                    return null;
                                });
        // The flag cache already holds the new values (set on the main thread): apply them now
        fx.refresh(player);
    }
}
