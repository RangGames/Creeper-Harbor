package wiki.creeper.harbor.world.ship;

import java.util.*;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.world.WorldKit;

/** One shared water-space sample per vessel. Match the two unused generic slots in fx_wake. */
record HazardFrame(int kind, double x, double z, double direction, double radius, double strength) {
    static final int WAVE = 14, VORTEX = 15;

    static HazardFrame at(int event, float initialYaw, int remaining, int warning) {
        double u = Math.clamp(remaining / (double) Math.max(1, warning), 0., 1.);
        double course = -Math.toRadians(initialYaw);
        double dx = Math.sin(course), dz = Math.cos(course);
        boolean wave = event == 1;
        double side = (wave ? 1 : -1) * (3.4 + 4 * u);
        double ahead = 4.3 + 3 * u;
        return new HazardFrame(
                wave ? WAVE : VORTEX,
                dx * ahead - dz * side,
                dz * ahead + dx * side,
                course,
                wave ? 5.3 : 3.85,
                1 - .45 * u);
    }

    void show(WorldKit kit, Afloat ship, Location at, int ticks) {
        var water = ShipFx.surface(at);
        Location center = at.clone().add(x, 0, z);
        center.setY(water == null ? at.getY() : water);
        var fx = new FxService.Effect(kind, 0, center, radius, strength, direction, 11, 0x71DEDA);
        Set<Player> viewers = new LinkedHashSet<>();
        for (var rider : ship.boat.getPassengers())
            if (rider instanceof Player player) viewers.add(player);
        var deck = ship.deck;
        if (deck != null)
            for (var player : ship.boat.getWorld().getNearbyPlayers(at, 5))
                if (deck.aboard(player)) viewers.add(player);
        for (Player viewer : viewers) {
            var bus = kit.api().fx().view(viewer, FxOption.WATER);
            boolean shader = bus != null && bus.effectRoom() > 0;
            if (bus != null && shader) bus.effect(fx);
            spray(viewer, center, ticks, shader);
        }
    }

    private void spray(Player viewer, Location center, int ticks, boolean shader) {
        double dx = Math.sin(direction), dz = Math.cos(direction);
        int count = shader ? 5 : 15;
        for (int i = 0; i < count; i++) {
            double u = 2. * i / (count - 1) - 1;
            Location point = center.clone();
            if (kind == WAVE) {
                double along = u * radius * .82;
                double height = (1 - u * u) * strength * (2.55 + .16 * Math.sin(ticks * .23 + i));
                point.add(dx * along, height, dz * along);
                if (!shader) viewer.spawnParticle(Particle.CLOUD, point, 1, .14, .12, .14, .01);
            } else {
                double angle = ticks * .13 + u * 5.5;
                double r = radius * (.59 + .35 * u);
                point.add(Math.cos(angle) * r, .1, Math.sin(angle) * r);
            }
            viewer.spawnParticle(Particle.SPLASH, point, shader ? 1 : 4, .15, .13, .15, .03);
        }
    }
}
