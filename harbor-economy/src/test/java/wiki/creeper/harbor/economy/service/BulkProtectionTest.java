package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.service.SellProtection.Reason;

class BulkProtectionTest {
    private static SellService.Line line(int slot, int amount, Reason reason) {
        ItemStack stack =
                new ItemStack() {
                    @Override
                    public int getAmount() {
                        return amount;
                    }
                };
        var item =
                new HarborItem.Fish(
                        FishId.parse("fish/breakwater_rockfish"),
                        20,
                        Quality.of(2),
                        new PlayerRef(UUID.randomUUID(), "Tester"),
                        new SeasonId(1),
                        Instant.EPOCH,
                        null,
                        1);
        return new SellService.Line(slot, stack, item, 15L * amount, reason);
    }

    @Test
    void bigDealSkipsProtectedStacksBeforeApplyingTheLimit() {
        var allowed = line(2, 32, Reason.NONE);
        var last = line(5, 32, Reason.NONE);
        List<SellService.Line> all =
                List.of(
                        line(0, 2, Reason.LOCKED),
                        line(1, 1, Reason.UNIQUE),
                        allowed,
                        line(3, 1, Reason.MAX_QUALITY),
                        line(4, 33, Reason.NONE),
                        last);
        assertEquals(List.of(allowed, last), SellService.pickBulk(all, 64));
        assertTrue(SellService.pickBulk(all.subList(0, 2), 64).isEmpty());
    }

    @Test
    void openingMinuteDoesNotBypassTheBulkThreshold() {
        var fish = FishId.parse("fish/breakwater_rockfish");
        var balance = new EconomyBalance(Balance.of(Map.of()));
        Instant hour = Instant.parse("2026-12-27T09:00:00Z");
        assertEquals(1.0, MarketEngine.initialBulkCoefficient(fish, hour, 31, 0, balance));
        assertEquals(1.0, MarketEngine.initialBulkCoefficient(fish, hour, 32, 0, balance));
        assertTrue(MarketEngine.initialBulkCoefficient(fish, hour, 33, 0, balance) < 1.0);
        assertEquals(1.0, MarketEngine.initialBulkCoefficient(fish, hour, 33, -1, balance));
    }
}
