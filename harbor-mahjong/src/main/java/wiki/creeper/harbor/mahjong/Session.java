package wiki.creeper.harbor.mahjong;

import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/** One player at a table: their seat, board slot and camera. Main thread. */
final class Session extends CameraSeat {

    final UUID id;
    final String name;
    final Table table;
    final int seat;

    /** Bytes the board shows now (null: nothing written yet). */
    byte @Nullable [] shown;

    /** Quit was pressed once (the shader asks again). */
    boolean quitConfirm;

    /** Ticks until the dialog is shown again (0 = not pending). */
    int reopenIn;

    /** A short line over the table (table news, table chat) until {@link #noticeUntil}. */
    @Nullable Component notice;

    long noticeUntil;

    /** Coach line while it is this player's discard; key of the turn it was made for. */
    @Nullable Component coachLine;

    String coachKey = "";

    /** Shows the coach line on this player's turns. */
    boolean coach;

    /** Title of the dialog shown now. */
    Component titleShown = Component.empty();

    /** Turn key the nine-terminals question was asked for. */
    String nineKey = "";

    /** The room screen is open: do not bring the table dialog over it. */
    boolean inRoom;

    Session(UUID id, String name, Table table, int seat, int slot) {
        super(slot, Seating.POST);
        this.id = id;
        this.name = name;
        this.table = table;
        this.seat = seat;
    }
}
