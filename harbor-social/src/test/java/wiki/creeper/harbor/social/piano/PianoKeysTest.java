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

    @Test
    void chordsAlwaysLightPlayableKeys() {
        for (boolean grand : new boolean[] {false, true}) {
            int high = grand ? 108 : 83;
            for (int n = grand ? 21 : 48; n <= high; n++) {
                for (boolean minor : new boolean[] {false, true}) {
                    int[] chord = PianoKeys.triad(n, minor, high);
                    assertEquals(n, chord[0]);
                    assertEquals(minor ? 3 : 4, Math.floorMod(chord[1] - n, 12));
                    assertEquals(7, Math.floorMod(chord[2] - n, 12));
                    for (int note : chord) {
                        int slot = PianoKeys.slot(note, grand);
                        assertEquals(note, grand ? PianoKeys.grand(slot) : PianoKeys.basic(slot));
                    }
                }
            }
        }
        assertEquals("C4", PianoKeys.name(60));
        assertEquals("A0", PianoKeys.name(21));
        assertEquals("C8", PianoKeys.name(108));
    }

    @Test
    void keyboardUsesNaturalKeysAndAChromaticModifier() {
        int[] notes = {60, 62, 64, 65, 67, 69, 71, 72};
        for (int octave = 3; octave <= 5; octave++) {
            for (int i = 0; i < 8; i++) {
                int n = notes[i] + 12 * (octave - 4);
                assertEquals(n, PianoKeys.keyboard(i, octave, false));
                assertEquals(n + 1, PianoKeys.keyboard(i, octave, true));
                assertTrue(PianoKeys.slot(notes[i], false) >= 0);
            }
        }
        assertEquals(-1, PianoKeys.keyboard(8, 4, false));
        assertEquals(-1, PianoKeys.keyboard(-1, 4, false));
    }
}
