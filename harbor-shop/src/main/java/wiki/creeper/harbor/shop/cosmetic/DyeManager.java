package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.bukkit.Color;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.data.CosmeticDyes;

/**
 * Dyeing cosmetics (proposed; the HMCCosmetics dye menu, written fresh). A cosmetic marked {@code
 * dyeable} in cosmetics.yml can be given a color per owner, free of charge. The color goes on the
 * look item as {@code minecraft:dyed_color}: equipment layers marked {@code dyeable} and item model
 * faces with a {@code minecraft:dye} tint use it, everything else ignores it. Colors are kept in
 * the player component {@link CosmeticDyes} (cosmetics_owned.dye) and written at once. Main thread
 * only.
 */
public final class DyeManager {

    private final ShopRuntime rt;
    private final List<Consumer<Player>> redraw = new CopyOnWriteArrayList<>();

    public DyeManager(ShopRuntime rt) {
        this.rt = rt;
    }

    /** Called with the wearer after one of their colors changed (to draw their looks again). */
    public void onChange(Consumer<Player> action) {
        redraw.add(action);
    }

    public CosmeticDyes dyes(UUID player) {
        return rt.online(player).map(p -> p.get(CosmeticDyes.COMPONENT)).orElse(CosmeticDyes.EMPTY);
    }

    /** The color the player picked for a dyeable cosmetic, or null for its own color. */
    public @Nullable Color color(UUID player, CosmeticDef def) {
        if (!def.dyeable()) {
            return null;
        }
        Integer rgb = dyes(player).color(def.id());
        return rgb == null ? null : Color.fromRGB(rgb & 0xFFFFFF);
    }

    /**
     * Sets (or with null clears) the color of an owned dyeable cosmetic.
     *
     * @return false if it is not dyeable or not owned
     */
    public boolean set(Player player, CosmeticDef def, @Nullable Integer rgb) {
        UUID uuid = player.getUniqueId();
        if (!def.dyeable() || !rt.profile(uuid).owns(def.id())) {
            return false;
        }
        Integer value = rgb == null ? null : rgb & 0xFFFFFF;
        rt.online(uuid)
                .ifPresent(
                        p ->
                                p.set(
                                        CosmeticDyes.COMPONENT,
                                        p.get(CosmeticDyes.COMPONENT).with(def.id(), value)));
        var _ =
                rt.api()
                        .database()
                        .asyncVoid(
                                c -> {
                                    var _ = CosmeticDyes.save(c, uuid, def.id(), value);
                                })
                        .exceptionally(
                                e -> {
                                    rt.log().error("염색 저장 실패 {} {}", uuid, def.id(), e);
                                    return null;
                                });
        redraw.forEach(action -> action.accept(player));
        return true;
    }

    /** Puts a dye color on a look item (nothing for null). */
    public static void tint(ItemStack stack, @Nullable Color color) {
        if (color != null) {
            stack.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(color));
        }
    }
}
