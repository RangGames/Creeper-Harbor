package wiki.creeper.harbor.world.islet;

import java.util.UUID;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.api.IsletTheme;

/** The durable generation descriptor. A slot is reused only after its last footprint is clear. */
record Island(
        int slot,
        UUID world,
        String area,
        int x,
        int z,
        long seed,
        long end,
        IsletTheme theme,
        String finder) {
    RegionId region() {
        return RegionId.parse("region/" + area);
    }

    boolean near(double px, double pz, int radius) {
        double dx = px - x, dz = pz - z;
        return dx * dx + dz * dz <= radius * radius;
    }

    Island found(String name) {
        return new Island(slot, world, area, x, z, seed, end, theme, name);
    }

    int minutes(long now) {
        return (int) Math.max(0, (end - now + 59999) / 60000);
    }

    String encode() {
        return String.join(
                ",",
                String.valueOf(slot),
                world.toString(),
                area,
                String.valueOf(x),
                String.valueOf(z),
                String.valueOf(seed),
                String.valueOf(end),
                theme.name(),
                finder);
    }

    static Island decode(String data) {
        String[] a = data.split(",", -1);
        return new Island(
                Integer.parseInt(a[0]),
                UUID.fromString(a[1]),
                a[2],
                Integer.parseInt(a[3]),
                Integer.parseInt(a[4]),
                Long.parseLong(a[5]),
                Long.parseLong(a[6]),
                IsletTheme.valueOf(a[7]),
                a[8]);
    }
}
