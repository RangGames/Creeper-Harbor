package wiki.creeper.harbor.npc.cutscene;

/** Wait for the viewer to track the camera without advancing the scene. */
final class CameraTracking {
    // Bound both one long outage and repeated short tracking losses in a single scene.
    private static final int MAX_CONSECUTIVE = 100;
    private static final int MAX_PAUSED = 200;
    private int missing;
    private int paused;

    enum Action {
        ADVANCE,
        WAIT,
        RECENTER,
        ATTACH,
        TIMEOUT
    }

    Action next(boolean tracked, boolean following) {
        if (tracked && following && missing == 0) {
            return Action.ADVANCE;
        }
        if (++paused > MAX_PAUSED) {
            return Action.TIMEOUT;
        }
        if (tracked) {
            // The server may still have the old target after the client dropped its entity.
            missing = 0;
            return Action.ATTACH;
        }
        return switch (++missing) {
            case 10, 40, 80 -> Action.RECENTER;
            default -> missing > MAX_CONSECUTIVE ? Action.TIMEOUT : Action.WAIT;
        };
    }
}
