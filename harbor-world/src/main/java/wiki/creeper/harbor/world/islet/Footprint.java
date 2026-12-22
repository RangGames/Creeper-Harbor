package wiki.creeper.harbor.world.islet;

import java.util.*;

/** Version 1 chunk journal, independent of later geometry changes. Positions are chunk-local. */
final class Footprint {
    private Footprint() {}

    record Edit(int x, int y, int z, String material) {
        boolean owns(String current) {
            return material.equals(current);
        }

        String original() {
            return y == 0 ? "WATER" : "AIR";
        }
    }

    static String encode(Island a, IslandPlan plan, int cx, int cz) {
        var text = new StringBuilder().append(a.seed()).append(';');
        for (var e : plan.blocks.entrySet()) {
            var p = e.getKey();
            int x = a.x() + p.x(), z = a.z() + p.z();
            if ((x >> 4) == cx && (z >> 4) == cz)
                text.append(p.y() * 256 + (x & 15) * 16 + (z & 15))
                        .append(':')
                        .append(e.getValue())
                        .append(';');
        }
        return text.toString();
    }

    static long owner(String raw) {
        return Long.parseLong(raw.substring(0, raw.indexOf(';')));
    }

    static List<Edit> reverse(long seed, String raw) {
        if (owner(raw) != seed) return List.of();
        var edits = new ArrayList<Edit>();
        String[] records = raw.split(";", -1);
        for (int n = records.length - 2; n > 0; n--) {
            var fields = records[n].split(":", 2);
            int pos = Integer.parseInt(fields[0]);
            if (pos < 0 || pos > 13 * 256 - 1)
                throw new IllegalArgumentException("Invalid island height");
            edits.add(new Edit((pos >> 4) & 15, pos >> 8, pos & 15, fields[1]));
        }
        return edits;
    }
}
