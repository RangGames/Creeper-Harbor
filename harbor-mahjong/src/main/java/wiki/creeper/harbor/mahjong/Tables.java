package wiki.creeper.harbor.mahjong;

import io.papermc.paper.dialog.Dialog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.mahjong.engine.BotLevel;
import wiki.creeper.harbor.mahjong.engine.Cue;
import wiki.creeper.harbor.mahjong.engine.Game;
import wiki.creeper.harbor.mahjong.engine.GameSettings;
import wiki.creeper.harbor.mahjong.engine.Screen;

/** All tables and seated players of this server. Main thread. */
final class Tables {

    /** Most tables open at once (proposed value). */
    static final int MAX_TABLES = 16;

    /** How long a dropped player's seat waits for them (proposed value). */
    static final long RESERVE_TICKS = 20L * 30;

    private final HarborApi api;
    private final MessageService msg;
    private final Board board;
    private final Seating seating;
    private final MahjongDialog dialog;
    private final Records records;
    private final RoomDialog room;
    private final Ranked ranked;
    private final Overlay overlay;

    /** Seated players, readable from the async chat thread. */
    private final Map<UUID, Integer> seatedIds = new java.util.concurrent.ConcurrentHashMap<>();

    private final Map<Integer, Table> tables = new LinkedHashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private int nextId = 1;
    private long now;

    Tables(
            HarborApi api,
            Board board,
            Seating seating,
            MahjongDialog dialog,
            Records records,
            RoomDialog room,
            Ranked ranked) {
        this.records = records;
        this.room = room;
        this.ranked = ranked;
        this.overlay = new Overlay(api.messages());
        this.api = api;
        this.msg = api.messages();
        this.board = board;
        this.seating = seating;
        this.dialog = dialog;
    }

    @Nullable Session session(UUID id) {
        return sessions.get(id);
    }

    void puzzleSeat(UUID id, boolean active) {
        if (active) {
            seatedIds.put(id, 0);
            ranked.remove(id);
        } else seatedIds.remove(id);
    }

    Iterable<Session> sessions() {
        return List.copyOf(sessions.values());
    }

    // ------------------------------------------------------------------ opening

    /** You and three bots, starting at once. */
    void solo(Player p, BotLevel level) {
        if (!canOpen(p)) {
            return;
        }
        Table t = newTable(null, p.getUniqueId(), level, false);
        if (seat(p, t, 0)) {
            t.game.start();
        } else {
            close(t);
        }
    }

    /** A private table that waits for friends; the host starts it from the screen. */
    void create(Player p, BotLevel level) {
        if (!canOpen(p)) {
            return;
        }
        String code;
        do {
            code = Integer.toString(ThreadLocalRandom.current().nextInt(1000, 10000));
        } while (byCode(code) != null);
        Table t = newTable(code, p.getUniqueId(), level, false);
        if (seat(p, t, 0)) {
            msg.send(p, "mahjong.created", Placeholder.unparsed("code", code));
            Session s = sessions.get(p.getUniqueId());
            if (s != null) {
                overlay.notify(
                        s,
                        msg.get("mahjong.notice.created", Placeholder.unparsed("code", code)),
                        now);
                s.noticeUntil = now + Overlay.NOTICE_TICKS * 3;
            }
        } else {
            close(t);
        }
    }

    void join(Player p, String code) {
        if (seated(p.getUniqueId())) {
            msg.send(p, "mahjong.already");
            return;
        }
        Table t = byCode(code);
        if (t == null) {
            msg.send(p, "mahjong.no_room");
            return;
        }
        int seat = t.freeSeat(now);
        if (seat < 0) {
            msg.send(p, "mahjong.room_full");
            return;
        }
        if (seat(p, t, seat)) {
            announce(t, "mahjong.notice.joined", p.getName());
        }
    }

    private boolean canOpen(Player p) {
        if (seated(p.getUniqueId())) {
            msg.send(p, "mahjong.already");
            return false;
        }
        if (dialog.dialog() == null || board.world() == null) {
            msg.send(p, "mahjong.unavailable");
            return false;
        }
        if (tables.size() >= MAX_TABLES) {
            msg.send(p, "mahjong.full");
            return false;
        }
        return true;
    }

