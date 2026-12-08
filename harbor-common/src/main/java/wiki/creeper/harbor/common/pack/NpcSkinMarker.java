package wiki.creeper.harbor.common.pack;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Stamps NPC skins so the pack's entity shader keeps them lit at night (proposed). Pixel (0, 0) of
 * every {@code assets/<ns>/textures/entity/npc/*.png} becomes RGB 72, 66, {@link #LIGHT} with full
 * alpha; that corner is unused by the skin layout. {@code shaders/core/entity.vsh} raises the block
 * light of a marked texture to at least {@link #LIGHT}, so players and mobs are left alone.
 */
final class NpcSkinMarker {

    /** Minimum block light of an NPC (0..15, proposed value). */
    static final int LIGHT = 15;

    static final int ARGB = 0xFF000000 | 72 << 16 | 66 << 8 | LIGHT;

    private static final Pattern NPC_SKIN =
            Pattern.compile("assets/[a-z0-9_.-]+/textures/entity/npc/[a-z0-9_./-]+\\.png");

    private NpcSkinMarker() {}

    /** The file with the marker stamped in if it is an NPC skin, otherwise data unchanged. */
    static byte[] apply(String path, byte[] data) {
        if (!NPC_SKIN.matcher(path).matches()) {
            return data;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
            if (image == null || image.getRGB(0, 0) == ARGB) {
                return data;
            }
            BufferedImage out =
                    new BufferedImage(
                            image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
            out.getGraphics().drawImage(image, 0, 0, null);
            out.setRGB(0, 0, ARGB);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            return data;
        }
    }
}
