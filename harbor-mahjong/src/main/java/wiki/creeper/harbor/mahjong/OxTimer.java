package wiki.creeper.harbor.mahjong;

/** Pixel width and three tint layers for the OX clock, independent of whole-second events. */
record OxTimer(int width, int highlight, int fill, int shadow) {
    private static final int WIDTH = 114;
    private static final int[] HIGHLIGHT = {0xc7e162, 0xffe878, 0xffb561, 0xff9180};
    private static final int[] FILL = {0xa8cf56, 0xf3cd43, 0xff8534, 0xf04446};
    private static final int[] SHADOW = {0x8ebc51, 0xd9a632, 0xe45d25, 0xb41f31};

    static OxTimer frame(int remaining, int total) {
        int width = Math.ceilDiv(WIDTH * remaining, total);
        // Hold red for the last two seconds of a question. Scale shorter phases proportionally.
        double position = Math.min(3.0, 3.0 * (total - remaining) / (total * 5.0 / 7.0));
        int index = Math.min(2, (int) position);
        double weight = position - index;
        return new OxTimer(
                width,
                blend(HIGHLIGHT, index, weight),
                blend(FILL, index, weight),
                blend(SHADOW, index, weight));
    }

    private static int blend(int[] colors, int index, double weight) {
        int rgb = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int from = (colors[index] >> shift) & 255;
            int to = (colors[index + 1] >> shift) & 255;
            rgb |= (int) Math.round(from * (1 - weight) + to * weight) << shift;
        }
        return rgb;
    }
}
