package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetDecision.*;
import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetText.line;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.DialogHeader;
import wiki.creeper.harbor.core.api.Harbor;

/** An 8-column dialog with one revision per redraw, rather than 72 retained callbacks per pixel. */
@SuppressWarnings("UnstableApiUsage")
final class FleetBadge {
    static final String PREFIX = "fleet/edit/";
    static final String EMPTY = "------";
    static final String[] PALETTE = {
        "FFFFFF", "A3B5BA", "5A6778", "111827", "F87171", "F99655", "FFDA62", "BDDB4A", "40BF74",
        "39C5BB", "55C7EF", "4B76DA", "9974E5", "E589CA", "AA6845", "F3CFA1"
    };
    private static final List<String> TOOLS =
            List.of(
                    "ui_ink",
                    "ui_sample",
                    "ui_erase",
                    "ui_undo",
                    "ui_clear",
                    "ui_preview",
                    "ui_save",
                    "ui_back");
    private static final List<String> TIPS =
            List.of(
                    "ui_palette",
                    "help_6_4",
                    "help_6_5",
                    "help_6_6",
                    "help_6_7",
                    "ui_preview",
                    "help_6_8",
                    "ui_keep_draft");

    final UUID id;
    final String original;
    private final FleetStore.Crew crew;
    String grid;
    String ink = "39C5BB";
    boolean pick;
    private final Deque<String> history = new ArrayDeque<>();
    private String revision = "";
    private long expires;
    private BooleanSupplier active = () -> false;

    FleetBadge(FleetStore.Crew m) {
        id = m.id();
        original = m.badge();
        grid = validBadge(original) ? original : EMPTY.repeat(64);
        crew = m;
    }

    boolean matches(FleetStore.Crew m) {
        return FleetDecision.matches(crew, m) && original.equals(m.badge());
    }

    private void change(String next) {
        if (grid.equals(next)) return;
        if (history.size() == 64) history.removeFirst();
        history.addLast(grid);
        grid = next;
    }

    String update(String cmd, String input) {
        switch (cmd) {
            case "색" -> {
                String value = color(input);
                if (value.isEmpty()) return "rgb";
                ink = value;
                pick = false;
            }
            case "칸" -> {
                if (!input.matches("[0-9]{1,2}")) return "pixel";
                int i = Integer.parseInt(input) - 1;
                if (i < 0 || i >= 64) return "pixel";
                if (pick) {
                    ink = cell(i);
                    pick = false;
                } else change(paint(grid, i, ink));
            }
            case "지우개" -> {
                pick = false;
                ink = EMPTY;
            }
            case "추출" -> pick = true;
            case "초기화" -> change(EMPTY.repeat(64));
            case "되돌리기" -> {
                if (history.isEmpty()) return "no_undo";
                grid = history.removeLast();
            }
            default -> throw new IllegalArgumentException(cmd);
        }
        return "";
    }

    void edit(Player p, String cmd, String input) {
        String error = update(cmd, input);
        if (error.isEmpty()) editor(p);
        else
            Harbor.api()
                    .dialogs()
                    .afterRegistration()
                    .notice(
                            p,
                            line("ui_edit"),
                            List.of(line(error)),
                            line("ui_back"),
                            () -> editor(p));
    }

    private String cell(int index) {
        return grid.substring(index * 6, index * 6 + 6);
    }

    private static Component pixel(String hex, int bg) {
        int rgb = hex.equals(EMPTY) ? bg : Integer.parseInt(hex, 16);
        return Component.text("\ue711", TextColor.color(rgb)).font(Key.key("harbor:fleet"));
    }

    private Component picture(boolean flag, boolean frame) {
        var out = Component.text();
        for (int i = 0; i < 64; i++) {
            if (i % 8 == 0 && flag) out.append(Component.text("┃", TextColor.color(0xd2a15a)));
            if (i % 8 == 0 && frame) out.append(Component.text("▐", TextColor.color(0xffda62)));
            out.append(pixel(cell(i), 0x323b47));
            if (i % 8 == 7) {
                if (frame) out.append(Component.text("▌", TextColor.color(0xffda62)));
                if (i != 63) out.appendNewline();
            }
        }
        return out.build();
    }

    void view(Player p, boolean flag, boolean frame) {
        var menu = menu(p);
        if (crew.rank() >= 3) link(menu, p, "ui_edit", "문양");
        home(menu, p);
        menu.show(line("ui_flag", crew.name()), List.of(picture(flag, frame)), 2);
    }

    private ActionButton button(Component label, Component tip, int number) {
        return ActionButton.builder(label)
                .tooltip(tip)
                .width(27)
                .action(DialogAction.customClick(Key.key("harbor", revision + number), null))
                .build();
    }

