package wiki.creeper.harbor.core.inventory;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ChartPictureTest {
    @Test
    void preservesAllPixelsAndRejectsTruncatedOrOversizedPreviews() {
        int[] pixels = new int[128 * 128];
        Arrays.setAll(pixels, i -> (i * 1013) & 0xffffff);
        byte[] data = ChartPicture.encode(pixels);
        assertArrayEquals(pixels, ChartPicture.decode(data).orElseThrow());
        assertTrue(ChartPicture.decode(Arrays.copyOf(data, data.length - 1)).isEmpty());
        assertTrue(ChartPicture.decode(new byte[100000]).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> ChartPicture.encode(new int[1]));
    }
}
