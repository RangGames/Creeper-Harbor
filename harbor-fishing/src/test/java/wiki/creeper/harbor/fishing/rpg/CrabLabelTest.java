package wiki.creeper.harbor.fishing.rpg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class CrabLabelTest {
    @Test
    void cameraRotationKeepsTextInFrontOfPanel() {
        for (int yaw = -180; yaw <= 180; yaw += 15) {
            for (int pitch = -90; pitch <= 90; pitch += 15) {
                var rotation =
                        new Quaternionf()
                                .rotationYXZ(
                                        (float) Math.toRadians(yaw),
                                        (float) Math.toRadians(pitch),
                                        0);
                var direction = rotation.transform(new Vector3f(0, 0, 1));
                var separation =
                        rotation.transform(CrabLabel.offset(true).sub(CrabLabel.offset(false)));
                assertEquals(.0125f, separation.dot(direction), .00001f);
            }
        }
    }

    @Test
    void onlyTheBackgroundContainsBitmapGlyphs() {
        var plain = PlainTextComponentSerializer.plainText();
        String words =
                plain.serialize(CrabLabel.foreground(Component.text("1"), Component.text("빨간 꽃게")));
        assertTrue(words.contains("빨간 꽃게"));
        assertFalse(words.contains("\ue100"));
        assertEquals(2, words.split("\n", -1).length);
        for (int pixels = 0; pixels <= 43; pixels++) {
            String gray = "\ue100\n" + Character.toString(0xe040 + pixels);
            assertEquals(
                    gray, plain.serialize(CrabLabel.background(pixels, CrabGuard.State.GUARDED)));
            assertTrue(
                    plain.serialize(CrabLabel.background(pixels, CrabGuard.State.RETURNING))
                            .startsWith(gray + "\n"));
            assertEquals(
                    "\ue100\n" + Character.toString(0xe000 + pixels),
                    plain.serialize(CrabLabel.background(pixels)));
        }
    }
}
