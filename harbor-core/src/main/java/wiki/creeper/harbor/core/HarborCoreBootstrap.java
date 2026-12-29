package wiki.creeper.harbor.core;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.event.RegistryEvents;
import io.papermc.paper.registry.keys.tags.DialogTagKeys;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.content.type.QuickMenu;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.content.DefaultContent;

/**
 * Datapack registry entry registration stage, used instead of a datapack. Registers the quick
 * actions menu (content/quick_menu.yml, "4. Fishing presentation" 1.3) as the Dialog {@code
 * harbor:quick_menu} and adds it to the {@code minecraft:quick_actions} tag, so the client quick
 * actions key (default G) opens it. Fishing-rod enchantments will be registered here once Phase 1
 * technical validation confirms the Registry API works.
 */
public final class HarborCoreBootstrap implements PluginBootstrap {

    /** Quick actions menu Dialog key. */
    public static final Key QUICK_MENU = Key.key("harbor", "quick_menu");

    /**
     * Custom click id of a quick menu button: this prefix + the button index. The server runs the
     * button's command ({@link QuickMenuClicks}) instead of the client, so no "confirm command
     * execution" screen appears.
     */
    public static final String QUICK_CLICK_PREFIX = "quick_menu/";

    /** The menu registered at startup (as this server's role shows it), for the click handler. */
    private static volatile @Nullable QuickMenu registered;

    /** The quick menu this server registered, or null if none. */
    public static @Nullable QuickMenu registeredMenu() {
        return registered;
    }

    @Override
    public void bootstrap(BootstrapContext context) {
        context.getLogger().info("Harbor-Core 부트스트랩");
        String role = role(context);
        Optional<QuickMenu> menu =
                loadMenu(context).map(m -> m.forRole(role)).filter(m -> !m.buttons().isEmpty());
        if (menu.isEmpty()) {
            context.getLogger().warn("quick_menu.yml을 읽지 못해 빠른 메뉴(G 키)를 등록하지 않습니다");
            return;
        }
        TypedKey<io.papermc.paper.dialog.Dialog> key =
                TypedKey.create(RegistryKey.DIALOG, QUICK_MENU);
        QuickMenu m = menu.get();
        registered = m;
        context.getLifecycleManager()
                .registerEventHandler(
                        RegistryEvents.compose(RegistryKey.DIALOG),
                        event ->
                                event.registry()
                                        .register(
                                                key,
                                                b ->
                                                        b.base(
                                                                        DialogBase.builder(
                                                                                        text(
                                                                                                m
                                                                                                        .title()))
                                                                                .canCloseWithEscape(
                                                                                        true)
                                                                                .pause(false)
                                                                                .afterAction(
                                                                                        DialogBase
                                                                                                .DialogAfterAction
                                                                                                .CLOSE)
                                                                                .build())
                                                                .type(
                                                                        DialogType.multiAction(
                                                                                        buttons(m))
                                                                                .columns(
                                                                                        m.columns())
                                                                                .build())));
        context.getLifecycleManager()
                .registerEventHandler(
                        LifecycleEvents.TAGS.postFlatten(RegistryKey.DIALOG),
                        event ->
                                event.registrar()
                                        .addToTag(DialogTagKeys.QUICK_ACTIONS, List.of(key)));
    }

    /**
     * The server's plugins/Harbor/content/quick_menu.yml (operators may have edited it), otherwise
     * the bundled default. Content sync runs later in onEnable, so a first start uses the default.
     */
    private static Optional<QuickMenu> loadMenu(BootstrapContext context) {
        Path data = context.getDataDirectory().toAbsolutePath();
        Path plugins = data.getParent();
        Path file =
                (plugins == null ? data : plugins)
                        .resolve("Harbor")
                        .resolve("content")
                        .resolve(QuickMenu.FILE);
        try (InputStream bundled =
                HarborCoreBootstrap.class
                        .getClassLoader()
                        .getResourceAsStream(DefaultContent.PREFIX + QuickMenu.FILE)) {
            return QuickMenu.load(file, bundled);
        } catch (IOException | RuntimeException e) {
            context.getLogger().warn("quick_menu.yml 읽기 실패: {}", String.valueOf(e));
            return Optional.empty();
        }
    }

    /** This server's role from harbor-infra.yml (main if unreadable). */
    private static String role(BootstrapContext context) {
        Path data = context.getDataDirectory().toAbsolutePath();
        Path plugins = data.getParent();
        Path file =
                (plugins == null ? data : plugins).resolve("Harbor").resolve("harbor-infra.yml");
        try {
            if (InfraConfig.load(file) instanceof Result.Ok<InfraConfig, ?> ok) {
                return ok.value().role().key();
            }
        } catch (RuntimeException e) {
            context.getLogger().warn("harbor-infra.yml 읽기 실패: {}", String.valueOf(e));
        }
        return "main";
    }

    private static List<ActionButton> buttons(QuickMenu menu) {
        List<ActionButton> result = new ArrayList<>();
        for (int i = 0; i < menu.buttons().size(); i++) {
            QuickMenu.Button b = menu.buttons().get(i);
            ActionButton.Builder button =
                    ActionButton.builder(label(b))
                            .width(b.width())
                            .action(
                                    DialogAction.customClick(
                                            Key.key("harbor", QUICK_CLICK_PREFIX + i), null));
            if (!b.tooltip().isEmpty()) {
                button.tooltip(text(b.tooltip()));
            }
            result.add(button.build());
        }
        return result;
    }

    /** Font with the button pictures and icons (and, by reference, the space glyphs). */
    private static final Key SKIN_FONT = Key.key("harbor", "quick_menu");