    private Table newTable(@Nullable String code, UUID host, BotLevel level, boolean ranked) {
        int id = nextId++;
        Table[] holder = new Table[1];
        Game game =
                new Game(
                        ThreadLocalRandom.current().nextLong(),
                        (cue, seat) -> {
                            Table t = holder[0];
                            if (t != null) {
                                cue(t, cue, seat);
                            }
                        },
                        GameSettings.DEFAULT);
        Table t = new Table(id, code, host, game, level, ranked);
        holder[0] = t;
        tables.put(id, t);
        return t;
    }

    private @Nullable Table byCode(String code) {
        for (Table t : tables.values()) {
            if (code.equals(t.code)) {
                return t;
            }
        }
        return null;
    }

    private boolean seat(Player p, Table t, int seat) {
        int slot = board.claim();
        if (slot < 0) {
            msg.send(p, "mahjong.unavailable");
            return false;
        }
        Session s = new Session(p.getUniqueId(), p.getName(), t, seat, slot);
        t.seats[seat] = s;
        t.reserved[seat] = null;
        t.game.setHuman(seat, true);
        sessions.put(p.getUniqueId(), s);
        seatedIds.put(p.getUniqueId(), s.table.id);
        ranked.remove(p.getUniqueId());
        s.coach = t.code == null && !t.ranked && t.level == BotLevel.EASY;
        seating.enter(p, s);
        if (s.camera == null) {
            leave(p, true);
            return false;
        }
        s.reopenIn = 3;
        return true;
    }

    // ------------------------------------------------------------------ leaving

    /** The player leaves; a bot plays on. {@code teleport} false when they are moved already. */
    void leave(Player p, boolean teleport) {
        Session s = sessions.remove(p.getUniqueId());
        if (s == null) {
            msg.send(p, "mahjong.not_in");
            return;
        }
        seating.exit(p, s, teleport);
        unseat(s, false);
        announce(s.table, "mahjong.notice.left", s.name);
    }

    /** Disconnect: like leaving, but the seat waits a while for a rejoin. */
    void dropped(Player p) {
        Session s = sessions.remove(p.getUniqueId());
        if (s == null) {
            return;
        }
        seating.exit(p, s, true);
        unseat(s, true);
    }

    private void unseat(Session s, boolean reserve) {
        seatedIds.remove(s.id);
        Table t = s.table;
        t.seats[s.seat] = null;
        t.game.setHuman(s.seat, false);
        board.release(s.slot);
        if (t.humans() == 0) {
            close(t);
            return;
        }
        if (reserve && t.game.running()) {
            t.reserved[s.seat] = s.id;
            t.reservedUntil[s.seat] = now + RESERVE_TICKS;
        }
        if (t.host.equals(s.id)) {
            for (Session o : t.seats) {
                if (o != null) {
                    t.host = o.id;
                    break;
                }
            }
        }
    }

    /** Back after a disconnect: the held seat, if it is still there. */
    boolean rejoin(Player p) {
        for (Table t : tables.values()) {
            int seat = t.reservedSeat(p.getUniqueId(), now);
            if (seat >= 0 && seat(p, t, seat)) {
                Session s = sessions.get(p.getUniqueId());
                if (s != null) {
                    overlay.notify(s, msg.get("mahjong.rejoined"), now);
                }
                return true;
            }
        }
        return false;
    }

    private void close(Table t) {
        tables.remove(t.id);
        t.game.abort();
        for (int i = 0; i < 4; i++) {
            Session s = t.seats[i];
            if (s == null) {
                continue;
            }
            sessions.remove(s.id);
            seatedIds.remove(s.id);
            board.release(s.slot);
            t.seats[i] = null;
            Player p = Bukkit.getPlayer(s.id);
            if (p != null) {
                seating.exit(p, s, true);
            }
        }
    }

    /** Admin: closes a table, everyone back where they were. */
    boolean stop(int id) {
        Table t = tables.get(id);
        if (t == null) {
            return false;
        }
        close(t);
        return true;
    }

