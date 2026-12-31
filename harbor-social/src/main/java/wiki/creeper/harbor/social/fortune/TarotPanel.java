package wiki.creeper.harbor.social.fortune;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.gui.Menu;

/** Static title tiles and one animated slot. See models-src/ui/tarot.cjs for the model indices. */
final class TarotPanel extends Menu implements BareScreen {
    static final int FRAMES = 85;
    private static final String MODEL = "harbor:ui/tarot";
    private static final int BACK = 2 * FRAMES + 2 * 22;

    static boolean available(FortuneService fortunes) {
        return ItemModels.available(fortunes.social().api().content().snapshot(), MODEL);
    }

    TarotPanel(boolean picking) {
        super(title(picking), 6);
        guide(GuideTopic.FORTUNE);
        oneShot();
    }

    private static Component title(boolean picking) {
        String tiles =
                picking
                        ? "\ue000\ue020\ue001\ue021\ue001\ue022\ue002\ue023\ue001\ue024\ue001\ue025"
                        : "\ue000\ue010\ue001\ue011\ue001\ue012\ue002\ue013\ue001\ue014\ue001\ue015";
        return Component.text("\ue000\ue006\ue007", NamedTextColor.WHITE)
                .font(Key.key("harbor", "chest"))
                .shadowColor(ShadowColor.none())
                .append(Component.text(tiles).font(Key.key("harbor", "tarot")));
    }

    // Only the three-pile cut uses both direction bits at once.
    static int index(int tick, int direction) {
        if (tick >= 25 && tick < 47 && direction >= 2) {
            return 2 * FRAMES + (direction - 2) * 22 + tick - 25;
        }
        int bank = tick >= 47 && tick < 74 ? direction >> 1 : direction & 1;
        return tick + bank * FRAMES;
    }

    void frame(int tick, int direction) {
        decorate(22, index(tick, direction));
    }

    void counter(int count) {
        decorate(40, BACK + 1 + count);
    }

    private void decorate(int slot, int index) {
        var item = ItemStack.of(Material.PAPER);
        item.setData(
                DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        style(item, index);
        getInventory().setItem(slot, item);
    }

    static void styleBack(ItemStack item) {
        style(item, BACK);
    }

    private static void style(ItemStack item, int index) {
        ItemModels.apply(item, MODEL);
        item.setData(
                DataComponentTypes.CUSTOM_MODEL_DATA,
                CustomModelData.customModelData().addFloat(index).build());
    }
}
