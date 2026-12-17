package wiki.creeper.harbor.npc.cutscene;

/** Detect two separate sneak presses, ignoring a key already held when playback starts. */
final class SkipGesture {
    private boolean held;
    private boolean armed;
    private int firstPress;

    SkipGesture(boolean held) {
        this.held = held;
    }

    boolean update(boolean sneak, int tick, int window) {
        boolean pressed = sneak && !held;
        held = sneak;
        if (!pressed) {
            return false;
        }
        int elapsed = tick - firstPress;
        if (armed && elapsed >= 0 && elapsed <= window) {
            armed = false;
            return true;
        }
        armed = true;
        firstPress = tick;
        return false;
    }
}
