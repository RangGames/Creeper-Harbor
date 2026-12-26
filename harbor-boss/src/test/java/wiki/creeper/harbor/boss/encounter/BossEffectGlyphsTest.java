package wiki.creeper.harbor.boss.encounter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.FxBus;

class BossEffectGlyphsTest {
    @Test
    void sparseEffectsClearTheirKindAndKeepImpactsAtFixedAddresses() {
        int[] values = new int[FxBus.SLOTS];
        for (int i = 0; i < values.length; i++) values[i] = i * 7;
        for (int mask = 0; mask < (1 << FxBus.FX_MAX); mask++) {
            for (int i = 0; i < FxBus.FX_MAX; i++) {
                values[FxBus.fx(i)] = (mask & (1 << i)) == 0 ? 0 : 0x301;
            }
            var b = Component.text();
            BossFx.appendEffects(b, values);
            var children = b.build().children();
            int index = 0;
            for (int slot = FxBus.FX_BASE; slot < FxBus.SHARED_END; slot++) {
                if (slot < FxBus.IMPACT_BASE) {
                    int relative = slot - FxBus.FX_BASE;
                    int row = relative / FxBus.FX_STRIDE;
                    if ((mask & (1 << row)) == 0 && relative % FxBus.FX_STRIDE != FxBus.FX_KIND)
                        continue;
                }
                assertEquals(
                        FxBus.glyph(slot, values[slot]),
                        Objects.requireNonNull(children.get(index++).color()).value());
            }
            assertEquals(index, children.size());
        }
    }
}
