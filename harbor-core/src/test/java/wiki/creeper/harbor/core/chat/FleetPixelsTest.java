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
                switch (c) {
                    case '\uE301' -> x++;
                    case '\uE302' -> x += 2;
                    case ChatHeadPack.BACK_IN -> x -= 2;
                    case ChatHeadPack.BACK_END -> x--;
                    default -> {
                        if (i < 64) assertEquals(i, ((c - 0xe000) % 8) * 8 + x);
                        x += 2;
                        n++;
                    }
                }
            }
            assertEquals(11, x);
            assertEquals(i == 64 ? 64 : 1, n);
        }
    }

    @Test
    void sparseBadgeKeepsAllBlankColumnsAndHeadGap() {
        String[] cells = new String[64];
        java.util.Arrays.fill(cells, "------");
        cells[27] = "40BF74";
        cells[28] = "40BF74";
        cells[35] = "4B76DA";
        var gson = GsonComponentSerializer.gson();
        Component flag =
                gson.deserialize(gson.serialize(FleetPixels.render(String.join("", cells))));
        String data = PlainTextComponentSerializer.plainText().serialize(flag);
        assertEquals(
                "\uE301".repeat(3)
                        + ChatHeadPack.row(3)
                        + ChatHeadPack.BACK_IN
                        + ChatHeadPack.row(4)
                        + ChatHeadPack.BACK_END
                        + ChatHeadPack.row(3)
                        + ChatHeadPack.BACK_END
                        + "\uE301".repeat(3)
                        + "\uE302\uE301",
                data);
    }
}