    private record Skin(char wide, char left, char right) {
        String glyphs(int width) {
            // Each bitmap glyph advances one extra pixel. Remove that gap at the seam.
            return width == QuickMenu.COMPACT_WIDTH
                    ? left + GlyphText.space(-1) + right
                    : String.valueOf(wide);
        }
    }

    private static final Map<String, Skin> SKINS =
            Map.of(
                    "green", new Skin('\uE300', '\uE340', '\uE342'),
                    "blue", new Skin('\uE301', '\uE343', '\uE345'),
                    "slate", new Skin('\uE302', '\uE346', '\uE348'),
                    "beige", new Skin('\uE303', '\uE349', '\uE34B'));

    /** Icons (16x16, drawn in the picture's icon cell): glyph and advance (ink width + 1). */
    private record Icon(char glyph, int advance) {}

    private static final Map<String, Icon> ICONS =
            Map.ofEntries(
                    Map.entry("creeper", new Icon('\uE310', 13)),
                    Map.entry("squid", new Icon('\uE311', 14)),
                    Map.entry("boat", new Icon('\uE312', 17)),
                    Map.entry("book", new Icon('\uE313', 16)),
                    Map.entry("fish", new Icon('\uE314', 17)),
                    Map.entry("paper", new Icon('\uE315', 16)),
                    Map.entry("quill", new Icon('\uE316', 16)),
                    Map.entry("map", new Icon('\uE317', 16)),
                    Map.entry("rod", new Icon('\uE318', 17)),
                    Map.entry("spyglass", new Icon('\uE319', 16)),
                    Map.entry("chest", new Icon('\uE31A', 16)),
                    Map.entry("nautilus", new Icon('\uE31B', 16)),
                    Map.entry("daily", new Icon('\uE31C', 14)),
                    Map.entry("collection", new Icon('\uE31D', 16)),
                    Map.entry("harvest", new Icon('\uE31E', 17)),
                    Map.entry("cooking", new Icon('\uE31F', 17)),
                    Map.entry("anvil", new Icon('\uE320', 16)),
                    Map.entry("bag", new Icon('\uE321', 15)),
                    Map.entry("market", new Icon('\uE322', 15)),
                    Map.entry("pier", new Icon('\uE323', 15)),
                    Map.entry("calendar", new Icon('\uE324', 16)),
                    Map.entry("social", new Icon('\uE325', 16)),
                    Map.entry("exit", new Icon('\uE326', 13)),
                    Map.entry("scale", new Icon('\uE327', 16)),
                    Map.entry("mail", new Icon('\uE328', 16)),
                    Map.entry("party", new Icon('\uE329', 16)),
                    Map.entry("fleet", new Icon('\uE32A', 17)),
                    Map.entry("commands", new Icon('\uE32B', 16)));

    /** Left edge of the icon cell's inside within the button picture. */
    private static final int ICON_X = 6;

    /** Where a pictured button's label starts within the button: just right of the icon cell. */
    private static final int TEXT_X = 28;

    /**
     * Maximum padded label width. Vanilla centres the label, so a fixed width puts its start at a
     * fixed place whatever the text is, and the text can then be left-aligned.
     */
    private static final int LABEL_WIDTH = 100;

    /**
     * A button label, with its picture and icon when it has them. Vanilla draws the label centered
     * on the button ({@code x + width / 2 - textWidth / 2}) over the button sprite, so the pictures
     * go in front of the text as glyphs that move to the button's left edge, draw, and move on to
     * {@link #TEXT_X}, where the text starts (left-aligned). Space after the text pads the whole
     * label to at most {@link #LABEL_WIDTH}, short enough not to be scrolled. No hover highlight
     * shows through a picture.
     */
    static Component label(QuickMenu.Button b) {
        Component text = text(b.label());
        Skin skin = SKINS.get(b.skin());
        Icon icon = ICONS.get(b.icon());
        if (skin == null && icon == null) {
            return text;
        }
        // Pad to a stable width so the left edge stays fixed for both skin sizes.
        int labelWidth = Math.min(LABEL_WIDTH, b.width() - 12);
        int lead = labelWidth / 2 - b.width() / 2;
        StringBuilder glyphs = new StringBuilder(GlyphText.space(lead));
        int pen = 0; // relative to the button's left edge
        // The pack hides near-black text as shadows. Pure black and pure white in the
        // last two rows can also be mistaken for level outlines and hotbar counts.
        var paint =
                b.width() == QuickMenu.COMPACT_WIDTH
                        ? TextColor.color(0xFFFFFE)
                        : NamedTextColor.WHITE;
        if (skin != null) {
            glyphs.append(skin.glyphs(b.width()));
            pen = b.width() + 1;
            if (b.width() == QuickMenu.COMPACT_WIDTH)
                text =
                        text.colorIfAbsent(TextColor.color(0x100740))
                                .shadowColor(ShadowColor.none());
        }
        if (icon != null) {
            glyphs.append(GlyphText.space(ICON_X - pen)).append(icon.glyph());
            pen = ICON_X + icon.advance();
        }
        glyphs.append(GlyphText.space(TEXT_X - pen));
        // Pen after the text, and where the label has to end, both from the button's left edge
        float textEnd = TEXT_X + GlyphText.width(text);
        int labelEnd = labelWidth - lead;
        return Component.text()
                .append(
                        Component.text(glyphs.toString(), paint)
                                .font(SKIN_FONT)
                                .shadowColor(ShadowColor.none()))
                .append(text)
                .append(Component.text(GlyphText.space(labelEnd - textEnd)).font(SKIN_FONT))
                .build();
    }

    private static Component text(String miniMessage) {
        return MiniMessage.miniMessage().deserialize(ClickHints.template(miniMessage));
    }
}
