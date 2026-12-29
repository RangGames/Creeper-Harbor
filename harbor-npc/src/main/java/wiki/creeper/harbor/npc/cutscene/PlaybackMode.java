package wiki.creeper.harbor.npc.cutscene;

import wiki.creeper.harbor.npc.api.CutsceneResult;

enum PlaybackMode {
    STORY,
    REPLAY;

    boolean advances(CutsceneResult result) {
        return this == STORY && result.completed();
    }

    // Visual listeners still need the end event to release per-viewer effects.
    // A replay never signals story completion, even on the final frame.
    CutsceneResult storyResult(CutsceneResult result) {
        return this == REPLAY ? CutsceneResult.CANCELLED : result;
    }
}
