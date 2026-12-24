package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.jupiter.api.Test;

class ProxyAdminRouteTest {
    @Test
    void onlyProxy() {
        assertNull(ProxyAdminRoute.route("harbor admin jobs level set Alex 30"));
        assertNull(ProxyAdminRoute.route("harbor admin proxyOther servers"));
        assertEquals(
                "hp announce hello World",
                ProxyAdminRoute.route("harbor admin proxy announce hello World"));
    }

    @Test
    void merge() {
        var root = new RootCommandNode<Object>();
        root.addChild(
                LiteralArgumentBuilder.literal("hp")
                        .then(LiteralArgumentBuilder.literal("servers"))
                        .build());
        root.addChild(
                LiteralArgumentBuilder.literal("harbor")
                        .then(
                                LiteralArgumentBuilder.literal("admin")
                                        .then(LiteralArgumentBuilder.literal("jobs")))
                        .build());
        ProxyAdminRoute.move(root);
        var admin = root.getChild("harbor").getChild("admin");
        assertNotNull(admin.getChild("jobs"));
        assertNotNull(admin.getChild("proxy").getChild("servers"));
        assertNull(root.getChild("hp"));
    }
}
