package wiki.creeper.harbor.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class ProxyMissingLabelTest {
    @Test
    void localAndBundledTranslationsTakePriority() {
        var text =
                new ProxyText(
                        Map.of("local", "server"),
                        Map.of(
                                "local",
                                "default",
                                "other",
                                "ok",
                                "common.unavailable",
                                "unavailable"));
        assertEquals("server", text.raw("local"));
        assertEquals("ok", text.raw("other"));
        assertEquals("unavailable", text.raw("missing"));
        assertEquals(Component.text("unavailable"), text.get("missing"));
        assertEquals("…", new ProxyText(Map.of()).raw("unknown"));
    }
}
