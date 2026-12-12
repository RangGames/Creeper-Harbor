package wiki.creeper.harbor.mahjong;

import io.papermc.paper.dialog.Dialog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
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
    private final Map<Integer, Table> tables = new LinkedHashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private int nextId = 1;
    private long now;

    Tables(HarborApi api, Board board, Seating seating, MahjongDialog dialog, Records records) {
        this.records = records;
        this.api = api;
        this.msg = api.messages();
        this.board = board;
        this.seating = seating;
        this.dialog = dialog;
    }

    @Nullable Session session(UUID id) {
        return sessions.get(id);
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
        Table t = newTable(null, p.getUniqueId(), level);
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
        Table t = newTable(code, p.getUniqueId(), level);
        if (seat(p, t, 0)) {
            msg.send(p, "mahjong.created", Placeholder.unparsed("code", code));
        } else {
            close(t);
        }
    }

    void join(Player p, String code) {
        if (sessions.containsKey(p.getUniqueId())) {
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
            announce(t, "mahjong.joined", p.getName());
        }
    }

    private boolean canOpen(Player p) {
        if (sessions.containsKey(p.getUniqueId())) {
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

    private Table newTable(@Nullable String code, UUID host, BotLevel level) {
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
        Table t = new Table(id, code, host, game, level);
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
        seating.enter(p, s);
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
        announce(s.table, "mahjong.left", s.name);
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
                msg.send(p, "mahjong.rejoined");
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
        Table t = s.table;
        if (t.game.running()) {
            return;
        }
        if (t.code != null && !t.host.equals(s.id)) {
            msg.send(p, "mahjong.host_only");
            return;
        }
        t.game.start();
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
        Dialog d = dialog.dialog();
        if (d != null) {
            p.showDialog(d);
        }
    }

    // ------------------------------------------------------------------ tick

    void tick() {
        now++;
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
                if (s.reopenIn > 0 && --s.reopenIn == 0) {
                    show(p);
                }
            }
        }
    }

    // ------------------------------------------------------------------ sounds

    private void cue(Table t, Cue cue, int seat) {
        switch (cue) {
            case DRAW -> {
                Session s = t.seats[seat];
                if (s != null) {
                    play(s, "draw", 0.6f);
                }
            }
            case DISCARD -> playAll(t, "dahai", 1f);
            case RIICHI -> playAll(t, "riichi", 1f);
            case STICK -> playAll(t, "stick", 0.8f);
            case CHI -> playAll(t, "chi", 1f);
            case PON -> playAll(t, "pon", 1f);
            case KAN -> playAll(t, "kan", 1f);
            case FLIP -> playAll(t, "flip", 0.7f);
            case RON -> playAll(t, "ron", 1f);
            case TSUMO -> playAll(t, "tsumo", 1f);
            case WIN -> playAll(t, "win", 0.8f);
            case END -> {
                playAll(t, "win", 0.8f);
                record(t);
            }
            case DRAW_GAME -> playAll(t, "ryuu", 1f);
            case ROUND -> playAll(t, "start", 1f);
        }
    }

    private void record(Table t) {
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

    private static void playAll(Table t, String name, float volume) {
        for (Session s : t.seats) {
            if (s != null) {
                play(s, name, volume);
            }
        }
    }

    private static void play(Session s, String name, float volume) {
        Player p = Bukkit.getPlayer(s.id);
        if (p != null) {
            p.playSound(
                    Sound.sound(Key.key("mahjong", "mj." + name), Sound.Source.MASTER, volume, 1f),
                    Sound.Emitter.self());
        }
    }

    private void announce(Table t, String key, String name) {
        for (Session s : t.seats) {
            Player p = s == null ? null : Bukkit.getPlayer(s.id);
            if (p != null) {
                msg.send(p, key, Placeholder.unparsed("player", name));
            }
        }
    }

    Component title() {
        return msg.get("mahjong.title");
    }
}
