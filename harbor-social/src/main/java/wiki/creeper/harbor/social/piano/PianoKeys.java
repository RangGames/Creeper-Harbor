package wiki.creeper.harbor.social.piano;

/**
 * Which note each slot plays, and how a note is played from the pack's eight samples.
 *
 * <p>Notes are MIDI numbers (60 = middle C). The pack holds one piano sample per octave, each an F#
 * ({@code harbor:piano.fs0} = F#0, MIDI 18, up to {@code fs7}), so every note of the 88 keys is
 * within half an octave of a sample and plays at a pitch between 0.71 and 1.41 (the client clamps
 * pitch to 0.5..2).
 */
final class PianoKeys {

    /** Lowest key of the grand piano (A0) and its count. */
    static final int GRAND_LOW = 21;

    static final int GRAND_KEYS = 88;

    /** Raw slots of the grand piano's softer and louder buttons (last two hotbar slots). */
    static final int SOFTER = 88;

    static final int LOUDER = 89;

    /** Lowest note of the basic piano (C3): three octaves, two rows of slots each. */
    private static final int BASIC_LOW = 48;

    private static final int SAMPLE_LOW = 18;
    private static final int SAMPLES = 8;

    /** Semitones of the naturals C..B, in slot columns 1..7 of the lower row. */
    private static final int[] NATURALS = {0, 2, 4, 5, 7, 9, 11};

    /** Semitones of the sharps by slot column of the upper row (-1 = no key). */
    private static final int[] SHARPS = {-1, -1, 1, 3, -1, 6, 8, 10, -1};

    private PianoKeys() {}

    static int keyboard(int slot, int octave, boolean sharp) {
        if (slot < 0 || slot >= 8) return -1;
        return (octave + 1) * 12 + (slot == 7 ? 12 : NATURALS[slot]) + (sharp ? 1 : 0);
    }

    private static final String[] NAMES = {
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    };

    static String name(int note) {
        return NAMES[note % 12] + (note / 12 - 1);
    }

    /** Invert the upper voices near the right edge without moving the pressed note. */
    static int[] triad(int root, boolean minor, int highest) {
        int third = root + (minor ? 3 : 4);
        int fifth = root + 7;
        return new int[] {
            root, third > highest ? third - 12 : third, fifth > highest ? fifth - 12 : fifth
        };
    }

    static int slot(int note, boolean grand) {
        if (grand)
            return note >= GRAND_LOW && note < GRAND_LOW + GRAND_KEYS ? note - GRAND_LOW : -1;
        for (int i = 0; i < 54; i++) if (basic(i) == note) return i;
        return -1;
    }

    /** Note of a raw slot of the basic piano, or -1. */
    static int basic(int slot) {
        if (slot < 0 || slot >= 54) {
            return -1;
        }
        int octave = slot / 18;
        int row = slot / 9 % 2;
        int column = slot % 9;
        int base = BASIC_LOW + 12 * octave;
        if (row == 0) {
            return SHARPS[column] < 0 ? -1 : base + SHARPS[column];
        }
        return column >= 1 && column <= 7 ? base + NATURALS[column - 1] : -1;
    }

    /** Note of a raw slot of the grand piano (chest and player inventory slots), or -1. */
    static int grand(int slot) {
        return slot >= 0 && slot < GRAND_KEYS ? GRAND_LOW + slot : -1;
    }

    /** Sample (0..7) that plays a note. */
    static int sample(int note) {
        int i = Math.round((note - SAMPLE_LOW) / 12f);
        return Math.clamp(i, 0, SAMPLES - 1);
    }

    /** Pitch that turns the note's sample into the note. */
    static float pitch(int note) {
        return (float) Math.pow(2, (note - SAMPLE_LOW - 12 * sample(note)) / 12.0);
    }
}
