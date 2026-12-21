package wiki.creeper.harbor.core.jump;

import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

final class JumpEffects {
    private static final Particle.DustOptions MINT = dust(0x42F7DB),
            LIGHT = dust(0xD5FFFF),
            BLUE = dust(0x166CFF),
            SKY = dust(0x56DFFF);

    private static Particle.DustOptions dust(int rgb) {
        return new Particle.DustOptions(Color.fromRGB(rgb), 0.83f);
    }

    private static void dot(
            Player p, JumpZone z, double x, double y, double depth, Particle.DustOptions color) {
        p.spawnParticle(Particle.DUST, z.x() + x, z.y() + y, z.z() + depth, 1, 0, 0, 0, 0, color);
    }

    private static void radial(
            Player p,
            JumpZone z,
            double angle,
            double radius,
            double height,
            Particle.DustOptions color) {
        dot(p, z, Math.sin(angle) * radius, height, Math.cos(angle) * radius, color);
    }

    static void show(Player p, JumpZone z, int tick) {
        if (tick % 8 == 0) {
            for (int i = 0; i < 80; i++)
                radial(
                        p,
                        z,
                        i * Math.TAU / 80,
                        JumpZone.RADIUS,
                        .09,
                        (i + tick / 8) % 8 < 2 ? LIGHT : MINT);
        }
        for (int i = 0; i < 12; i++)
            radial(
                    p,
                    z,
                    i * Math.TAU / 12,
                    JumpZone.RADIUS * .92,
                    .13 + .55 * ((tick + 7 * i) % 28) / 28,
                    LIGHT);

        // Stagger the bright tips so the streams travel upward independently.
        for (int i = 0; i < 9; i++) {
            double angle = i * Math.TAU / 9;
            double phase = ((tick + i * 13) % 40) / 40.0;
            for (int n = 0; n < 6; n++) {
                double y = .08 + 2.05 * ((phase + n / 6.0) % 1);
                radial(
                        p,
                        z,
                        angle,
                        i % 3 == 0 ? .08 : .26,
                        y,
                        n % 3 == 0 ? LIGHT : (n % 3 == 1 ? BLUE : SKY));
            }
        }
        for (int i = 0; i < 14; i++) {
            double angle = i * Math.TAU / 14;
            radial(p, z, angle, .34, .09, SKY);
            for (int k = 0; k < 3; k++) {
                double phase = (tick % 40 / 40.0 + k / 3.0) % 1;
                radial(p, z, angle, .34 + phase * .06, .09 + 2 * phase, i % 5 == 0 ? LIGHT : SKY);
            }
        }
    }

    static void burst(Player p, JumpZone z) {
        for (int i = 0; i < 24; i++) {
            double angle = i * Math.TAU / 24;
            radial(p, z, angle, .8, .16 + i % 4 * .13, i % 2 == 0 ? LIGHT : SKY);
            p.spawnParticle(
                    Particle.END_ROD,
                    z.x() + .75 * Math.sin(angle),
                    z.y() + .15,
                    z.z() + .75 * Math.cos(angle),
                    0,
                    0,
                    1,
                    0,
                    .12 + .015 * (i % 4));
        }
    }

    private JumpEffects() {}
}
