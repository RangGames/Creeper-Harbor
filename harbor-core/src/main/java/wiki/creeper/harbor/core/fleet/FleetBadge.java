package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;

import java.util.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.group.GroupButtons;

final class FleetBadge {
    private static final List<String> TOOLS = List.of("추출", "지우개", "되돌리기", "초기화", "저장");
    static final String PREFIX = "fleet/edit/";

    static String action(int button) {
        if (button >= 0 && button < 64) return "칸 " + (button + 1);
        if (button >= 64 && button < 80) return "색 " + PALETTE[button - 64];
        if (button >= 80 && button < 80 + TOOLS.size()) return TOOLS.get(button - 80);
        return "";
    }

    private static ClickEvent<?> click(int id) {
        return ClickEvent.custom(Key.key("harbor", PREFIX + id));
    }

    static final String EMPTY = "------";
    static final String[] PALETTE = {
        "FFFFFF", "A3B5BA", "5A6778", "111827", "F87171", "F99655", "FFDA62", "BDDB4A", "40BF74",
        "39C5BB", "55C7EF", "4B76DA", "9974E5", "E589CA", "AA6845", "F3CFA1"
    };
    final UUID id;
    final String original;
    String grid;
    String ink = "39C5BB";
    boolean pick;
    private final Deque<String> history = new ArrayDeque<>();

    FleetBadge(FleetStore.Crew m) {
        id = m.id();
        original = m.badge();
        grid = validBadge(original) ? original : EMPTY.repeat(64);
    }

    private void change(String next) {
        if (grid.equals(next)) return;
        if (history.size() == 64) history.removeFirst();
        history.addLast(grid);
        grid = next;
    }

    void edit(Player p, String cmd, String input) {
        switch (cmd) {
            case "색" -> {
                String value = color(input);
                if (value.isEmpty()) {
                    p.sendMessage(FleetText.text("rgb"));
                    return;
                }
                ink = value;
                pick = false;
            }
            case "칸" -> {
                if (!input.matches("[0-9]{1,2}")) {
                    p.sendMessage(FleetText.line("pixel"));
                    return;
                }
                int i = Integer.parseInt(input) - 1;
                if (i < 0 || i >= 64) {
                    p.sendMessage(FleetText.line("pixel"));
                    return;
                }
                if (pick) {
                    ink = grid.substring(i * 6, i * 6 + 6);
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
                if (!history.isEmpty()) grid = history.removeLast();
                else p.sendMessage(FleetText.line("no_undo"));
            }
            default -> {}
        }
        show(p, true, false, false);
    }

    static Component link(String title, String cmd, boolean suggest) {
        return Component.text(title, TextColor.color(0x85dfdd))
                .hoverEvent(
                        FleetText.line(suggest ? "insert" : "run")
                                .append(Component.text("  /선단 " + cmd)))
                .clickEvent(
                        suggest
                                ? ClickEvent.suggestCommand("/선단 " + cmd)
                                : GroupButtons.run("/선단 " + cmd));
    }

    static Component pixel(String hex, int button, int bg) {
        int rgb = hex.equals(EMPTY) ? bg : Integer.parseInt(hex, 16);
        Component cell =
                Component.text("\ue711", TextColor.color(rgb)).font(Key.key("harbor:fleet"));
        if (button < 0) return cell;
        return cell.clickEvent(click(button))
                .hoverEvent(Component.text(hex.equals(EMPTY) ? "빈 칸" : "#" + hex));
    }

    void show(Player p, boolean edit, boolean flag, boolean frame) {
        Component out = Component.empty();
        if (edit) {
            for (int n = 0; n < PALETTE.length; n++) out = out.append(pixel(PALETTE[n], 64 + n, 0));
            out =
                    out.append(link(" RGB ", "색 #", true))
                            .append(
                                    Component.text(
                                            pick ? "색 추출" : ink.equals(EMPTY) ? "지우개" : "#" + ink))
                            .appendNewline();
        }
        for (int i = 0; i < 64; i++) {
            if (i % 8 == 0 && flag)
                out = out.append(Component.text("┃", TextColor.color(0xd2a15a)));
            if (i % 8 == 0 && frame)
                out = out.append(Component.text("▐", TextColor.color(0xffda62)));
            out =
                    out.append(
                            pixel(
                                    grid.substring(i * 6, i * 6 + 6),
                                    edit ? i : -1,
                                    edit && (i / 8 + i % 8) % 2 == 0 ? 0x4b5865 : 0x323b47));
            if (i % 8 == 7) {
                if (frame) out = out.append(Component.text("▌", TextColor.color(0xffda62)));
                if (i != 63) out = out.appendNewline();
            }
        }
        if (edit) {
            out = out.appendNewline();
            for (int n = 0; n < TOOLS.size(); n++)
                out =
                        out.append(
                                Component.text("[" + TOOLS.get(n) + "] ", TextColor.color(0x85dfdd))
                                        .clickEvent(click(80 + n)));
        }
        p.sendMessage(out);
    }
}
