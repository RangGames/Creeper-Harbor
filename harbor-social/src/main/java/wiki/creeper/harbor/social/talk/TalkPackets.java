package wiki.creeper.harbor.social.talk;

import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.Component;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/**
 * Swaps the title of the open chat room screen: the same six row screen is sent again under the
 * same container id, so the client keeps the cursor where it is (the trick of the job selection
 * screen), then the slots are sent again.
 */
final class TalkPackets {

    private TalkPackets() {}

    static void retitle(Player player, Component title) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        handle.connection.send(
                new ClientboundOpenScreenPacket(
                        handle.containerMenu.containerId,
                        MenuType.GENERIC_9x6,
                        PaperAdventure.asVanilla(title)));
        player.updateInventory();
    }
}
