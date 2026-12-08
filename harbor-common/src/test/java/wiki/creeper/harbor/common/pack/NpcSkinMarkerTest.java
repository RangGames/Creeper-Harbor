package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class NpcSkinMarkerTest {

    private static byte[] skin() throws IOException {
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(8, 8, 0xFF112233);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    @Test
    void stampsNpcSkins() throws IOException {
        byte[] out = NpcSkinMarker.apply("assets/harbor/textures/entity/npc/hansol.png", skin());
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(out));
        assertEquals(NpcSkinMarker.ARGB, image.getRGB(0, 0));
        assertEquals(0xFF112233, image.getRGB(8, 8));
        assertSame(out, NpcSkinMarker.apply("assets/harbor/textures/entity/npc/hansol.png", out));
    }

    @Test
    void leavesOtherTexturesAlone() throws IOException {
        byte[] data = skin();
        assertSame(data, NpcSkinMarker.apply("assets/harbor/textures/entity/fish/cod.png", data));
    }
}
