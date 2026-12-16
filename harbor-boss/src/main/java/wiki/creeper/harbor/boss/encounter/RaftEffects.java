package wiki.creeper.harbor.boss.encounter;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.logic.RaftHunt;
import wiki.creeper.harbor.boss.logic.RaftHunt.Step;

/** All position cues use the same moving deck and danger predicate as hit resolution. */
final class RaftEffects {
    private static final Particle.DustOptions DANGER =
            new Particle.DustOptions(Color.fromRGB(255, 85, 41), 1.4f);
    private static final Particle.DustOptions SILT =
            new Particle.DustOptions(Color.fromRGB(115, 77, 41), 1.4f);
    private static final Particle.DustOptions SHADOW =
            new Particle.DustOptions(Color.fromRGB(20, 59, 54), 2f);
    private static final Particle.DustOptions ROPE =
            new Particle.DustOptions(Color.fromRGB(255, 224, 140), .8f);
    private final Encounter e;

    RaftEffects(Encounter e) {
        this.e = e;
    }

    void animate(String key) {
        var r = e.bossRig.instance();
        if (r != null && r.isValid()) r.playOnce(key, null);
    }

    void warn(RaftHunt h) {
        if (h.step() == Step.WARN) animate("dive");
        for (Player p : e.onlinePlayers())
            p.playSound(e.bossRig.location(), Sound.ENTITY_ELDER_GUARDIAN_AMBIENT, 1, .9f);
    }

    void splash() {
        Location at = e.bossRig.location();
        at.setY(e.center.getY() - .1);
        for (Player p : e.onlinePlayers()) {
            p.spawnParticle(Particle.SPLASH, at, 70, 1.6, .55, 1.6, .33);
            p.playSound(at, Sound.ENTITY_FISHING_BOBBER_SPLASH, 1.4f, .55f);
        }
    }

    void move(RaftHunt h, long now) {
        var r = e.bossRig.instance();
        if (now % 2 != 0 || r == null || !r.isValid()) return;
        var pose = h.target(now);
        Location goal = e.center.clone().add(.5 + pose.x(), -1 + pose.y(), .5 + pose.z());
        Location pos = r.location();
        // Dive below the hull on a cross-deck reposition, except during the visible leap.
        double range = Math.hypot(pos.getX() - e.center.getX(), pos.getZ() - e.center.getZ());
        if (range < 8
                && h.step() != Step.ATTACK
                && h.step() != Step.TRAPPED
                && h.step() != Step.LURE
                && h.step() != Step.NET
                && h.step() != Step.CLOSING) goal.setY(e.center.getY() - 4);
        var delta = goal.toVector().subtract(pos.toVector());
        boolean leap = h.step() == Step.ATTACK;
        delta.multiply(
                Math.min(leap ? .98 : .38, (leap ? 3.6 : 1.6) / Math.max(.01, delta.length())));
        Location next = pos.clone().add(delta);
        var dir = delta.clone();
        if (h.step() == Step.TRAPPED
                || h.step() == Step.NET
                || h.step() == Step.CLOSING
                || dir.lengthSquared() < .01)
            dir = e.deckSpawn().toVector().subtract(next.toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
        float turn = (float) Math.IEEEremainder(yaw - r.yaw(), 360);
        r.moveTo(next, 2);
        r.setHeading(
                r.yaw() + Math.clamp(turn, -32f, 32f),
                (float) Math.clamp(-delta.getY() * 23, -55, 55));
        Location surface = next.clone();
        surface.setY(e.center.getY() + .04);
        for (Player p : e.onlinePlayers()) {
            if (now % 4 == 0) {
                p.spawnParticle(Particle.DUST, surface, 12, 1.2, .03, .65, 0, SHADOW);
                if (pose.y() < 1.4) p.spawnParticle(Particle.SPLASH, surface, 8, .7, .12, .7, .09);
                if (h.step() == Step.NET || h.step() == Step.CLOSING) net(p, h, now);
            }
            if (h.stage() == 2 && now % 6 == 0)
                p.spawnParticle(Particle.FLAME, next.clone().add(0, 1, 0), 3, .55, .18, .55, 0);
            if (now % 20 == 0) p.playSound(surface, Sound.ENTITY_FISHING_BOBBER_SPLASH, .45f, .8f);
        }
    }

    private void net(Player p, RaftHunt h, long now) {
        double u = h.step() == Step.CLOSING ? h.progress(now) : 0;
        Location center = e.center.clone().add(.5, 0, -8.5);
        for (int i = -4; i <= 4; i++) {
            double x = i * (1 - .75 * u);
            for (int j = -4; j <= 4; j++) {
                double z = j * (1 - .65 * u);
                double y = .08 + u * (1 + i * i * .12 + j * j * .08);
                p.spawnParticle(Particle.DUST, center.clone().add(x, y, z), 1, 0, 0, 0, 0, ROPE);
            }
        }
    }

    void mark(RaftHunt h, double tx, double tz) {
        Location origin = e.ship.level(e.deckSpawn());
        var players = e.onlinePlayers();
        for (int x = -5; x <= 5; x++)
            for (int z = -7; z <= 8; z++) {
                if (!h.unsafe(x, z, tx, tz) || (e.ship.active() && !e.ship.inFootprint(x, z)))
                    continue;
                Location at = e.ship.carried(origin.clone().add(x, .22, z));
                for (Player p : players)
                    p.spawnParticle(Particle.DUST, at, 2, .16, .03, .16, 0, DANGER);
            }
    }

    void mud(double x, double z) {
        var at = e.ship.carried(e.ship.level(e.deckSpawn()).add(x, .15, z));
        for (Player p : e.onlinePlayers())
            p.spawnParticle(Particle.DUST, at, 38, 1.15, .08, 1.15, 0, SILT);
    }
}
