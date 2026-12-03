package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.id.HarborId;

/**
 * Cosmetic drops of boss loot (proposed). Boss does not depend on Shop at compile time outside the
 * plugin's ShopHook, so the grant goes through a {@link Grant} that hook installs when Harbor-Shop
 * is enabled; without Shop nothing is rolled. A cosmetic the player already owns is skipped, and
 * Shop's owned table keeps a second grant from doing anything.
 */
public final class CosmeticLoot {

    /** Grants one cosmetic (Shop CosmeticService#grant, source BOSS). */
    @FunctionalInterface
    public interface Grant {
        void grant(UUID player, HarborId cosmetic, String refId);
    }

    /** Ownership check (Shop CosmeticService#owns). */
    @FunctionalInterface
    public interface Owns {
        boolean owns(UUID player, HarborId cosmetic);
    }

    private @Nullable Grant grant;
    private @Nullable Owns owns;

    CosmeticLoot() {}

    /** Installed by the plugin's Shop hook (main thread, after startup). */
    public void install(Grant grant, Owns owns) {
        this.grant = grant;
        this.owns = owns;
    }

    /** Rolls the cosmetic drops for one player (empty without Shop). */
    List<HarborId> roll(UUID player, BossDef.Loot loot, SplittableRandom random) {
        Owns check = owns;
        if (grant == null || check == null || loot.cosmetics().isEmpty()) {
            return List.of();
        }
        List<HarborId> out = new ArrayList<>();
        for (BossDef.CosmeticDrop drop : loot.cosmetics()) {
            if (random.nextDouble() < drop.chance() && !check.owns(player, drop.cosmetic())) {
                out.add(drop.cosmetic());
            }
        }
        return out;
    }

    /** Grants rolled cosmetics after the clear reward committed (reference boss:&lt;id&gt;). */
    void grant(UUID player, List<HarborId> cosmetics, UUID encounter) {
        Grant g = grant;
        if (g == null) {
            return;
        }
        for (HarborId c : cosmetics) {
            g.grant(player, c, "boss:" + encounter);
        }
    }
}
