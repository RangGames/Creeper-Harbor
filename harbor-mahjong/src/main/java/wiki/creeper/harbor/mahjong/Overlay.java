package wiki.creeper.harbor.mahjong;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.mahjong.engine.Cue;
import wiki.creeper.harbor.mahjong.engine.Game;
import wiki.creeper.harbor.mahjong.engine.Result;

/**
 * The line of text over the table (the dialog title): short table news and table chat, otherwise
 * the coach's advice on the player's own turn. Chat is hidden while seated, so this is where seated
 * players read what concerns them.
 */
final class Overlay {

    /** How long a notice stays (proposed value). */
    static final long NOTICE_TICKS = 20L * 6;

    private final MessageService msg;
    private final List<String> tileNames;

    Overlay(MessageService msg) {
        this.msg = msg;
        this.tileNames = List.of(plain(msg.get("mahjong.coach.tiles")).split(" ", -1));
    }

    private static String plain(Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(c);
    }

    void notify(Session s, Component line, long now) {
        s.notice = line;
        s.noticeUntil = now + NOTICE_TICKS;
    }

    /** Table notices for rare round ends: abortive draws, nagashi mangan, double ron. */
    void resultNotice(Table t, Cue cue, long now) {
        Result r = t.game.result();
        if (r == null) {
            return;
        }
        if (cue == Cue.DRAW_GAME && r.kind() == Result.ABORT) {
            notifyTable(t, msg.get("mahjong.abort." + r.winTile()), now);
        }
        if (cue == Cue.DRAW_GAME && r.kind() == Result.DRAW && r.winTile() > 0) {
            notifyTable(t, msg.get("mahjong.abort.nagashi"), now);
        }
        if (cue == Cue.WIN && t.game.pendingResults() > 0) {
            notifyTable(t, msg.get("mahjong.abort.double_ron"), now);
        }
    }

    void notifyTable(Table t, Component line, long now) {
        for (Session s : t.seats) {
            if (s != null) {
                notify(s, line, now);
            }
        }
    }

    /** Updates the coach line and returns the title the dialog should show now. */
    Component title(Session s, long now) {
        coach(s);
        Component n = s.notice;
        if (n != null && now < s.noticeUntil) {
            return n;
        }
        s.notice = null;
        Component c = s.coachLine;
        return c != null ? c : Component.empty();
    }

    private void coach(Session s) {
        Game g = s.table.game;
        if (!s.coach || g.phase() != Game.TURN || g.current() != s.seat) {
            s.coachLine = null;
            s.coachKey = "";
            return;
        }
        String key = g.round() + ":" + g.honba() + ":" + g.remaining();
        if (key.equals(s.coachKey)) {
            return;
        }
        s.coachKey = key;
        int[] adv = g.advice(s.seat);
        if (adv == null) {
            s.coachLine = null;
            return;
        }
        String tile = adv[0] < tileNames.size() ? tileNames.get(adv[0]) : "?";
        s.coachLine =
                msg.get(
                        adv[1] == 0 ? "mahjong.coach.ready" : "mahjong.coach.line",
                        Placeholder.unparsed("tile", tile),
                        Placeholder.unparsed("shanten", Integer.toString(adv[1])),
                        Placeholder.unparsed("count", Integer.toString(adv[2])));
    }
}
