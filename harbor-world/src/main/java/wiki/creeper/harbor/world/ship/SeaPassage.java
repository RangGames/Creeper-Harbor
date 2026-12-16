package wiki.creeper.harbor.world.ship;

import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.world.WorldKit;

/** Per-hull, sampled twice per second. Encounters depend on distance sailed, never idle time. */
final class SeaPassage {
    private double x = Double.NaN;
    private double z;
    private double remaining;
    private int until;
    private int event;
    private float initialYaw;
    private boolean escaped;
    double effect;

    void sample(WorldKit kit, MarineTrade trade, Afloat a, Player driver, Location at) {
        var b = kit.balance().b();
        double sailed = Math.hypot(x - at.getX(), z - at.getZ());
        x = at.getX();
        z = at.getZ();
        if (!Double.isFinite(sailed) || sailed > 20) sailed = 0;
        var hull = a.row.type().name();
        var sea =
                SeaConditions.at(
                        x,
                        z,
                        System.currentTimeMillis() / 1000,
                        b.integer("world.voyage.wind_period_s", 240));
        float yaw = at.getYaw();
        effect =
                sea.effect(
                        hull,
                        yaw,
                        Math.clamp(b.number("world.voyage.wind", 0.12), 0, 0.25),
                        Math.clamp(b.number("world.voyage.current", 0.08), 0, 0.20));
        if (remaining <= 0)
            remaining =
                    Math.max(30, b.integer("world.voyage.encounter_m", 360))
                            * ThreadLocalRandom.current().nextDouble(0.75, 1.25);
        if (until <= a.ticks && sailed > 0.25) {
            remaining -= sailed;
            if (remaining <= 0) {
                event = ThreadLocalRandom.current().nextInt(3);
                initialYaw = yaw;
                escaped = false;
                until = a.ticks + 20 * Math.clamp(b.integer("world.voyage.encounter_s", 12), 3, 60);
                kit.send(driver, "world.ocean.event_" + event);
            }
        }
        String status = "calm";
        if (a.ticks < until) {
            double boost = Math.clamp(b.number("world.voyage.surge", 0.2), 0, 0.4);
            boolean left = event == 1;
            if (event != 0
                    && !escaped
                    && sailed > 0.25
                    && SeaConditions.steered(yaw, initialYaw, left)) {
                escaped = true;
                kit.send(driver, "world.ocean.escape");
            }
            boolean success = event == 0 || escaped;
            status = success ? "rush" : left ? "left" : "right";
            effect += success ? boost : hull.equals("icebreaker") ? 0 : -boost;
            if (sailed > 0.25)
                driver.spawnParticle(
                        success ? Particle.SPLASH : Particle.CLOUD, at, 12, 1, 0.25, 1, 0.02);
        }
        effect = Math.clamp(effect, -0.35, 0.55);
        if (a.ticks % 20 == 0 && (sailed > 0.25 || a.ticks < until)) {
            kit.actionBar(
                    driver,
                    "world.ocean.flow",
                    Placeholder.unparsed("wind", SeaConditions.arrow(sea.wind(), yaw)),
                    Placeholder.unparsed("tide", SeaConditions.arrow(sea.current(), yaw)),
                    Placeholder.unparsed(
                            "bonus", (effect >= 0 ? "+" : "") + Math.round(effect * 100)),
                    Placeholder.component(
                            "event", kit.api().messages().get("world.ocean." + status)));
        }
        trade.visit(driver, a, at, sailed);
    }

    void reset() {
        x = Double.NaN;
        effect = 0;
    }
}
