package wiki.creeper.harbor.boss.encounter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.logic.FxBus;
import wiki.creeper.harbor.boss.logic.Qte;

/**
 * Shader HUD prompts in place of subtitles (proposed): QTE key caps, the dodge and pull key, the
 * danger warning, weak point, mud on the line and the fall countdown are drawn by the overlay pass
 * from this viewer's prompt slots ({@code FxBus.PROMPT_BASE}..). Viewers without the boss page
 * (shader effects off) get false from every {@code show} and keep the subtitle. Main thread only.
 */
final class BossPrompts {

    private record Prompt(int kind, int start, int ticks, int keys, int state, int judged) {}

    private final Encounter e;
    private final Map<UUID, Prompt> shown = new HashMap<>();

    BossPrompts(Encounter e) {
        this.e = e;
    }

    /** Whether this player sees the shader HUD (else the caller sends the subtitle). */
    boolean on(Player p) {
        return !e.fx.tiles(p);
    }

    /** Shows a prompt of a kind for some ticks. False when the player has no shader HUD. */
    boolean show(Player p, int kind, int arg, long ticks) {
        if (!on(p)) {
            return false;
        }
        shown.put(
                p.getUniqueId(),
                new Prompt(kind | (arg << 4), stamp(), length(ticks), 0, 0, FxBus.NEVER));
        return true;
    }

    /** QTE key caps: the whole sequence, judged inputs colored, the current one counting down. */
    boolean qte(Player p, Qte.Track t, boolean inverted, long now) {
        if (!on(p)) {
            return false;
        }
        List<Qte.Key> keys = t.keys();
        int n = Math.min(keys.size(), 5);
        int packed = 0;
        for (int i = 0; i < n; i++) {
            packed |= keyCode(keys.get(i)) << (i * 3);
        }
        List<Boolean> results = t.results();
        int ok = 0;
        for (int i = 0; i < Math.min(results.size(), 5); i++) {
            if (results.get(i)) {
                ok |= 1 << i;
            }
        }
        int index = Math.min(t.index(), n);
        int state = index | (n << 3) | (inverted ? 1 << 6 : 0) | (ok << 8);
        Prompt old = shown.get(p.getUniqueId());
        boolean judged = old != null && (old.kind & 15) == FxBus.P_QTE && old.state != state;
        int start = stamp();
        long ticks = t.done() ? 400 : t.remaining(now) + 2;
        shown.put(
                p.getUniqueId(),
                new Prompt(
                        FxBus.P_QTE,
                        start,
                        length(ticks),
                        packed,
                        state,
                        judged ? start : old != null ? old.judged : FxBus.NEVER));
        return true;
    }

    /** Dodge or pull answered: right (green) or the wrong key (red jolt). */
    void judge(UUID id, int kind, boolean right) {
        Prompt p = shown.get(id);
        if (p != null && (p.kind & 15) == kind) {
            shown.put(id, new Prompt(p.kind, p.start, p.ticks, p.keys, right ? 1 : 2, stamp()));
        }
    }

    /** Removes this player's prompt if it is of this kind. */
    void clear(UUID id, int kind) {
        Prompt p = shown.get(id);
        if (p != null && (p.kind & 15) == kind) {
            shown.remove(id);
        }
    }

    void clearAll() {
        shown.clear();
    }

    /** Changes whenever this player's prompt changes (BossFx resends the effects display). */
    int key(UUID id) {
        return Objects.hashCode(shown.get(id));
    }

    /** The prompt slots appended to this viewer's effects text. */
    Component append(UUID id, Component text) {
        Prompt p = shown.get(id);
        int[] v =
                p == null
                        ? new int[] {0, FxBus.NEVER, 1, 0, 0, FxBus.NEVER}
                        : new int[] {p.kind, p.start, p.ticks, p.keys, p.state, p.judged};
        Component out = text;
        for (int i = 0; i < v.length; i++) {
            out =
                    out.append(
                            Component.text(
                                    BossFx.GLYPH,
                                    TextColor.color(FxBus.glyph(FxBus.PR_KIND + i, v[i]))));
        }
        return out;
    }

    /** Key code the shader draws (1 W, 2 S, 3 A, 4 D, 5 space, 6 shift). */
    private static int keyCode(Qte.Key key) {
        return switch (key) {
            case FORWARD -> 1;
            case BACKWARD -> 2;
            case LEFT -> 3;
            case RIGHT -> 4;
            case JUMP -> 5;
            case SNEAK -> 6;
        };
    }

    private int stamp() {
        return FxBus.stamp(e.world.getGameTime());
    }

    private static int length(long ticks) {
        return Math.clamp(ticks, 1, 0xFFFE);
    }
}
