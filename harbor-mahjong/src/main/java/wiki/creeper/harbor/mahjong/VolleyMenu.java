package wiki.creeper.harbor.mahjong;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.object.ObjectContents;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.mahjong.VolleyRecords.Match;
import wiki.creeper.harbor.mahjong.VolleyRecords.PlayerInfo;

final class VolleyMenu {
    private final HarborApi api;
    private final MessageService messages;
    private final DateTimeFormatter time;
    private static final int WIDTH = 288;
    private static final Key BUTTON = Key.key("harbor", "volley");
    private static final Key DEFAULT = Key.key("minecraft", "default");

    VolleyMenu(HarborApi api) {
        this.api = api;
        messages = api.messages();
        time = DateTimeFormatter.ofPattern("MM/dd  HH:mm", Locale.ROOT).withZone(api.time().zone());
    }

    private Component msg(String id, TagResolver... tags) {
        return messages.get("volley.board." + id, tags);
    }

    private Component team(int side) {
        return messages.get(side == 0 ? "volley.blue" : "volley.orange");
    }

    void list(Player p, List<Match> matches) {
        var menu = new DialogMenu(api, p);
        for (var m : matches) {
            var tooltip =
                    Component.text(names(m, 0), NamedTextColor.AQUA)
                            .appendNewline()
                            .append(Component.text(names(m, 1), NamedTextColor.GOLD));
            menu.add(summary(m), tooltip, () -> detail(p, matches, m));
        }
        menu.closeButton(messages.get("dialog_menu.close"), 1);
        menu.show(msg("title"), List.of(matches.isEmpty() ? msg("empty") : header()), 1);
    }

    private static String names(Match m, int side) {
        String first = m.member(side, 0).name();
        return m.size() == 1 ? first : first + ", " + m.member(side, 1).name();
    }

    private Component header() {
        return Row.list()
                .at(10, msg("time"))
                .at(71, msg("mode"))
                .at(108, msg("score"))
                .at(166, msg("result"))
                .at(231, team(0))
                .at(259, team(1))
                .build();
    }

    private Component result(Match m) {
        if (m.winner() < 0) return msg("draw");
        String side = m.winner() == 0 ? "blue" : "orange";
        return msg(side + (m.interrupted() == null ? "_win" : "_forfeit_win"));
    }

    private Component date(Match m) {
        return Component.text(time.format(Instant.ofEpochMilli(m.finishedAt())));
    }

    private static TagResolver size(Match m) {
        return Placeholder.unparsed("size", Integer.toString(m.size()));
    }

    private Component summary(Match m) {
        var row = Row.list().background(m.winner());
        TextColor ink =
                TextColor.color(
                        switch (m.winner()) {
                            case 0 -> 0x103955;
                            case 1 -> 0x52290e;
                            default -> 0x273543;
                        });
        row.at(10, date(m), ink).at(71, msg("match", size(m)), ink);
        if (m.interrupted() != null)
            row.at(108, msg(m.winner() == 0 ? "orange_left" : "blue_left"), ink);
        else row.score(108, m.wins(0), m.wins(1), true, 1);
        row.at(166, result(m), ink);
        for (int side = 0; side < 2; side++) {
            for (int i = 0; i < m.size(); i++)
                row.face(231 + 28 * side + 11 * i, m.member(side, i));
        }
        return row.build();
    }

    private void detail(Player p, List<Match> matches, Match m) {
        var menu = new DialogMenu(api, p);
        menu.add(msg("back"), () -> list(p, matches));
        menu.closeButton(messages.get("dialog_menu.close"), 2);
        menu.show(msg("details"), lines(m), 2);
    }

    // Keep all sets on a shared grid, even if a deuce or forfeit exceeds two digits.
    static int pointDigits(Match m) {
        int largest = 10;
        for (var s : m.scores()) largest = Math.max(largest, Math.max(s.blue(), s.orange()));
        var stopped = m.interrupted();
        if (stopped != null)
            largest = Math.max(largest, Math.max(stopped.blue(), stopped.orange()));
        return Integer.toString(largest).length();
    }

