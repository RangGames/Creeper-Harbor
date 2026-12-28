package wiki.creeper.harbor.world.sea;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.RegionCoordinates;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ActiveSeaEvent;
import wiki.creeper.harbor.world.api.FishingSpot;
import wiki.creeper.harbor.world.api.SeaEventType;

public record SeaGuide(WorldKit kit) {
    Component msg(String key, TagResolver... tags) {
        return kit.api().messages().get("sea_guide." + key, tags);
    }

    static Component name(String raw) {
        return Component.text(
                PlainTextComponentSerializer.plainText()
                        .serialize(MiniMessage.miniMessage().deserialize(raw)));
    }

    Component where(@Nullable RegionId region) {
        return region == null
                ? msg("all")
                : kit.index()
                        .get(region)
                        .map(r -> name(r.def().name()))
                        .orElseGet(() -> ContentNames.component(region.id()));
    }

    Component left(Instant until) {
        long seconds = Math.max(1, until.getEpochSecond() - Instant.now().getEpochSecond());
        return msg(
                seconds < 60 ? "second" : "minute",
                unparsed("n", Long.toString(seconds < 60 ? seconds : (seconds + 59) / 60)));
    }

    public Component line(String key, String raw, @Nullable RegionId region, Instant at) {
        String pattern = key.equals("recent") || key.equals("next") ? "M/d HH:mm" : "HH:mm";
        return msg(
                key,
                component("event", name(raw)),
                component("where", where(region)),
                unparsed(
                        "time",
                        DateTimeFormatter.ofPattern(pattern)
                                .format(at.atZone(kit.api().time().zone()))),
                component("left", left(at)));
    }

    java.util.List<Component> instructions(
            org.bukkit.command.CommandSender viewer,
            SeaEventType type,
            @Nullable RegionId region,
            @Nullable String area) {
        Component hint = msg(type.key());
        if (region != null
                && area != null
                && (!(viewer instanceof Player player)
                        || RegionCoordinates.visited(kit.api(), player.getUniqueId(), region))) {
            var entry = kit.index().get(region).orElse(null);
            if (entry != null)
                for (var shape : entry.areas()) {
                    if (!area.equals(shape.area().id())) continue;
                    var points = shape.area().bounds();
                    var x = points.stream().mapToDouble(p -> p.x()).summaryStatistics();
                    var z = points.stream().mapToDouble(p -> p.z()).summaryStatistics();
                    return java.util.List.of(
                            msg(
                                    "bounds",
                                    unparsed("xmin", num(x.getMin())),
                                    unparsed("xmax", num(x.getMax())),
                                    unparsed("zmin", num(z.getMin())),
                                    unparsed("zmax", num(z.getMax()))),
                            hint);
                }
        }
        return java.util.List.of(hint);
    }

    static String num(double n) {
        return n == Math.rint(n) ? Long.toString((long) n) : Double.toString(n);
    }

    Component notice(org.bukkit.command.CommandSender viewer, ActiveSeaEvent e, String key) {
        var line = line(key, e.name(), e.region(), key.equals("warn") ? e.startsAt() : e.endsAt());
        if (key.equals("live") || key.equals("warn"))
            for (var part : instructions(viewer, e.type(), e.region(), e.area()))
                line = line.appendNewline().append(part);
        return line.clickEvent(CommandClicks.run("/해상"));
    }

    static String bearing(double dx, double dz) {
        if (Math.hypot(dx, dz) < 1) return "현재 위치";
        int sector = Math.floorMod((int) Math.round(Math.atan2(dx, -dz) * 4 / Math.PI), 8);
        return switch (sector) {
            case 0 -> "북쪽";
            case 1 -> "북동쪽";
            case 2 -> "동쪽";
            case 3 -> "남동쪽";
            case 4 -> "남쪽";
            case 5 -> "남서쪽";
            case 6 -> "서쪽";
            default -> "북서쪽";
        };
    }

    public Component position(Player player, FishingSpot spot) {
        var at = WorldKit.loc(player);
        return msg(
                "spot",
                unparsed("bearing", bearing(spot.x() - at.getX(), spot.z() - at.getZ())),
                unparsed(
                        "distance",
                        Long.toString(
                                Math.round(Math.sqrt(spot.distanceSquared(at.getX(), at.getZ()))))),
                component("left", left(spot.movesAt())));
    }

    public Component radius() {
        return msg("radius", unparsed("radius", num(kit.balance().spotRadius())));
    }

    public static boolean visible(FishingSpot s, Instant now) {
        return !s.hidden() && now.isBefore(s.movesAt());
    }
}
