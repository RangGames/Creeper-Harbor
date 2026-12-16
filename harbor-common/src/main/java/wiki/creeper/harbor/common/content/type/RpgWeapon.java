package wiki.creeper.harbor.common.content.type;

import java.math.BigDecimal;
import java.util.Optional;
import wiki.creeper.harbor.common.id.ItemId;

/** Shared by equipment tooltips and RPG encounters. */
public record RpgWeapon(int attack, int hitTicks) {
    private static final ItemId NET = ItemId.parse("item/tool/bugnet");

    public static Optional<RpgWeapon> from(ItemDef item, Balance balance) {
        if (!NET.equals(item.id())) return Optional.empty();
        double value = item.stats().getOrDefault("rpg_attack", 0.0);
        if (!(value >= 1 && value <= Integer.MAX_VALUE && value == Math.rint(value))) {
            return Optional.empty();
        }
        return Optional.of(
                new RpgWeapon((int) value, Math.max(1, balance.integer("rpg.hit_ticks", 10))));
    }

    public String seconds() {
        return BigDecimal.valueOf(hitTicks * 5L, 2).stripTrailingZeros().toPlainString();
    }
}
