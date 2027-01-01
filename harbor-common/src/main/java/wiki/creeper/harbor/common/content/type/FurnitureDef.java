package wiki.creeper.harbor.common.content.type;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Furniture (furniture/furniture.yml, proposed). Placed as an ItemDisplay (model) + Interaction
 * (click hitbox). The model is an item model from the resource pack.
 *
 * <pre>{@code
 * - {id: furniture/fishing_chair, name: Fishing Chair, model: "harbor:decor/fishing_chair", seat: 0.45, solid: true}
 * - {id: furniture/table_lamp, name: Table Lamp, model: "harbor:furniture/table_lamp", width: 0.5, height: 0.8, light: 12}
 * }</pre>
 *
 * @param model item model key (looks like base_item if missing from the pack)
 * @param baseItem vanilla item shown when there is no model
 * @param width click hitbox width (blocks)
 * @param height click hitbox height (blocks)
 * @param seat sitting height (feet position, from the block floor). null means it cannot be sat on
 * @param solid whether it collides (fills barrier blocks up to the hitbox height; one block wide)
 * @param light brightness 0~15 (light block; if solid, the block right above the furniture)
 * @param rotation rotation steps (legacy 4 is read as 8, 8 = 45 degrees, 16 = 22.5 degrees)
 * @param scale model scale factor (0.1~8; up to 8 so wide signs can exceed the 48-unit model range,
 *     proposed)
 * @param offsetY model height (from the block floor; the center of the item model sits at this
 *     height)
 * @param yaw model turn within the piece (degrees about Y, proposed), for models drawn facing
 *     sideways
 * @param seats number of seats side by side (1~4, proposed), spread across the piece (left to right
 *     as seen from the front) so several players can share a long bench or a double bed
 * @param seatSpacing distance between neighbouring seats (blocks, proposed)
 * @param lie where the head points when lying (proposed): null = sit, otherwise the piece is a bed
 *     and {@code seat} is the height of the mattress top
 * @param glow whether the model ignores world light (full brightness at night, proposed)
 * @param span blocks the piece covers side by side (1~5, proposed): the placed block and the blocks
 *     to the placer's right; the model, hitbox and seats sit centred on them, solid fills them all.
 *     A diagonal span uses the same physical length as an axis-aligned one.
 * @param topBlock real block set on top of the piece when it is placed (proposed), such as {@code
 *     minecraft:lantern}: the block above the hitbox (the light block's place, which it replaces)
 *     must be free to place the piece; it cannot be broken on its own (breaking it picks the piece
 *     up) and goes with the piece. null for none
 * @param particle particle that drifts softly around the piece (proposed), such as {@code end_rod}:
 *     a few at a time on a ring just outside the hitbox, from the floor to its top. null for none
 * @param footprint side of the square of blocks the piece stands on (1, 3 or 5, proposed), centred
 *     on the placed block: solid fills them all. Not with span
 * @param spin seconds the model takes for one turn about Y (proposed), 0 for still; negative turns
 *     the other way
 * @param bob how high the model floats up and down (blocks, proposed), slowly, never below where it
 *     stands; 0 for still
 * @param bobSeconds seconds of one float up and back down (proposed, 1~60, default 4); each placed
 *     piece starts at its own point of the float, so pieces side by side never move together
 * @param wallOffset shift toward the supporting wall in blocks (proposed), zero for free placement
 * @param menuOrder catalogue priority (proposed), lower values first, ties by id
 */
public record FurnitureDef(
        HarborId id,
        String name,
        String model,
        String baseItem,
        double width,
        double height,
        @Nullable Double seat,
        boolean solid,
        int light,
        int rotation,
        double scale,
        double offsetY,
        double yaw,
        int seats,
        double seatSpacing,
        @Nullable Lie lie,
        boolean glow,
        int span,
        @Nullable String topBlock,
        @Nullable String particle,
        int footprint,
        double spin,
        double bob,
        double bobSeconds,
        double wallOffset,
        int menuOrder) {

    /** Which end of a bed the head lies at, as seen from the front of the piece (proposed). */
    public enum Lie {
        /** Head toward the front (the side that faced the placer). */
        FRONT,
        /** Head toward the back. */
        BACK
    }

    public static final String PREFIX = "furniture/";

    private static final Pattern KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static final Pattern BLOCK =
            Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+(\\[[a-z0-9_=,]*\\])?");

    private static final Pattern PARTICLE = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");

    private static final Set<Integer> ROTATIONS = Set.of(4, 8, 16);

    public static final ContentType.Entries<FurnitureDef> TYPE =
            new ContentType.Entries<>(
                    "furniture",
                    List.of("furniture/furniture.yml"),
                    PREFIX,
                    FurnitureDef::parse,
                    FurnitureDef::id);

    /**
     * How far the piece's centre sits from the placed block's centre toward the placer's right
     * (blocks): half a block per extra block it spans.
     */
    public double spanShift() {
        return (span - 1) / 2.0;
    }

    /** Number of blocks filled with barriers when solid (hitbox height rounded up, at least 1). */
    public int solidCells() {
        return solid ? Math.max(1, (int) Math.ceil(height - 1e-6)) : 0;
    }

    static FurnitureDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(
                Set.of(
                        "id",
                        "name",
                        "model",
                        "base_item",
                        "width",
                        "height",
                        "seat",
                        "solid",
                        "light",
                        "rotation",
                        "scale",
                        "offset_y",
                        "yaw",
                        "seats",
                        "seat_spacing",
                        "lie",
                        "glow",
                        "span",
                        "top_block",
                        "particle",
                        "footprint",
                        "spin",
                        "bob",
                        "bob_seconds",
                        "wall_offset",
                        "menu_order"));
        HarborId id =
                node.require("id")
                        .flatMap(n -> n.asId(PREFIX))
                        .orElse(HarborId.parse(PREFIX + "invalid"));
        String model = node.string("model");
        if (!KEY.matcher(model).matches()) {
            node.error("model은 'harbor:furniture/x' 같은 키여야 합니다: '" + model + "'");
        }
        String baseItem = node.string("base_item", "minecraft:paper");
        if (!KEY.matcher(baseItem).matches()) {
            node.error("base_item은 'minecraft:paper' 같은 키여야 합니다: '" + baseItem + "'");
        }
        double width = range(node, "width", 1.0, 0.1, 4.0);
        boolean chair = node.has("seat") && !node.has("lie");
        double height = range(node, "height", 1.0, 0.1, chair ? 7.0 : 4.0);
        Double seat = null;
        if (node.has("seat")) {
            seat = range(node, "seat", 0.5, -0.5, chair ? Math.max(3.0, height) : 3.0);
        }
        Lie lie = null;
        if (node.has("lie")) {
            String raw = node.string("lie");
            switch (raw) {
                case "front" -> lie = Lie.FRONT;
                case "back" -> lie = Lie.BACK;
                default -> node.error("lie는 front · back 중 하나여야 합니다: '" + raw + "'");
            }
            if (seat == null) {
                node.error("lie를 쓰려면 seat(매트리스 높이)도 적어야 합니다");
            }
        }
        int rotation = node.integer("rotation", 8);
        if (!ROTATIONS.contains(rotation)) {
            node.error("rotation은 4 · 8 · 16 중 하나여야 합니다: " + rotation);
        }
        String topBlock = node.has("top_block") ? node.string("top_block") : null;
        if (topBlock != null && !BLOCK.matcher(topBlock).matches()) {
            node.error("top_block은 'minecraft:lantern' 같은 블록이어야 합니다: '" + topBlock + "'");
        }
        String particle = node.has("particle") ? node.string("particle") : null;
        if (particle != null && !PARTICLE.matcher(particle).matches()) {
            node.error("particle은 'end_rod' 같은 파티클 이름이어야 합니다: '" + particle + "'");
        }
        int span = node.integer("span", 1, 1, 5);
        int footprint = node.integer("footprint", 1, 1, 5);
        if (footprint % 2 == 0) {
            node.error("footprint는 1 · 3 · 5 중 하나여야 합니다 (놓은 칸이 가운데): " + footprint);
            footprint = 1;
        }
        if (footprint > 1 && span > 1) {
            node.error("footprint와 span은 함께 쓸 수 없습니다");
        }
        // Older server catalogues use 4 for a grid-aligned piece. All furniture now supports
        // diagonals without rewriting saved worlds or replacing per-server catalogues.
        if (rotation == 4) rotation = 8;
        double wallOffset = range(node, "wall_offset", 0, 0, 0.5);
        return new FurnitureDef(
                id,
                node.string("name"),
                model,
                baseItem,
                width,
                height,
                seat,
                node.bool("solid", false),
                node.integer("light", 0, 0, 15),
                rotation,
                range(node, "scale", 1.0, 0.1, 8.0),
                range(node, "offset_y", 0.5, -1.0, 4.0),
                range(node, "yaw", 0.0, -360.0, 360.0),
                node.integer("seats", 1, 1, 4),
                range(node, "seat_spacing", 0.9, 0.3, 2.0),
                lie,
                node.bool("glow", false),
                span,
                topBlock,
                particle,
                footprint,
                range(node, "spin", 0.0, -600.0, 600.0),
                range(node, "bob", 0.0, 0.0, 2.0),
                range(node, "bob_seconds", 4.0, 1.0, 60.0),
                wallOffset,
                node.integer("menu_order", 10000, 0, 10000));
    }

    private static double range(
            YamlNode node, String key, double fallback, double min, double max) {
        double v = node.number(key, fallback);
        if (v < min || v > max) {
            node.error(key + "는 " + min + "~" + max + " 사이여야 합니다: " + v);
            return fallback;
        }
        return v;
    }
}
