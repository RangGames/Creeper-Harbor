package wiki.creeper.harbor.mahjong;

/** Do not send a camera packet before its entity has reached the viewer. */
final class TideCamera {
    enum Step {
        WAIT,
        ATTACH,
        READY,
        EXIT
    }

    private boolean reconnect = true;
    private int waiting;
    private int cooldown;

    void refresh() {
        reconnect = true;
    }

    Step step(boolean tracked, boolean targeted) {
        if (cooldown > 0) cooldown--;
        if (!tracked) reconnect = true;
        if (tracked && targeted && !reconnect) {
            waiting = 0;
            return Step.READY;
        }
        // Proposed timeout: return to the lobby with progress intact after five seconds.
        if (++waiting >= 100) return Step.EXIT;
        if (!tracked || cooldown > 0) return Step.WAIT;
        reconnect = false;
        cooldown = 5;
        return Step.ATTACH;
    }
}
