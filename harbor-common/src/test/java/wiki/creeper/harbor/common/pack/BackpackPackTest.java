package wiki.creeper.harbor.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackpackPackTest {
    @Test
    void derivesTranslucentModelWithDyeAndPreservesSource(@TempDir Path dir) throws IOException {
        String key = "cosmetic/backpack/creeper";
        String wet = key + "_underwater";
        String root = "assets/harbor/";
        Path item = dir.resolve(root + "items/" + key + ".json");
        Path model = dir.resolve(root + "models/item/" + key + ".json");
        Path texture = dir.resolve(root + "textures/item/" + key + ".png");
        Files.createDirectories(item.getParent());
        Files.createDirectories(model.getParent());
        Files.createDirectories(texture.getParent());
        Files.writeString(
                item,
                """
                {"model":{"fallback":{"type":"minecraft:model","model":"harbor:item/cosmetic/backpack/creeper","tints":[{"type":"minecraft:dye"}]}}}
                """);
        Files.writeString(model, "{}");
        BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xffabcdef);
        ImageIO.write(image, "png", texture.toFile());

        var built =
                PackBuilder.build(
                        dir,
                        dir.resolve("out.zip"),
                        new PackBuilder.Meta("97.1", "test"),
                        FxPack.files());
        assertTrue(built.index().models().contains("harbor:" + wet));
        assertTrue(built.index().models().contains("harbor:" + key));
        try (ZipFile zip = new ZipFile(built.zip().toFile())) {
            String json =
                    new String(
                            zip.getInputStream(zip.getEntry(root + "items/" + wet + ".json"))
                                    .readAllBytes(),
                            StandardCharsets.UTF_8);
            assertTrue(json.contains("minecraft:dye"));
            assertTrue(json.contains("harbor:item/" + wet));
            BufferedImage result =
                    ImageIO.read(
                            zip.getInputStream(
                                    zip.getEntry(root + "textures/item/" + wet + ".png")));
            assertEquals(0x3eabcdef, result.getRGB(0, 0));
            assertEquals(0x42abcdef, result.getRGB(1, 0));
            assertEquals(0, result.getRGB(2, 0) >>> 24);
            assertEquals(0xffabcdef, ImageIO.read(texture.toFile()).getRGB(0, 0));
        }
    }
}
