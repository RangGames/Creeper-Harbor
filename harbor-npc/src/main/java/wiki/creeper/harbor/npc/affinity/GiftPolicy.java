package wiki.creeper.harbor.npc.affinity;

import java.util.Set;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborItem;

/** Only recognized gifts may be consumed. A reaction table cannot unlock protected equipment. */
final class GiftPolicy {
    private GiftPolicy() {}

    static boolean spare(int count, int reserved) {
        return count > Math.max(0, reserved);
    }

    static boolean allows(HarborItem item, ContentSnapshot content, Set<HarborId> listed) {
        return switch (item) {
            case HarborItem.Fish fish -> content.get(FishDef.TYPE, fish.species().id()).isPresent();
            case HarborItem.Plain plain ->
                    content.get(ItemDef.TYPE, plain.id().id())
                            .filter(ItemDef::tradeable)
                            .map(
                                    def ->
                                            switch (def.type()) {
                                                case FOOD, MATERIAL -> true;
                                                case BAIT -> listed.contains(plain.id().id());
                                                default -> false;
                                            })
                            .orElse(false);
        };
    }
}