    // Only the eight text tools sit on the light parchment. Keep the actual pixel RGB untouched.
    static Component toolLabel(int index) {
        String key = TOOLS.get(index);
        int ink = key.equals("ui_save") ? 0x0A4536 : 0x402A1D;
        return Component.text(FleetText.text(key), TextColor.color(ink));
    }

    void editor(Player p) {
        if (!available(p)) return;
        active = Harbor.api().dialogs().reserve(p);
        revision = PREFIX + UUID.randomUUID() + "/";
        expires = System.nanoTime() + Duration.ofMinutes(5).toNanos();
        List<ActionButton> buttons = new ArrayList<>();
        for (int i = 0; i < TOOLS.size(); i++)
            buttons.add(button(toolLabel(i), line(TIPS.get(i)), 64 + i));
        for (int i = 0; i < 64; i++) {
            String hex = cell(i);
            Component tip =
                    line(
                            "ui_pixel",
                            i / 8 + 1,
                            i % 8 + 1,
                            hex.equals(EMPTY) ? FleetText.text("ui_blank") : "#" + hex);
            buttons.add(button(pixel(hex, (i / 8 + i % 8) % 2 == 0 ? 0x4b5865 : 0x323b47), tip, i));
        }
        var mode =
                pick
                        ? line("ui_sample")
                        : ink.equals(EMPTY)
                                ? line("ui_erase")
                                : pixel(ink, 0).appendSpace().append(Component.text("#" + ink));
        var dialog =
                Dialog.create(
                        factory ->
                                factory.empty()
                                        .base(
                                                DialogHeader.builder(
                                                                line("ui_edit")
                                                                        .appendSpace()
                                                                        .append(mode))
                                                        .canCloseWithEscape(true)
                                                        .pause(false)
                                                        .afterAction(
                                                                DialogBase.DialogAfterAction.NONE)
                                                        .body(
                                                                List.of(
                                                                        DialogBody.plainMessage(
                                                                                line(
                                                                                        "ui_edit_hint"))))
                                                        .build())
                                        .type(DialogType.multiAction(buttons).columns(8).build()));
        p.showDialog(dialog);
    }

    static int buttonNumber(String revision, String path) {
        if (revision.isEmpty() || !path.startsWith(revision)) return -1;
        String number = path.substring(revision.length());
        if (!number.matches("[0-9]{1,2}")) return -1;
        int index = Integer.parseInt(number);
        return index < 64 + TOOLS.size() ? index : -1;
    }

    void click(Player p, String path, FleetCommands commands) {
        int i = buttonNumber(revision, path);
        if (i < 0 || !available(p) || !active.getAsBoolean()) return;
        revision = "";
        if (System.nanoTime() - expires >= 0) {
            open(p, "문양");
            return;
        }
        if (i < 64) {
            edit(p, "칸", Integer.toString(i + 1));
            return;
        }
        switch (i) {
            case 64 -> palette(p);
            case 65 -> edit(p, "추출", "");
            case 66 -> edit(p, "지우개", "");
            case 67 -> edit(p, "되돌리기", "");
            case 68 -> edit(p, "초기화", "");
            case 69 ->
                    Harbor.api()
                            .dialogs()
                            .afterRegistration()
                            .notice(
                                    p,
                                    line("ui_preview"),
                                    List.of(picture(false, false)),
                                    line("ui_back"),
                                    () -> editor(p));
            case 70 ->
                    Harbor.api()
                            .dialogs()
                            .afterRegistration()
                            .confirm(
                                    p,
                                    line("ui_save_title", crew.name()),
                                    List.of(picture(false, false)),
                                    line("ui_save"),
                                    line("dialog_cancel"),
                                    ok -> {
                                        if (ok)
                                            commands.submit(
                                                    p,
                                                    "문양저장",
                                                    grid,
                                                    id.toString(),
                                                    null,
                                                    member("깃발", crew));
                                        else editor(p);
                                    });
            case 71 -> open(p, "");
            default -> throw new IllegalArgumentException();
        }
    }

    private void palette(Player p) {
        var menu = menu(p);
        for (String hex : PALETTE)
            menu.add(
                    pixel(hex, 0).appendSpace().append(Component.text("#" + hex)),
                    () -> edit(p, "색", hex));
        menu.add(
                line("ui_rgb"),
                () ->
                        Harbor.api()
                                .dialogs()
                                .afterRegistration()
                                .input(
                                        p,
                                        line("ui_palette"),
                                        List.of(line("rgb")),
                                        line("ui_rgb"),
                                        "",
                                        16,
                                        false,
                                        line("dialog_confirm"),
                                        line("dialog_cancel"),
                                        value -> edit(p, "색", value),
                                        () -> editor(p)));
        menu.add(line("ui_back"), () -> editor(p));
        menu.show(line("ui_palette"), List.of(), 4);
    }
}
