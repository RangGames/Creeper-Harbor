package wiki.creeper.harbor.social.profile;

import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.MiniMessage;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.api.TitleService;

/** Bridge (loaded only when Harbor-Season is enabled): the equipped title as MiniMessage. */
final class TitleFacts {

    private TitleFacts() {}

    static void put(HarborApi api, UUID player, Map<String, String> out) {
        api.service(TitleService.class)
                .ifPresent(
                        t ->
                                out.put(
                                        "title",
                                        t.equippedDisplay(player)
                                                .map(c -> MiniMessage.miniMessage().serialize(c))
                                                .orElse("")));
    }
}
