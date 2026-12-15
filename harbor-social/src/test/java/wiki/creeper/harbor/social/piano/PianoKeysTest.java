package wiki.creeper.harbor.social.piano;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PianoKeysTest {

    @Test
    void basicPianoHasThreeFullOctavesFromC3() {
        Set<Integer> notes = new HashSet<>();
        for (int slot = 0; slot < 54; slot++) {
            int note = PianoKeys.basic(slot);
            if (note >= 0) {
                assertTrue(notes.add(note), "note twice: " + note);
            }
        }
        assertEquals(36, notes.size());
        for (int n = 48; n < 84; n++) {
            assertTrue(notes.contains(n), "missing " + n);
        }
        assertEquals(48, PianoKeys.basic(10)); // C
        assertEquals(49, PianoKeys.basic(2)); // C#
        assertEquals(66, PianoKeys.basic(23)); // F#4, the unshifted sample
        assertEquals(83, PianoKeys.basic(52)); // B
        assertEquals(-1, PianoKeys.basic(4));
    }

    @Test
    void grandPianoCoversA0ToC8() {
        assertEquals(21, PianoKeys.grand(0));
        assertEquals(108, PianoKeys.grand(87));
        assertEquals(-1, PianoKeys.grand(PianoKeys.SOFTER));
    }

    @Test
    void everyKeyPlaysWithinTheClientPitchRange() {
        for (int note = 21; note <= 108; note++) {
            float pitch = PianoKeys.pitch(note);
            assertTrue(pitch >= 0.70f && pitch <= 1.42f, note + " → " + pitch);
            int sample = PianoKeys.sample(note);
            double played = 18 + 12 * sample + 12 * Math.log(pitch) / Math.log(2);
            assertEquals(note, played, 1e-3);
        }
        assertEquals(1f, PianoKeys.pitch(66), 1e-6);
        assertEquals(4, PianoKeys.sample(66));
    }
}
