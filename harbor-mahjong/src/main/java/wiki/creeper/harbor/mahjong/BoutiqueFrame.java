package wiki.creeper.harbor.mahjong;

import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.*;
import org.jspecify.annotations.Nullable;

/** Wire format for harbor:post/boutique. Cell records start at 24, walkers at 168. */
final class BoutiqueFrame {
    private final Map<Visitor, Integer> positions = new HashMap<>();
    private final Map<Visitor, Integer> starts = new HashMap<>();
    private int serial;
    private int dialogHeight = 78;

    // DialogScreen adds 4px on each side of plain text, 10px between
    // sections, and 2px between the 20px rows of a two-column button grid.
    void dialog(int sections, int lines, int buttons) {
        dialogHeight = sections * 18 + lines * 9 + ((buttons + 1) / 2) * 22 - 2;
    }

    private static void number(byte[] data, int start, long n) {
        for (int j = 0; j < 4; j++) data[start + j] = (byte) (n >>> (8 * j));
    }

    byte[] encode(@Nullable BakeryGame game, UUID id, int scale, boolean menu) {
        byte[] data = new byte[340];
        data[0] = 82;
        data[2] = (byte) (menu ? 255 : scale);
        if (menu) {
            data[18] = (byte) (scale & 15);
            data[19] = (byte) dialogHeight;
            data[20] = (byte) (dialogHeight >>> 8);
        }
        if (game != null) {
            Shop s = Objects.requireNonNull(game.shops.get(id));
            data[3] =
                    (byte)
                            switch (game.phase) {
                                case WAIT -> 0;
                                case SITE -> 1;
                                case FIT -> 2;
                                case PREP -> 3;
                                case COUNT -> 4;
                                case OPEN -> 5;
                                case REST -> 6;
                                case END -> 7;
                            };
            data[4] = (byte) game.day;
            data[5] = (byte) Math.max(0, (game.remaining + 9) / 10);
            number(data, 6, s.money);
            number(data, 10, s.sold);
            data[14] = (byte) (s.oven + 1);
            data[15] = (byte) (s.ready ? 1 : 0);
            data[16] = (byte) game.last;
            for (var entry : s.floor.entrySet()) {
                int offset = 24 + 4 * entry.getKey();
                data[offset] =
                        (byte)
                                switch (entry.getValue()) {
                                    case SHELF -> 1;
                                    case WALL -> 2;
                                    case POT -> 3;
                                    case BOOK -> 4;
                                    case TREE -> 5;
                                    case LAMP -> 6;
                                    case LOTUS -> 7;
                                    case CHAIR -> 8;
                                    case PAPER -> 9;
                                };
                Rack rack = s.racks.get(entry.getKey());
                if (rack == null) continue;
                int stock = 0;
                for (Tray tray : rack.trays) {
                    if (tray.type < 0) continue;
                    if (data[offset + 1] == 0 || (stock == 0 && tray.stock > 0))
                        data[offset + 1] = (byte) (1 + tray.type);
                    stock += tray.stock;
                }
                data[offset + 2] = (byte) stock;
                data[offset + 3] = (byte) (stock >>> 8);
            }
            positions.keySet().retainAll(s.visitors);
            int n = 0;
            boolean moved =
                    s.visitors.stream()
                            .anyMatch(guest -> positions.getOrDefault(guest, DOOR) != guest.cell);
            starts.keySet().retainAll(s.visitors);
            if (moved) {
                starts.clear();
                starts.putAll(positions);
            }
            for (Visitor guest : s.visitors) {
                if (n >= 42) break;
                int offset = 168 + 4 * n++;
                int old = starts.getOrDefault(guest, DOOR);

                positions.put(guest, guest.cell);
                data[offset] = (byte) old;
                data[offset + 1] = (byte) guest.cell;
                data[offset + 2] =
                        (byte)
                                (guest.kind.equals("어린이")
                                        ? 0
                                        : guest.kind.contains("여성") || guest.kind.equals("주부")
                                                ? 2
                                                : guest.kind.equals("남성") ? 1 : 3);
                data[offset + 3] = (byte) (guest.purchased ? 1 : 0);
            }
            data[17] = (byte) n;
            if (moved) serial++;
        } else positions.clear();
        data[1] = (byte) serial;
        int sum = 0;
        for (int i = 0; i < 338; i++) sum += data[i] & 255;
        data[338] = (byte) sum;
        data[339] = (byte) (sum >>> 8);
        return data;
    }
}
