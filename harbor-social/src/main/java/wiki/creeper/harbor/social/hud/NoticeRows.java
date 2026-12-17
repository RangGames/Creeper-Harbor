package wiki.creeper.harbor.social.hud;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;

/** Per-viewer join notice animation, independent of the packet and player state. */
final class NoticeRows {
    /** Alpha levels per tick while fading (15 levels: about 0.4 s). */
    private static final int FADE_STEP = 2;

    /** Pending notices kept while the rows are full. */
    private static final int PENDING_MAX = 8;

    private static final class Row {
        final Component text;
        final float width;
        int alpha;
        int dy;
        boolean leaving;
        long until;

        Row(Component text, float width) {
            this.text = text;
            this.width = width;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final ArrayDeque<Row> pending = new ArrayDeque<>();

    void add(Component text, float width) {
        if (pending.size() >= PENDING_MAX) {
            pending.removeFirst();
        }
        pending.add(new Row(text, width));
    }

    /** Returns whether this tick changed any visible row, including the last removal. */
    boolean advance(long tick, long life) {
        if (rows.isEmpty() && pending.isEmpty()) {
            return false;
        }
        boolean changed = false;
        boolean anyLeaving = false;
        for (Row row : rows) {
            if (!row.leaving && tick >= row.until) {
                row.leaving = true;
            }
            anyLeaving |= row.leaving;
        }
        // Full and someone waiting: the top notice makes room
        if (!pending.isEmpty() && rows.size() >= StatusLine.ROWS && !anyLeaving) {
            rows.getFirst().leaving = true;
        }
        for (Row row : rows) {
            changed |= row.leaving || row.alpha < StatusLine.OPAQUE || row.dy != 0;
            if (row.leaving) {
                row.alpha = Math.max(0, row.alpha - FADE_STEP);
            } else if (row.alpha < StatusLine.OPAQUE) {
                row.alpha = Math.min(StatusLine.OPAQUE, row.alpha + FADE_STEP);
            }
            row.dy = row.dy * 6 / 10; // eases into place: 25, 15, 9, 5, 3, 1, 0
        }
        for (int i = 0; i < rows.size(); ) {
            Row row = rows.get(i);
            if (row.leaving && row.alpha == 0) {
                rows.remove(i);
                // the rows below take its place, sliding up from where they were
                for (int j = i; j < rows.size(); j++) {
                    rows.get(j).dy = Math.min(25, rows.get(j).dy + StatusLine.ROW_PITCH);
                }
            } else {
                i++;
            }
        }
        while (!pending.isEmpty() && rows.size() < StatusLine.ROWS) {
            Row row = pending.pollFirst();
            row.until = tick + life;
            rows.add(row);
            changed = true;
        }
        return changed;
    }

    int occupied() {
        return rows.size() + (!rows.isEmpty() && rows.getLast().dy > 0 ? 1 : 0);
    }

    void draw(StatusLine line, int offset) {
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            // The last lane can slide down by one full row, leaving space for the pass.
            int slot = Math.min(i + offset, StatusLine.ROWS - 1);
            line.row(
                    slot,
                    row.alpha,
                    row.dy + (i + offset - slot) * StatusLine.ROW_PITCH,
                    row.text,
                    row.width);
        }
    }
}
