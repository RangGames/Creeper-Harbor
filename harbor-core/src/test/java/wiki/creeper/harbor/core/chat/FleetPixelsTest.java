package wiki.creeper.harbor.core.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.pack.ChatHeadPack;
import wiki.creeper.harbor.core.api.FleetPixels;

class FleetPixelsTest {
    @Test
    void allPositionsSurviveRelay() {
        String empty = "------".repeat(64);
        for (String s : java.util.List.of("", empty, "0".repeat(383), "ZZZZZZ".repeat(64)))
            assertEquals(Component.empty(), FleetPixels.render(s));
        for (int i = 0; i <= 64; i++) {
            String grid =
                    i == 64
                            ? "FBC943".repeat(64)
                            : empty.substring(0, i * 6) + "031041" + empty.substring(i * 6 + 6);
            var gson = GsonComponentSerializer.gson();
            String data =
                    PlainTextComponentSerializer.plainText()
                            .serialize(gson.deserialize(gson.serialize(FleetPixels.render(grid))));
            int x = 0, n = 0;
            for (int k = 0; k < data.length(); k++) {
                char c = data.charAt(k);
                if (c == ' ') x += 4;
                else if (c == ChatHeadPack.BACK_IN) x -= 2;
                else if (c == ChatHeadPack.BACK_END) x--;
                else {
                    if (i < 64) assertEquals(i, ((c - 0xe000) % 8) * 8 + x);
                    x += 2;
                    n++;
                }
            }
            assertEquals(12, x);
            assertEquals(i == 64 ? 64 : 1, n);
        }
    }
}
