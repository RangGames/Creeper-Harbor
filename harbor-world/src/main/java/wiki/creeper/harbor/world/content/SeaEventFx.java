package wiki.creeper.harbor.world.content;

import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.yaml.YamlNode;
import wiki.creeper.harbor.world.api.SeaEventType;

/**
 * Shader presentation of a sea event (world/events.yml {@code fx}, proposed). No server API.
 *
 * @param color theme color 0xRRGGBB (storm bolts, ghost green, tournament gold…)
 * @param size type specific size in blocks: ghost ship orbit radius, glow radius of a special event
 *     (0 = unused)
 * @param reach blocks outside the storm waters or the tournament zone over which the look fades
 * @param zone tournament competition zone (a glowing ring on the water; null = no ring)
 */
public record SeaEventFx(int color, double size, double reach, @Nullable Zone zone) {

    /** Circle on the water of a region's world. */
    public record Zone(RegionId region, double x, double z, double radius) {}

    private static final Set<String> FIELDS = Set.of("color", "size", "reach", "zone");

    /** Look of a type when events.yml says nothing. */
    public static SeaEventFx defaults(SeaEventType type) {
        return switch (type) {
            case STORM -> new SeaEventFx(0xBFD4FF, 0, 96, null);
            case GHOST_SHIP -> new SeaEventFx(0x5CFFB0, 38, 0, null);
            case MIGRATION -> new SeaEventFx(0x9FE8FF, 0, 0, null);
            case TOURNAMENT -> new SeaEventFx(0xFFC94A, 0, 160, null);
            case SPECIAL -> new SeaEventFx(0xFFD27A, 24, 0, null);
        };
    }

    static SeaEventFx parse(Optional<YamlNode> raw, SeaEventType type, ParseContext ctx) {
        SeaEventFx base = defaults(type);
        if (raw.isEmpty()) {
            return base;
        }
        YamlNode node = raw.get();
        node.allowOnly(FIELDS);
        int color = base.color();
        Optional<String> hex = node.optString("color");
        if (hex.isPresent()) {
            Integer parsed = color(hex.get());
            if (parsed == null) {
                node.error("color는 \"#RRGGBB\" 형식입니다: '" + hex.get() + "'");
            } else {
                color = parsed;
            }
        }
        double size = node.number("size", base.size());
        double reach = node.number("reach", base.reach());
        if (size < 0 || size > 512 || reach < 0 || reach > 1000) {
            node.error("size는 0~512, reach는 0~1000입니다");
        }
        Zone zone = null;
        Optional<YamlNode> z = node.get("zone");
        if (z.isPresent()) {
            YamlNode zn = z.get();
            zn.allowOnly(Set.of("region", "x", "z", "radius"));
            HarborId region =
                    zn.require("region")
                            .flatMap(n -> n.asId(RegionId.PREFIX))
                            .orElse(HarborId.parse("region/invalid"));
            zn.get("region").ifPresent(n -> ctx.ref("region", region, n.pos()));
            double radius = zn.number("radius", 48);
            if (radius < 4 || radius > 900) {
                zn.error("radius는 4~900입니다");
            }
            zone = new Zone(new RegionId(region), zn.number("x"), zn.number("z"), radius);
        }
        return new SeaEventFx(color, size, reach, zone);
    }

    static @Nullable Integer color(String raw) {
        String hex = raw.startsWith("#") ? raw.substring(1) : raw;
        if (!hex.matches("[0-9a-fA-F]{6}")) {
            return null;
        }
        return Integer.parseInt(hex, 16);
    }
}
