package wiki.creeper.harbor.social.hud;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import net.kyori.adventure.text.Component;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.shop.api.PassHudService;
import wiki.creeper.harbor.shop.api.PearlService;

/** Bridge (loaded only when Harbor-Shop is enabled): the current voyage log. */
final class PassLines {

    private PassLines() {}

    static ToLongFunction<UUID> pearls(HarborApi api) {
        return id -> api.service(PearlService.class).map(p -> p.balance(id).total()).orElse(0L);
    }

    static Function<UUID, Optional<Component>> source(HarborApi api) {
        return player -> api.service(PassHudService.class).flatMap(t -> t.line(player));
    }
}
