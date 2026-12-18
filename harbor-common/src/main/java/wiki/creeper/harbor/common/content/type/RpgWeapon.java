package wiki.creeper.harbor.common.content.type;

import java.math.BigDecimal;
import java.util.Optional;
import wiki.creeper.harbor.common.id.ItemId;

/** Shared by equipment tooltips and RPG encounters. */
public record RpgWeapon(int attack, int hitTicks) {
    private static final java.util.Set<ItemId> NETS =
            java.util.Set.of(
                    ItemId.parse("item/tool/bugnet"),
                    ItemId.parse("item/tool/bugnet_coral"),
                    ItemId.parse("item/tool/bugnet_tide"),
                    ItemId.parse("item/tool/bugnet_abyss"));

    public static boolean isNet(ItemId id) {
        return NETS.contains(id);
    }

    public RpgWeapon forged(int level) {
        int n = Math.clamp(level, 0, 10);
        return new RpgWeapon(
                (int) Math.min(Integer.MAX_VALUE, (long) attack + (n + 1) / 2),
                Math.max(1, hitTicks - n / 2));
    }

    public static Optional<RpgWeapon> from(ItemDef item, Balance balance) {
        if (!isNet(item.id())) return Optional.empty();
        double value = item.stats().getOrDefault("rpg_attack", 0.0);
        if (!(value >= 1 && value <= Integer.MAX_VALUE && value == Math.rint(value))) {
            return Optional.empty();
        }
        return Optional.of(
                new RpgWeapon(
                        (int) value,
                        Math.max(
                                1,
                                item.stats()
                                        .getOrDefault(
                                                "rpg_hit_ticks",
                                                (double) balance.integer("rpg.hit_ticks", 10))
                                        .intValue())));
    }

    public String seconds() {
        return BigDecimal.valueOf(hitTicks * 5L, 2).stripTrailingZeros().toPlainString();
    }
}
