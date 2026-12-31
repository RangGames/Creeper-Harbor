package wiki.creeper.harbor.social.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import wiki.creeper.harbor.core.api.ActivityFeed.Entry;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.QualityStars;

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
            if (incoming.count() > 0 && incoming.target() == 0) {
                if (old.count() > Long.MAX_VALUE - incoming.count()
                        || (incoming.gold() > 0 && old.gold() > Long.MAX_VALUE - incoming.gold())
                        || (incoming.gold() < 0 && old.gold() < Long.MIN_VALUE - incoming.gold()))
                    return false;
                int fractions = old.cents() + incoming.cents();
                if (fractions >= 100 && old.gold() + incoming.gold() == Long.MAX_VALUE)
                    return false;
                next =
                        new Entry(
                                old.category(),
                                text,
                                old.count() + incoming.count(),
                                Math.max(old.size(), incoming.size()),
                                Math.max(old.stars(), incoming.stars()),
                                old.gold() + incoming.gold() + fractions / 100,
                                0,
                                fractions % 100);
            }
            match = i;
            break;
        }
        if (GlyphText.width(Component.text(body(next)).font(GlyphText.SMALL_FONT))
                > available(next)) return false;
        if (match >= 0) rows.remove(match);
        if (rows.size() == 5) rows.removeFirst();
        rows.add(new Row(next, tick + 100));
        dirty = true;
        return true;
    }

    private static Component value(Entry e) {
        String text;
        int color = 0xffda75;
        if (e.cents() > 0)
            text = "+" + wiki.creeper.harbor.common.ledger.Gold.format(e.gold(), e.cents()) + "G";
        else if (e.gold() != 0) text = String.format(Locale.ROOT, "%+,dG", e.gold());
        else if (e.target() > 0) text = e.count() + "/" + e.target();
        else if (e.size() > 0)
            return QualityStars.decorate(
                    Component.text("★".repeat(Math.clamp(e.stars(), 0, 5))), true);
        else if (points(e) && e.count() > 0) text = "+" + e.count();
        else return Component.empty();
        return Component.text(text, TextColor.color(color));
    }

    private static boolean points(Entry e) {
        return switch (e.category()) {
            case "호감도", "경험치", "평판", "우정", "골드" -> true;
            default -> false;
        };
    }

    private static float available(Entry entry) {
        float width = GlyphText.width(value(entry));
        return 166 - (ActivityIcon.forItem(entry) == null ? 29 : 42) - (width > 0 ? width + 4 : 0);
    }

    private static String body(Entry entry) {
        String result = entry.text();
        if (entry.target() == 0 && entry.count() > 0 && !points(entry))
            result += " ×" + entry.count();
        if (entry.size() > 0)
            result +=
                    String.format(
                            Locale.ROOT,
                            " · %s%.1fcm",
                            entry.count() > 1 ? "최대 " : "",
                            entry.size());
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
                        case "획득", "채집", "구매", "판매", "협동" -> 0x90f2be;
                        case "호감도" -> 0xfface2;
                        case "거래", "잠금" -> 0xffbe89;
                        default -> 0xffd477;
                    };
            line.sprite(0, code, 0, '\ue349', 104);
            line.sprite(2, code, 0, '\ue349', 104);
            line.label(1, code, 6, Component.text(entry.category(), TextColor.color(color)));
            ActivityIcon icon = ActivityIcon.forItem(entry);
            if (icon != null) line.sprite(1, code, 29, icon.glyph(), icon.advance());
            line.label(
                    1,
                    code,
                    icon == null ? 29 : 42,
                    Journal.fit(body(entry), available(entry), false)
                            .color(TextColor.color(0xfff9ed)));
            Component suffix = value(entry);
            float width = GlyphText.width(suffix);
            if (width > 0) line.label(1, code, 166 - width, suffix);
        }
    }
}
