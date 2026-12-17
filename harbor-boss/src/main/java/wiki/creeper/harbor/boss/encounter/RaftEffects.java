package wiki.creeper.harbor.boss.encounter;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.logic.RaftHunt;
import wiki.creeper.harbor.boss.logic.RaftHunt.Step;

/** All position cues use the same deck and danger predicate as hit resolution. */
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
        for (Player player : e.onlinePlayers()) {
            Member member = e.members.get(player.getUniqueId());
            if (member != null)
                member.observed.add(h.move().name().toLowerCase(java.util.Locale.ROOT));
        }
        e.broadcast("raft." + h.move().name().toLowerCase(java.util.Locale.ROOT));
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
        Location goal = e.deckSpawn().add(pose.x(), pose.y(), pose.z());
        Location pos = r.location();
        // Route changes of side around the bow, keeping the body outside the rail.
        if (h.step() != Step.IMPACT && h.step() != Step.CLOSING) {
            var pivot = e.deckSpawn();
            double from = Math.atan2(pos.getX() - pivot.getX(), pivot.getZ() - pos.getZ());
            double to = Math.atan2(pose.x(), -pose.z());
            if (Math.abs(to - from) > .28) {
                double a = from + Math.clamp(to - from, -.28, .28);
                goal = pivot.add(12 * Math.sin(a), pose.y(), -12 * Math.cos(a));
            }
        }
        var delta = goal.toVector().subtract(pos.toVector());
        boolean leap = h.step() == Step.IMPACT;
        delta.multiply(
                Math.min(leap ? .98 : .38, (leap ? 3.6 : 1.6) / Math.max(.01, delta.length())));
        Location next = pos.clone().add(delta);
        var dir = delta.clone();
        if (h.step() == Step.OPEN
                || h.step() == Step.WARN
                || h.step() == Step.REEL
                || h.step() == Step.CLOSING
                || dir.lengthSquared() < .01)
            dir = e.deckSpawn().toVector().subtract(next.toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
        float turn = (float) Math.IEEEremainder(yaw - r.yaw(), 360);
        r.moveTo(next, 2);
        r.setHeading(
                r.yaw() + Math.clamp(turn, -32f, 32f),
                (float)
                        Math.clamp(
                                h.step() == Step.OPEN && h.braced()
                                        ? -18 + 8 * Math.sin(16 * h.progress(now))
                                        : -delta.getY() * 23,
                                -55,
                                55));
        Location surface = next.clone();
        surface.setY(e.center.getY() + .04);
        for (Player p : e.onlinePlayers()) {
            if (now % 4 == 0) {
                p.spawnParticle(Particle.DUST, surface, 12, 1.2, .03, .65, 0, SHADOW);
                if (pose.y() < 1.4) p.spawnParticle(Particle.SPLASH, surface, 8, .7, .12, .7, .09);
                if (h.closing()) net(p, h, now);
                else {
                    var winch = e.ship.carried(e.deckSpawn().add(0, .9, -1));
                    line(p, winch, next.clone().add(0, .65, 0), ROPE, 26);
                    if (h.step() == Step.REEL && h.radius() > 2) {
                        line(p, e.deckSpawn().add(h.ringX(), .38, h.ringZ()), winch, WHITE, 16);
                    }
                    if (h.step() == Step.OPEN) {
                        var head = next.clone().add(0, 2, 0);
                        p.spawnParticle(Particle.END_ROD, head, 6, .4, .32, .4, .02);
                        p.spawnParticle(Particle.CRIT, head, 8, .48, .6, .48, .1);
                    }
                }
            }
            if (h.stage() == 2 && now % 6 == 0 && !h.closing())
                p.spawnParticle(Particle.SPLASH, next.clone().add(0, 1, 0), 3, .55, .18, .55, 0);
            if (now % 20 == 0) p.playSound(surface, Sound.ENTITY_FISHING_BOBBER_SPLASH, .45f, .8f);
        }
    }

    private void net(Player p, RaftHunt h, long now) {
        double u = h.step() == Step.CLOSING ? h.progress(now) : 0;
        Location center = e.deckSpawn().add(3, -1, -11);
        for (int i = -4; i <= 4; i++) {
            double x = i * (1 - .75 * u);
            for (int j = -4; j <= 4; j++) {
                double z = j * (1 - .65 * u);
                double y = .08 + u * (1 + i * i * .12 + j * j * .08);
                p.spawnParticle(Particle.DUST, center.clone().add(x, y, z), 1, 0, 0, 0, 0, ROPE);
            }
        }
    }

    private static final Particle.DustOptions WHITE = new Particle.DustOptions(Color.WHITE, 1.3f);

    private void line(Player p, Location from, Location to, Particle.DustOptions color, int n) {
        var step = to.toVector().subtract(from.toVector()).multiply(1.0 / n);
        Location dot = from.clone();
        for (int i = 0; i < n; i++) {
            p.spawnParticle(Particle.DUST, dot, 1, 0, 0, 0, 0, color);
            dot.add(step);
        }
    }

    void mark(RaftHunt h) {
        var crew = e.onlinePlayers();
        for (int x = -5; x <= 5; x++)
            for (int z = -7; z <= 8; z++) {
                if (!h.unsafe(x, z) || !e.ship.inFootprint(x, z) || (x + z) % 2 != 0) continue;
                var at = e.ship.carried(e.deckSpawn().add(x, .25, z));
                for (Player p : crew)
                    p.spawnParticle(Particle.DUST, at, 2, .15, .02, .15, 0, DANGER);
            }
        for (var ring : h.rings()) {
            boolean fixed = h.locked(ring);
            for (int i = 0; i < 36; i++) {
                double a = Math.PI * i / 18;
                var at =
                        e.ship.carried(
                                e.deckSpawn()
                                        .add(
                                                ring.x() + Math.cos(a) * h.radius(),
                                                .27,
                                                ring.z() + Math.sin(a) * h.radius()));
                for (Player p : crew)
                    p.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, fixed ? ROPE : WHITE);
            }
        }
    }

    void mud(Location at, boolean warning) {
        for (Player p : e.onlinePlayers())
            p.spawnParticle(
                    Particle.DUST,
                    at.clone().add(0, .22, 0),
                    38,
                    .85,
                    .08,
                    .85,
                    0,
                    warning ? DANGER : SILT);
    }

    void clean(Location at) {
        for (Player p : e.onlinePlayers())
            p.spawnParticle(Particle.SPLASH, at, 25, .55, .1, .55, .05);
    }

    void lock(Player player, RaftHunt h) {
        for (Player p : e.onlinePlayers()) {
            p.playSound(BossItems.loc(player), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1.3f);
            line(p, BossItems.loc(player).add(0, .7, 0), e.bossRig.location(), WHITE, 45);
        }
    }

    void strike(Location at) {
        for (Player p : e.onlinePlayers()) {
            line(p, at, e.bossRig.location().add(0, .8, 0), WHITE, 32);
            p.playSound(at, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1, .8f);
        }
        splash();
    }
}
