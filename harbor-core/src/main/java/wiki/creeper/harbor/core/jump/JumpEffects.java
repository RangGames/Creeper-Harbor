package wiki.creeper.harbor.core.jump;

import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

final class JumpEffects {
    private static final Particle.DustOptions MINT = dust(0x42F7DB),
            LIGHT = dust(0xD5FFFF),
            GOLD = dust(0xFFCA49),
            PALE = dust(0xFFF6B1);

    private static Particle.DustOptions dust(int rgb) {
        return new Particle.DustOptions(Color.fromRGB(rgb), 0.83f);
    }

    private static void dot(
            Player p, JumpZone z, double x, double y, double depth, Particle.DustOptions color) {
        p.spawnParticle(Particle.DUST, z.x() + x, z.y() + y, z.z() + depth, 1, 0, 0, 0, 0, color);
    }

    static void show(Player p, JumpZone z, int tick) {
        double dx = z.dx(), dz = z.dz();
        for (int i = 0; i < 40; i++) {
            double angle = i * Math.TAU / 40 + tick * .017;
            double x = Math.sin(angle), depth = Math.cos(angle);
            dot(p, z, x, .06, depth, i % 5 == 0 ? LIGHT : MINT);
            if (i % 5 == 0)
                dot(p, z, .92 * x, .13 + .75 * ((tick + 3 * i) % 26) / 26, .92 * depth, LIGHT);
        }
        double angle = Math.toRadians(p.getYaw()), lift = 1.17 + .1 * Math.sin(tick * .2);
        for (int k = 0; k < 2; k++)
            for (int i = -4; i <= 4; i++) {
                double side = i * .09, along = .62 - k * .5 - Math.abs(i) * .1;
                if (z.forward() > 0)
                    dot(
                            p,
                            z,
                            side * dz + along * dx,
                            .085,
                            along * dz - side * dx,
                            (tick / 7 + k) % 2 == 0 ? GOLD : PALE);
                dot(
                        p,
                        z,
                        side * Math.cos(angle),
                        lift + k * .36 - Math.abs(i) * .074,
                        side * Math.sin(angle),
                        k == 0 ? GOLD : PALE);
            }
    }

    static void burst(Player p, JumpZone z) {
        for (int i = 0; i < 28; i++) {
            double angle = i * Math.TAU / 28;
            dot(
                    p,
                    z,
                    Math.sin(angle),
                    .16 + i % 4 * .13,
                    Math.cos(angle),
                    i % 2 == 0 ? LIGHT : GOLD);
        }
        p.spawnParticle(Particle.FIREWORK, z.x(), z.y() + .35, z.z(), 18, .36, .15, .36, .105);
    }

    private JumpEffects() {}
}