    List<String> describe() {
        List<String> out = new ArrayList<>();
        for (Table t : tables.values()) {
            out.add("#" + t.id + " " + t.describe());
        }
        return out;
    }

    void shutdown() {
        for (Table t : List.copyOf(tables.values())) {
            close(t);
        }
    }

    // ------------------------------------------------------------------ input

    /** A click on the screen ({@code ev} as numbered by the original layout). */
    void click(Player p, int ev) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null) {
            return;
        }
        Game g = s.table.game;
        int seat = s.seat;
        if (ev != 26) {
            s.quitConfirm = false;
        }
        switch (ev) {
            case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13 -> {
                var _ = g.discardSlot(seat, ev);
            }
            case 14 -> {
                if (!g.declareTsumo(seat)) {
                    var _ = g.ron(seat);
                }
            }
            case 15 -> {
                var _ = g.ron(seat);
            }
            case 16 -> {
                var _ = g.toggleRiichi(seat);
            }
            case 17 -> {
                var _ = g.pon(seat);
            }
            case 18, 19 -> {
                if (!g.declareKan(seat, ev - 18)) {
                    var _ = g.callKan(seat);
                }
            }
            case 20, 21, 22 -> {
                var _ = g.chi(seat, ev - 20);
            }
            case 23 -> {
                var _ = g.pass(seat);
            }
            case 24 -> g.next(seat);
            case 25 -> newGame(p, s);
            case 26 -> {
                if (s.quitConfirm) {
                    leave(p, true);
                    return;
                }
                s.quitConfirm = true;
            }
            default -> {
                // unknown area
            }
        }
        s.reopenIn = 1;
    }

    private void newGame(Player p, Session s) {
        if (s.table.game.running()) {
            return;
        }
        openRoom(p, s);
    }

    private void openRoom(Player p, Session s) {
        room.open(p, s, a -> roomAction(p, a));
    }

    /** A button of the room screen. */
    void roomAction(Player p, RoomDialog.Action a) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null) {
            return;
        }
        Table t = s.table;
        boolean host = t.host.equals(s.id) && !t.ranked;
        if (t.game.running() && a != RoomDialog.Action.COACH) {
            a = RoomDialog.Action.BACK;
        }
        switch (a) {
            case COACH -> s.coach = !s.coach;
            case BACK -> {
                s.inRoom = false;
                s.reopenIn = 1;
                return;
            }
            case START -> {
                if (host) {
                    startMatch(t);
                    return;
                }
            }
            default -> {
                if (host) {
                    t.rules = RoomRules.apply(t.rules, a);
                    if (a == RoomDialog.Action.BOTS) {
                        t.level = RoomRules.nextLevel(t.level);
                    }
                    overlay.notifyTable(t, msg.get("mahjong.notice.rules"), now);
                }
            }
        }
        openRoom(p, s);
    }

    private void startMatch(Table t) {
        t.game.setRules(t.rules);
        t.game.setBotLevel(t.level);
        t.game.start();
        for (Session o : t.seats) {
            if (o != null) {
                o.inRoom = false;
                o.reopenIn = 1;
            }
        }
    }

    /** ESC or the dialog's own button: ask before leaving. */
    void exitPressed(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null) {
            return;
        }
        api.dialogs()
                .confirm(
                        p,
                        msg.get("mahjong.leave_title"),
                        List.of(msg.get("mahjong.leave_body")),
                        msg.get("mahjong.leave_yes"),
                        msg.get("mahjong.leave_no"),
                        yes -> {
                            if (!sessions.containsKey(p.getUniqueId())) {
                                return;
                            }
                            if (yes) {
                                leave(p, true);
                            } else {
                                show(p);
                            }
                        });
    }

    private void show(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s != null && s.inRoom) {
            return;
        }
        Dialog d = s != null ? dialog.dialog(s.titleShown) : dialog.dialog();
        if (d != null) {
            p.showDialog(d);
        }
    }

    // ------------------------------------------------------------------ tick

    void tick() {
        now++;
        if (now % 20 == 0) {
            List<Player> four = ranked.poll(this::seated);
            if (!four.isEmpty()) {
                startRanked(four);
            }
        }
        for (Table t : List.copyOf(tables.values())) {
            t.game.tick();
            for (Session s : t.seats) {
                if (s == null) {
                    continue;
                }
                Player p = Bukkit.getPlayer(s.id);
                if (p == null) {
                    continue;
                }
                byte[] next = Screen.encode(t.game, s.seat, s.quitConfirm);
                board.write(s.slot, s.shown, next);
                s.shown = next;
                if (now % 20 == 0 || s.reopenIn == 2) {
                    seating.keep(p, s);
                }
                room.askNineTerminals(p, s, () -> sessions.get(p.getUniqueId()) == s);
                Component title = overlay.title(s, now);
                if (!title.equals(s.titleShown)) {
                    s.titleShown = title;
                    if (s.reopenIn == 0 && !s.inRoom) {
                        s.reopenIn = 1;
                    }
                }
                if (s.reopenIn > 0 && --s.reopenIn == 0) {
                    show(p);
                }
            }
        }
    }

    // ------------------------------------------------------------------ match events

    private void cue(Table t, Cue cue, int seat) {
        TableSounds.cue(t, cue, seat);
        if (cue == Cue.END) {
            record(t);
        }
        overlay.resultNotice(t, cue, now);
    }

    private void record(Table t) {
        if (t.ranked) {
            ranked.finish(
                    t,
                    (id, line) -> {
                        Session s = sessions.get(id);
                        Player p = Bukkit.getPlayer(id);
                        if (s != null) {
                            overlay.notify(s, line, now);
                            s.noticeUntil = now + Overlay.NOTICE_TICKS * 3;
                        } else if (p != null) {
                            p.sendMessage(line);
                        }
                    });
        }
        String mode = t.mode();
        for (int s = 0; s < 4; s++) {
            Session x = t.seats[s];
            if (x != null) {
                records.add(x.id, mode, t.game.rank(s), t.game.score(s));
            }
        }
    }

    Records records() {
        return records;
    }

    private void announce(Table t, String key, String name) {
        overlay.notifyTable(t, msg.get(key, Placeholder.unparsed("player", name)), now);
    }

    // ------------------------------------------------------------------ chat and ranked

    /** Whether a player is seated (any thread). */
    boolean seated(UUID id) {
        return seatedIds.containsKey(id);
    }

    /** Puzzle seats have no table audience. */
    int chatTable(UUID id) {
        return seatedIds.getOrDefault(id, 0);
    }

    /** A chat line from a seated player goes over their table. */
    void tableChat(Player from, int expected, Component message) {
        Session s = sessions.get(from.getUniqueId());
        if (s != null && from.isOnline() && s.table.id == expected) {
            String body =
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                            .plainText()
                            .serialize(message);
            api.playerLog()
                    .record(
                            s.id,
                            "chat",
                            wiki.creeper.harbor.common.chat.ChatChannel.MAHJONG.action(),
                            wiki.creeper.harbor.common.chat.ChatChannel.detail(
                                    "table=" + expected, body));
            overlay.notifyTable(
                    s.table,
                    msg.get(
                            "mahjong.notice.chat",
                            Placeholder.unparsed("player", s.name),
                            Placeholder.component("message", message)),
                    now);
        }
    }

    Ranked ranked() {
        return ranked;
    }

    /** Four queued players: a ranked table, everyone seated, the match starts. */
    private void startRanked(List<Player> four) {
        if (tables.size() >= MAX_TABLES || dialog.dialog() == null || board.world() == null) {
            for (Player p : four) {
                msg.send(p, "mahjong.full");
            }
            return;
        }
        Table t = newTable(null, four.get(0).getUniqueId(), BotLevel.NORMAL, true);
        for (int i = 0; i < 4; i++) {
            Player p = four.get(i);
            t.owners[i] = p.getUniqueId();
            t.ownerNames[i] = p.getName();
            if (!seat(p, t, i)) {
                close(t);
                return;
            }
        }
        overlay.notifyTable(t, msg.get("mahjong.rank.start"), now);
        startMatch(t);
    }

    Component title() {
        return msg.get("mahjong.title");
    }
}
