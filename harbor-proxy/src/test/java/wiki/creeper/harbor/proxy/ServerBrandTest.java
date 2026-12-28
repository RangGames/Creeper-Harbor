package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ServerBrandTest {
    @Test
    void sendsExactBrandOnJoinAndSwitchButNotAfterDisconnect() {
        var sent = new ArrayList<String>();
        var active = new AtomicBoolean(true);
        var loader = getClass().getClassLoader();
        Player player =
                (Player)
                        Proxy.newProxyInstance(
                                loader,
                                new Class<?>[] {Player.class},
                                (p, method, args) ->
                                        switch (method.getName()) {
                                            case "isActive" -> active.get();
                                            case "sendPluginMessage" -> {
                                                assertEquals(
                                                        "minecraft:brand",
                                                        ((ChannelIdentifier) args[0]).getId());
                                                byte[] bytes = (byte[]) args[1];
                                                assertEquals(11, bytes[0]);
                                                assertEquals(12, bytes.length);
                                                sent.add(
                                                        new String(
                                                                bytes,
                                                                1,
                                                                bytes.length - 1,
                                                                StandardCharsets.UTF_8));
                                                yield true;
                                            }
                                            default -> throw new AssertionError(method);
                                        });
        RegisteredServer previous =
                (RegisteredServer)
                        Proxy.newProxyInstance(
                                loader,
                                new Class<?>[] {RegisteredServer.class},
                                (p, m, args) -> {
                                    throw new AssertionError(m);
                                });
        var listener = new ServerBrand();
        listener.onPostConnect(new ServerPostConnectEvent(player, null));
        listener.onPostConnect(new ServerPostConnectEvent(player, previous));
        active.set(false);
        listener.onPostConnect(new ServerPostConnectEvent(player, previous));
        assertEquals(List.of("CreeperLand", "CreeperLand"), sent);
    }
}
