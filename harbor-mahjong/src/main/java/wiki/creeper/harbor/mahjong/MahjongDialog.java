package wiki.creeper.harbor.mahjong;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The input screen: a dialog whose body is the table art (font {@code mahjong:gui}) with a click
 * area per button. Each area sends custom click {@code mahjong:ev_<n>}; the dialog's own button
 * (and ESC) sends {@code mahjong:exit}. The layout comes from {@code dialog.json} in the plugin's
 * data folder, which the server owner puts there with the pack assets (not in this repository):
 *
 * <pre>{"width": 698, "spacer": {"width": 256, "height": 1},
 *  "parts": [{"t": "...", "e": 3}, {"nl": true}, ...]}</pre>
 */
final class MahjongDialog {

    static final String NAMESPACE = "mahjong";
    static final String EVENT_PREFIX = "ev_";
    static final Key EXIT = Key.key(NAMESPACE, "exit");
    private static final Key FONT = Key.key(NAMESPACE, "gui");
    private static final Key NONE_MODEL = Key.key(NAMESPACE, "none");

    private final @Nullable Dialog dialog;

    private MahjongDialog(@Nullable Dialog dialog) {
        this.dialog = dialog;
    }

    @Nullable Dialog dialog() {
        return dialog;
    }

    static MahjongDialog load(Path file, Component title, Logger log) {
        if (!Files.isRegularFile(file)) {
            log.warn("마작 화면 파일이 없습니다: {} (마작을 열 수 없음)", file.getFileName());
            return new MahjongDialog(null);
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
            return new MahjongDialog(build(root, title));
        } catch (IOException | RuntimeException e) {
            log.error("마작 화면 파일을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
            return new MahjongDialog(null);
        }
    }

    private static Dialog build(JsonObject root, Component title) {
        int width = root.get("width").getAsInt();
        JsonArray parts = root.getAsJsonArray("parts");
        List<Component> children = new ArrayList<>(parts.size());
        for (JsonElement el : parts) {
            JsonObject part = el.getAsJsonObject();
            if (part.has("nl")) {
                children.add(Component.newline());
                continue;
            }
            Component c = Component.text(part.get("t").getAsString()).font(FONT);
            if (part.has("e")) {
                int ev = part.get("e").getAsInt();
                c = c.clickEvent(ClickEvent.custom(Key.key(NAMESPACE, EVENT_PREFIX + ev)));
            }
            children.add(c);
        }
        Component art =
                Component.text()
                        .color(NamedTextColor.WHITE)
                        .shadowColor(ShadowColor.none())
                        .append(children)
                        .build();
        List<DialogBody> body = new ArrayList<>(2);
        body.add(DialogBody.plainMessage(art, width));
        JsonObject spacer = root.getAsJsonObject("spacer");
        if (spacer != null) {
            ItemStack none = new ItemStack(Material.PAPER);
            none.setData(DataComponentTypes.ITEM_MODEL, NONE_MODEL);
            body.add(
                    DialogBody.item(none)
                            .showDecorations(false)
                            .showTooltip(false)
                            .width(spacer.get("width").getAsInt())
                            .height(spacer.get("height").getAsInt())
                            .build());
        }
        ActionButton exit =
                ActionButton.builder(Component.empty())
                        .width(1)
                        .action(DialogAction.customClick(EXIT, null))
                        .build();
        DialogBase base =
                DialogBase.builder(Component.empty())
                        .externalTitle(title)
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(body)
                        .build();
        return Dialog.create(f -> f.empty().base(base).type(DialogType.notice(exit)));
    }
}
