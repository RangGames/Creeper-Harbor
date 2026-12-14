package wiki.creeper.harbor.social.hud;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.api.TitleService;

/** Bridge (loaded only when Harbor-Season is enabled): the equipped title with its colours. */
final class SeasonTitles {

    private SeasonTitles() {}

    static Function<UUID, Optional<Component>> source(HarborApi api) {
        return player -> api.service(TitleService.class).flatMap(t -> t.equippedDisplay(player));
    }
}
