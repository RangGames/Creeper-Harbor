package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.nio.charset.StandardCharsets;

/** Publish the network name after Velocity forwards the backend's configuration brand. */
public final class ServerBrand {
    private static final MinecraftChannelIdentifier CHANNEL =
            MinecraftChannelIdentifier.create("minecraft", "brand");
    private static final String NAME = "CreeperLand";

    @Subscribe
    public void onPostConnect(ServerPostConnectEvent event) {
        var player = event.getPlayer();
        if (player.isActive()) {
            player.sendPluginMessage(CHANNEL, payload());
        }
    }

    private static byte[] payload() {
        byte[] name = NAME.getBytes(StandardCharsets.UTF_8);
        // The brand is a UTF-8 string with a VarInt byte count, not a Java writeUTF string.
        if (name.length >= 128) throw new IllegalStateException("Expected a short server brand");
        byte[] data = new byte[name.length + 1];
        data[0] = (byte) name.length;
        System.arraycopy(name, 0, data, 1, name.length);
        return data;
    }
}
