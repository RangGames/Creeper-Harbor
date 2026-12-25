package wiki.creeper.harbor.social.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import wiki.creeper.harbor.core.api.ActivityFeed.Entry;
import wiki.creeper.harbor.core.api.GlyphText;

final class ActivityRows {
    private record Row(Entry entry, long until) {}

    private final List<Row> rows = new ArrayList<>();
    private boolean dirty;
    private long now;

    boolean add(Entry incoming, long tick) {
        String text = incoming.text();
        if (text.isBlank()
                || text.length() > 100
                || text.codePoints()
                        .anyMatch(
                                c ->
                                        Character.isISOControl(c)
                                                || Character.getType(c) == Character.PRIVATE_USE))
            return false;
        Entry next = incoming;
        int match = -1;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            Entry old = row.entry();
            if (row.until() <= tick
                    || !old.category().equals(incoming.category())
                    || !old.text().equals(text)) continue;
            if (incoming.count() > 0) {
                next =
                        new Entry(
                                old.category(),
                                text,
                                old.count() + incoming.count(),
                                Math.max(old.size(), incoming.size()),
                                Math.max(old.stars(), incoming.stars()));
            }
            match = i;
            break;
        }
        if (GlyphText.width(Component.text(format(next)).font(GlyphText.SMALL_FONT)) > 193)
            return false;
        if (match >= 0) rows.remove(match);
        if (rows.size() == 3) rows.removeFirst();
        rows.add(new Row(next, tick + 140));
        dirty = true;
        return true;
    }

    static String format(Entry entry) {
        String result = entry.text();
        if (entry.count() > 0) result += " ×" + entry.count();
        if (entry.size() > 0)
            result +=
                    String.format(
                            Locale.ROOT,
                            " · %s%.1fcm %s",
                            entry.count() > 1 ? "최대 " : "",
                            entry.size(),
                            "★".repeat(Math.clamp(entry.stars(), 0, 5)));
        return result;
    }

    boolean advance(long tick) {
        now = tick;
        boolean changed = rows.removeIf(row -> row.until() <= tick) || dirty;
        dirty = false;
        return changed || (!rows.isEmpty() && rows.getFirst().until() - tick < 15);
    }

    void draw(StatusLine line) {
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int code = 16 * (rows.size() - i) + Math.clamp(row.until() - now, 1, 15);
            Entry entry = row.entry();
            int color =
                    switch (entry.category()) {
                        case "낚시" -> 0x70ebff;
                        case "획득", "도감" -> 0x90f2be;
                        case "우편", "친밀도" -> 0xffbadc;
                        default -> 0xffd477;
                    };
            line.sprite(0, code, 0, '\ue349', 104);
            line.sprite(2, code, 0, '\ue349', 104);
            line.label(1, code, 6, Component.text(entry.category(), TextColor.color(color)));
            line.label(
                    1,
                    code,
                    35,
                    Journal.fit(format(entry), 193, false).color(TextColor.color(0xfff9ed)));
        }
    }
}
