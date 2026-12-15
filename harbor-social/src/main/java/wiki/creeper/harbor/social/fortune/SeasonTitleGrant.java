package wiki.creeper.harbor.social.fortune;

import java.util.UUID;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.api.TitleService;

/** Bridge (used only when Harbor-Season is enabled): grants the stamp title. */
final class SeasonTitleGrant {

    private SeasonTitleGrant() {}

    static void grant(HarborApi api, UUID player, String title, String ref) {
        api.service(TitleService.class)
                .ifPresent(
                        t -> {
                            var _ = t.grant(player, new TitleId(HarborId.parse(title)), ref);
                        });
    }
}
