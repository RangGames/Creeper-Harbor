package wiki.creeper.harbor.social;

import java.util.List;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.social.fortune.FortuneRules;

/** Social content types. Uses no server API, so harbor-tools (CI) validates with the same code. */
public final class SocialContent {

    public static final List<ContentType<?>> TYPES = List.of(FortuneRules.TYPE);

    private SocialContent() {}
}
