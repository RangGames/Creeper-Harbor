package wiki.creeper.harbor.mahjong.engine;

import java.util.ArrayList;
import java.util.List;

/** Test notation: "234m55z" (z = east, south, west, north, white, green, red). */
final class Hands {

    private Hands() {}

    static List<Integer> tiles(String s) {
        List<Integer> out = new ArrayList<>();
        List<Integer> digits = new ArrayList<>();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isDigit(ch)) {
                digits.add(ch - '1');
                continue;
            }
            int base =
                    switch (ch) {
                        case 'm' -> 0;
                        case 'p' -> 9;
                        case 's' -> 18;
                        case 'z' -> 27;
                        default -> throw new IllegalArgumentException(s);
                    };
            for (int d : digits) {
                out.add(base + d);
            }
            digits.clear();
        }
        return out;
    }

    static int[] counts(String s) {
        int[] c = new int[Tiles.KINDS];
        for (int t : tiles(s)) {
            c[t]++;
        }
        return c;
    }

    static int tile(String s) {
        return tiles(s).getFirst();
    }

    /** "chi:234m", "pon:555z", "kan:1111m" (open), "ankan:1111m". */
    static Meld meld(String spec) {
        int colon = spec.indexOf(':');
        String kind = spec.substring(0, colon);
        int t = tiles(spec.substring(colon + 1)).getFirst();
        Meld.Type type =
                switch (kind) {
                    case "chi" -> Meld.Type.CHI;
                    case "pon" -> Meld.Type.PON;
                    case "kan" -> Meld.Type.OPEN_KAN;
                    case "ankan" -> Meld.Type.CONCEALED_KAN;
                    default -> throw new IllegalArgumentException(spec);
                };
        return new Meld(type, t, type == Meld.Type.CONCEALED_KAN ? 0 : 1);
    }
}