    private List<Component> lines(Match m) {
        List<Component> lines = new ArrayList<>();
        lines.add(Row.detail().at(0, msg("time")).at(66, date(m)).build());
        lines.add(
                Row.detail()
                        .at(0, msg("format"))
                        .at(
                                66,
                                msg(
                                        "rules",
                                        size(m),
                                        Placeholder.unparsed(
                                                "rounds", Integer.toString(m.rounds())),
                                        Placeholder.unparsed("goal", Integer.toString(m.target()))))
                        .build());
        var outcome = Row.detail().at(0, msg("result")).at(66, result(m));
        if (m.interrupted() == null) outcome.score(143, m.wins(0), m.wins(1), false, 1);
        else outcome.at(143, msg(m.winner() == 0 ? "orange_left" : "blue_left"));
        lines.add(outcome.build());
        lines.add(Component.empty());
        for (int side = 0; side < 2; side++) {
            var players = Row.detail().at(0, team(side)).named(66, m.member(side, 0));
            if (m.size() == 2) {
                var second = m.member(side, 1);
                if (players.cursor > 139 || GlyphText.width(Component.text(second.name())) > 76) {
                    lines.add(players.build());
                    players = Row.detail().named(66, second);
                } else players.named(143, second);
            }
            lines.add(players.build());
        }
        lines.add(Component.empty());
        int digits = pointDigits(m);
        int i = 1;
        for (var s : m.scores())
            lines.add(
                    Row.detail()
                            .at(0, msg("round", Placeholder.unparsed("n", Integer.toString(i++))))
                            .score(66, s.blue(), s.orange(), false, digits)
                            .build());
        var partial = m.interrupted();
        if (partial != null && (partial.blue() > 0 || partial.orange() > 0))
            lines.add(
                    Row.detail()
                            .at(0, msg("stopped", Placeholder.unparsed("n", Integer.toString(i))))
                            .score(66, partial.blue(), partial.orange(), false, digits)
                            .build());
        return List.copyOf(lines);
    }

    /** A constant advance keeps each column at the same position on centered dialog rows. */
    static final class Row {
        private final TextComponent.Builder out = Component.text().shadowColor(ShadowColor.none());
        private final int end;
        private float cursor;

        private Row(int from, int end) {
            cursor = from;
            this.end = end;
        }

        static Row list() {
            return new Row(10, WIDTH - 10);
        }

        static Row detail() {
            return new Row(-28, 238);
        }

        private void move(float x) {
            if (cursor != x)
                out.append(Component.text(GlyphText.space(x - cursor)).font(GlyphText.SPACE_FONT));
            cursor = x;
        }

        Row at(float x, Component text) {
            move(x);
            out.append(text);
            cursor += GlyphText.width(text);
            return this;
        }

        Row at(int x, Component text, TextColor color) {
            // An explicit font keeps the custom ink through the default parchment button style.
            String value = PlainTextComponentSerializer.plainText().serialize(text);
            return at(x, Component.text(value, color).font(DEFAULT));
        }

        Row background(int winner) {
            // Two 144 px cells avoid the glyph atlas size limit. Each advances by 145.
            char glyph = (char) (0xe100 + (winner < 0 ? 4 : 2 * winner));
            for (int i = 0; i < 2; i++) {
                move(i * 144);
                out.append(
                        Component.text(
                                        String.valueOf((char) (glyph + i)),
                                        TextColor.color(0xfffffe))
                                .font(BUTTON));
                cursor += 145;
            }
            return this;
        }

        private static final float DIGIT = GlyphText.advance('0');
        private static final float GAP = GlyphText.advance(' ');

        Row score(int x, int blue, int orange, boolean button, int digits) {
            var ink = TextColor.color(button ? 0x203244 : 0xf7f4ed);
            float left = x + GlyphText.advance('■') + GAP;
            float dash = left + DIGIT * digits + GAP;
            float right = dash + GlyphText.advance('-') + GAP;
            float marker = right + DIGIT * digits + GAP;
            at(x, Component.text("■", TextColor.color(button ? 0x0056c8 : 0x57bfff)).font(DEFAULT));
            number(left, blue, digits, ink, button, true);
            at(dash, Component.text("-", ink).font(DEFAULT));
            number(right, orange, digits, ink, button, false);
            return at(
                    marker,
                    Component.text("■", TextColor.color(button ? 0xc64300 : 0xff9b40))
                            .font(DEFAULT));
        }

        private void number(
                float x, int points, int digits, TextColor ink, boolean button, boolean blue) {
            String value = Integer.toString(points);
            for (int i = 0; i < digits; i++) {
                int index = i + value.length() - digits;
                char digit = index < 0 ? '0' : value.charAt(index);
                float origin = x + i * DIGIT;
                // Compensate for Pretendard's outer side bearings at GUI scale 2.
                // Dark button text and light detail text have different visible edges.
                if (blue && i == 0 && (button || "235".indexOf(digit) >= 0)) origin -= .5f;
                if (!blue && i == digits - 1) {
                    origin += DIGIT - GlyphText.advance(digit);
                    if ((button ? "014679" : "169").indexOf(digit) >= 0) origin += .5f;
                }
                at(origin, Component.text(String.valueOf(digit), ink).font(DEFAULT));
            }
        }

        Row face(int x, PlayerInfo player) {
            move(x);
            var head = ObjectContents.playerHead().id(player.id());
            String texture = player.texture();
            if (texture != null)
                head.profileProperty(
                        PlayerHeadObjectContents.property("textures", texture, player.signature()));
            out.append(Component.object(head.build()).font(DEFAULT).color(NamedTextColor.WHITE));
            cursor += 8;
            return this;
        }

        Row named(int x, PlayerInfo player) {
            return face(x, player).at(x + 12, Component.text(player.name()));
        }

        Component build() {
            move(end);
            return out.build();
        }
    }
}
