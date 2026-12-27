package wiki.creeper.harbor.world.chart;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Optional;

/**
 * Surveyed terrain of a regional sea chart (proposed): one sample per map pixel (128×128) taken
 * from the real world by /harbor world chart survey. Each pixel is unknown, land (value = height
 * above sea level) or water (value = depth in blocks). Stamped with the chart mask's box so a
 * survey of old region bounds is not used after the bounds change. Immutable, no server API.
 */
public final class ChartTerrain {

    public static final int SIZE = 128;
    public static final byte UNKNOWN = 0;
    public static final byte LAND = 1;
    public static final byte WATER = 2;

    private static final int MAGIC = 0x48435431; // "HCT1"
    private static final int PIXELS = SIZE * SIZE;

    private final int originX;
    private final int originZ;
    private final int width;
    private final int depth;
    private final byte[] kind;
    private final byte[] value;

    private ChartTerrain(
            int originX, int originZ, int width, int depth, byte[] kind, byte[] value) {
        this.originX = originX;
        this.originZ = originZ;
        this.width = width;
        this.depth = depth;
        this.kind = kind;
        this.value = value;
    }

    /** Whether this survey was taken for the same chart box. */
    public boolean matches(ChartMask mask) {
        return mask.originX() == originX
                && mask.originZ() == originZ
                && mask.width() == width
                && mask.depth() == depth;
    }

    public byte kind(int px, int py) {
        return kind[py * SIZE + px];
    }

    /** Height above sea level (land) or depth (water), 0..127. */
    public int value(int px, int py) {
        return value[py * SIZE + px];
    }

    /** Number of pixels that are not unknown. */
    public int surveyed() {
        int n = 0;
        for (byte k : kind) {
            if (k != UNKNOWN) {
                n++;
            }
        }
        return n;
    }

    /** World block X at the center of map column px (same mapping as the map renderer). */
    public static int blockX(ChartMask mask, int px) {
        return (int) Math.floor(mask.originX() * 16 + (px + 0.5) * mask.width() * 16.0 / SIZE);
    }

    /** World block Z at the center of map row py. */
    public static int blockZ(ChartMask mask, int py) {
        return (int) Math.floor(mask.originZ() * 16 + (py + 0.5) * mask.depth() * 16.0 / SIZE);
    }

    public byte[] encode() {
        ByteBuffer buf = ByteBuffer.allocate(4 * 5 + PIXELS * 2);
        buf.putInt(MAGIC).putInt(originX).putInt(originZ).putInt(width).putInt(depth);
        buf.put(kind).put(value);
        return buf.array();
    }

    public static Optional<ChartTerrain> decode(byte[] data) {
        if (data.length != 4 * 5 + PIXELS * 2) {
            return Optional.empty();
        }
        ByteBuffer buf = ByteBuffer.wrap(data);
        if (buf.getInt() != MAGIC) {
            return Optional.empty();
        }
        int ox = buf.getInt();
        int oz = buf.getInt();
        int w = buf.getInt();
        int d = buf.getInt();
        byte[] k = new byte[PIXELS];
        byte[] v = new byte[PIXELS];
        buf.get(k).get(v);
        return Optional.of(new ChartTerrain(ox, oz, w, d, k, v));
    }

    /** A partial survey may refresh known pixels, never erase previously measured ones. */
    ChartTerrain preserve(ChartTerrain previous) {
        if (originX != previous.originX
                || originZ != previous.originZ
                || width != previous.width
                || depth != previous.depth) return this;
        byte[] k = kind.clone();
        byte[] v = value.clone();
        for (int i = 0; i < PIXELS; i++) {
            if (k[i] != UNKNOWN) continue;
            k[i] = previous.kind[i];
            v[i] = previous.value[i];
        }
        return new ChartTerrain(originX, originZ, width, depth, k, v);
    }

    /** Mutable survey in progress. */
    public static final class Builder {

        private final ChartMask mask;
        private final byte[] kind = new byte[PIXELS];
        private final byte[] value = new byte[PIXELS];

        public Builder(ChartMask mask) {
            this.mask = mask;
        }

        public void land(int px, int py, int height) {
            set(px, py, LAND, height);
        }

        public void water(int px, int py, int depthBlocks) {
            set(px, py, WATER, depthBlocks);
        }

        private void set(int px, int py, byte k, int v) {
            kind[py * SIZE + px] = k;
            value[py * SIZE + px] = (byte) Math.max(0, Math.min(127, v));
        }

        public ChartTerrain build() {
            return new ChartTerrain(
                    mask.originX(),
                    mask.originZ(),
                    mask.width(),
                    mask.depth(),
                    Arrays.copyOf(kind, PIXELS),
                    Arrays.copyOf(value, PIXELS));
        }
    }
}
