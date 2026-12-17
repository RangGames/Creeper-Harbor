package wiki.creeper.harbor.social.piano;

import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.social.Social;

/** Sets the playable piano furniture up in Harbor-Social. */
public final class Pianos {

    private Pianos() {}

    public static void enable(ModuleContext ctx, Social social) {
        ctx.listen(new PianoListener(social, ctx.tasks()));
    }
}
