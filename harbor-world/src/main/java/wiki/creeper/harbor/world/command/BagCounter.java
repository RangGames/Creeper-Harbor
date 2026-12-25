package wiki.creeper.harbor.world.command;

import io.papermc.paper.adventure.PaperAdventure;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.gui.StoragePanels;
import wiki.creeper.harbor.world.WorldKit;

/** One listener owned by the actual ender chest menu. Coalesce a drag into one refresh. */
final class BagCounter implements ContainerListener {
    private final WorldKit kit;
    private final Player player;
    private int count;
    private boolean pending;

    private BagCounter(WorldKit kit, Player player) {
        this.kit = kit;
        this.player = player;
        count = StoragePanels.used(player.getEnderChest());
    }

    static void open(WorldKit kit, Player player) {
        var view = StoragePanels.openBag(player);
        if (view == null
                || view.getTopInventory().getSize() != 54
                || !view.getTopInventory().equals(player.getEnderChest())
                || !StoragePanels.available()) return;
        var menu = ((CraftPlayer) player).getHandle().containerMenu;
        if (MenuType.GENERIC_9x6.equals(menu.getType()))
            menu.addSlotListener(new BagCounter(kit, player));
    }

    @Override
    public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack item) {
        if (pending || slot < 0 || slot >= 54) return;
        pending = true;
        var _ =
                kit.tasks()
                        .later(
                                1,
                                () -> {
                                    pending = false;
                                    var handle = ((CraftPlayer) player).getHandle();
                                    if (!player.isOnline() || !handle.containerMenu.equals(menu))
                                        return;
                                    int next = StoragePanels.used(player.getEnderChest());
                                    if (next == count) return;
                                    count = next;
                                    handle.connection.send(
                                            new ClientboundOpenScreenPacket(
                                                    menu.containerId,
                                                    MenuType.GENERIC_9x6,
                                                    PaperAdventure.asVanilla(
                                                            StoragePanels.bag(count))));
                                    player.updateInventory();
                                });
    }

    @Override
    public void dataChanged(AbstractContainerMenu menu, int key, int value) {}
}
