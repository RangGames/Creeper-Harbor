package wiki.creeper.harbor.world.ship;

import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;

/** Per-hull, sampled twice per second. Encounters depend on distance sailed, never idle time. */
final class SeaPassage {
    private double x = Double.NaN;
    private double z;
    private double remaining;
    private double practiceDistance;
    private int until;
    private int event;
    private float initialYaw;
    private boolean escaped;
    private int impact;
    private int warning;
    private @Nullable Player viewer;
    private @Nullable BossBar gauge;
    double effect;

    void sample(WorldKit kit, MarineTrade trade, Afloat a, Player driver, Location at) {
        if (!driver.equals(viewer)) {
            reset();
            viewer = driver;
        }
        var b = kit.balance().b();
        double sailed = Math.hypot(x - at.getX(), z - at.getZ());
        x = at.getX();
        z = at.getZ();
        if (!Double.isFinite(sailed) || sailed > 20) sailed = 0;
        // Count actual helm movement only. Never transfer fractional distance to the next driver.
        if (sailed > 0.25) {
            practiceDistance += sailed;
            int blocks = (int) practiceDistance;
            if (blocks > 0) {
                practiceDistance -= blocks;
                kit.api()
                        .service(wiki.creeper.harbor.jobs.api.JobsService.class)
                        .ifPresent(
                                jobs ->
                                        jobs.practice(
                                                driver.getUniqueId(),
                                                wiki.creeper.harbor.jobs.api.Practice.HELM,
                                                blocks));
            }
        }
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
                warning =
                        SeaConditions.warningTicks(
                                until - a.ticks, b.integer("world.voyage.warning_s", 3));
                impact = a.ticks + warning;
                kit.send(driver, "world.ocean.event_" + event);
                if (event != 0) {
                    driver.playSound(at, "minecraft:entity.boat.paddle_water", 1f, 0.6f);
                }
            }
        }
        boolean active = a.ticks < until;
        boolean left = event == 1;
        if (active && event != 0 && !escaped && SeaConditions.steered(yaw, initialYaw, left)) {
            escaped = true;
            kit.send(driver, "world.ocean.escape");
        }
        boolean success = active && (event == 0 || escaped);
        boolean danger = active && !success;
        boolean approaching = danger && a.ticks < impact;
        double surge = active ? Math.clamp(b.number("world.voyage.surge", 0.2), 0, 0.4) : 0;
        effect =
                SeaConditions.passageEffect(
                        effect,
                        surge,
                        success,
                        approaching,
                        hull.equals("icebreaker"),
                        Math.clamp(b.number("world.voyage.max_drag", 0.12), 0, 0.35));
        if (success && sailed > 0.25)
            driver.spawnParticle(Particle.SPLASH, at, 12, 1, 0.25, 1, 0.02);
        String status = !active ? "calm" : success ? "rush" : left ? "left" : "right";
        var text =
                kit.api()
                        .messages()
                        .get(
                                "world.ocean.flow",
                                Placeholder.unparsed("wind", SeaConditions.arrow(sea.wind(), yaw)),
                                Placeholder.unparsed(
                                        "tide", SeaConditions.arrow(sea.current(), yaw)),
                                Placeholder.unparsed(
                                        "bonus",
                                        (effect >= 0 ? "+" : "") + Math.round(effect * 100)),
                                Placeholder.component(
                                        "event",
                                        kit.api().messages().get("world.ocean." + status)));
        float progress = approaching ? (impact - a.ticks) / (float) warning : 1f;
        BossBar.Color color =
                approaching
                        ? BossBar.Color.YELLOW
                        : danger
                                ? BossBar.Color.RED
                                : success ? BossBar.Color.GREEN : BossBar.Color.BLUE;
        BossBar current = gauge;
        if (current == null) {
            gauge = kit.api().ui().showBossBar(driver, text, progress, color);
        } else {
            current.name(text).progress(progress).color(color);
        }
        trade.visit(driver, a, at, sailed);
    }

    /**
     * Anchor hazards to the initial course, so turning away never rotates the hazard with the boat.
     */
    void warn(Player driver, Location at, int ticks) {
        if (ticks >= until || event == 0 || escaped || ticks % 4 != 0 || !driver.equals(viewer))
            return;
        double yaw = Math.toRadians(initialYaw);
        double dx = -Math.sin(yaw), dz = Math.cos(yaw);
        double approach = Math.max(0, impact - ticks) / (double) warning;
        double side = (event == 1 ? 1 : -1) * (1.8 + 4 * approach);
        double ahead = 3 + 3 * approach;
        Location center = at.clone().add(dx * ahead - dz * side, 0.28, dz * ahead + dx * side);
        for (int i = -6; i <= 6; i++) {
            Location point = center.clone();
            if (event == 1) {
                double u = i / 6.0;
                point.add(
                        dx * 3 * u, (1 - u * u) * (1.1 + 0.3 * Math.cos(ticks * 0.4)), dz * 3 * u);
                driver.spawnParticle(Particle.SPLASH, point, 4, 0.18, 0.24, 0.18, 0.04);
                driver.spawnParticle(Particle.CLOUD, point, 1, 0.1, 0.1, 0.1, 0.005);
            } else {
                double angle = ticks * 0.18 + i * 0.8;
                double radius = 1.4 + i * 0.16;
                point.add(Math.cos(angle) * radius, radius * 0.1, Math.sin(angle) * radius);
                driver.spawnParticle(Particle.SPLASH, point, 4, 0.14, 0.12, 0.14, 0.035);
            }
        }
    }

    void reset() {
        Player old = viewer;
        BossBar bar = gauge;
        if (old != null && bar != null) old.hideBossBar(bar);
        viewer = null;
        practiceDistance = 0;
        gauge = null;
        until = 0;
        x = Double.NaN;
        effect = 0;
    }
}
