package wiki.creeper.harbor.quest.logic;

/** Pure input timeline for authored fieldwork. Partial attempts are local to a single encounter. */
public final class FieldGesture {
    // Proposed timings in server ticks. A fit cycles while held so a missed window can be retried.
    public static final int LOOK_TICKS = 30;
    public static final int FIT_START = 24;
    public static final int FIT_END = 48;
    public static final int FIT_PERIOD = 64;
    public static final int TAP_INTERVAL = 4;
    public static final int TAP_TIMEOUT = 80;
    private int held;
    private int taps;
    private int lastTap;

    public enum Signal {
        IDLE,
        LOOK,
        HOLD,
        RELEASE,
        RETRY,
        TAP,
        DONE
    }

    public Signal sample(String target, boolean sneaking, boolean lookingDown, int tick) {
        return switch (target) {
            case "gesture/look" -> {
                held = sneaking && lookingDown ? held + 2 : 0;
                yield held >= LOOK_TICKS ? Signal.DONE : held > 0 ? Signal.LOOK : Signal.IDLE;
            }
            case "gesture/fit" -> {
                if (sneaking) {
                    held = held % FIT_PERIOD + 2;
                    yield green() ? Signal.RELEASE : held > FIT_END ? Signal.RETRY : Signal.HOLD;
                }
                boolean fit = green();
                held = 0;
                yield fit ? Signal.DONE : Signal.IDLE;
            }
            case "gesture/tap" -> {
                expire(tick);
                yield taps > 0 ? Signal.TAP : Signal.IDLE;
            }
            default -> Signal.IDLE;
        };
    }

    public int value() {
        return Math.max(taps, held);
    }

    public Signal tap(int tick) {
        expire(tick);
        if (taps == 0 || tick - lastTap >= TAP_INTERVAL) {
            lastTap = tick;
            taps++;
        }
        return taps >= 3 ? Signal.DONE : Signal.TAP;
    }

    private void expire(int tick) {
        if (tick - lastTap > TAP_TIMEOUT) taps = 0;
    }

    private boolean green() {
        return held >= FIT_START && held <= FIT_END;
    }
}
