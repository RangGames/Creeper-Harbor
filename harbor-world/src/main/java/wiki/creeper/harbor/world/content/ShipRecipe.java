package wiki.creeper.harbor.world.content;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Optional shipyard recipe (proposed). The regular purchase never requires parts. */
public record ShipRecipe(long gold, Map<Part, Integer> parts) {
    public static final ItemId CORAL = ItemId.parse("item/material/coral_fragment");

    public enum Part {
        OAK_PLANKS,
        IRON_INGOT,
        STRING,
        GOLD_INGOT,
        CORAL_FRAGMENT;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public ShipRecipe {
        parts = Map.copyOf(parts);
    }

    static ShipRecipe parse(YamlNode node, ParseContext ctx, long price) {
        node.allowOnly(
                Set.of(
                        "gold",
                        "oak_planks",
                        "iron_ingot",
                        "string",
                        "gold_ingot",
                        "coral_fragment"));
        long gold = node.longValue("gold", 0);
        if (gold <= 0 || gold >= price) node.error("선박 제작비는 0보다 크고 구매가보다 낮아야 합니다");
        var parts = new EnumMap<Part, Integer>(Part.class);
        for (Part part : Part.values()) {
            if (!node.has(part.key())) continue;
            parts.put(part, node.integer(part.key(), 0, 1, 64));
            if (part == Part.CORAL_FRAGMENT) ctx.ref("item", CORAL.id(), node.pos());
        }
        if (parts.isEmpty()) node.error("선박 제작 재료가 필요합니다");
        return new ShipRecipe(gold, parts);
    }

    /** Storage only. An incomplete plan never contains any withdrawals. */
    public record Stock(int slot, Part part, int amount) {}

    public record Plan(Map<Part, Integer> counts, List<Stock> withdrawals) {
        public boolean ready() {
            return !withdrawals.isEmpty();
        }
    }

    public Plan plan(List<Stock> inventory) {
        var counts = new EnumMap<Part, Integer>(Part.class);
        var take = new ArrayList<Stock>();
        for (Stock stack : inventory) {
            Part part = stack.part();
            int held = counts.getOrDefault(part, 0);
            int needed = parts.getOrDefault(part, 0) - held;
            if (needed > 0)
                take.add(new Stock(stack.slot(), part, Math.min(needed, stack.amount())));
            counts.put(part, held + stack.amount());
        }
        boolean ready =
                parts.entrySet().stream()
                        .allMatch(e -> counts.getOrDefault(e.getKey(), 0) >= e.getValue());
        return new Plan(Map.copyOf(counts), ready ? List.copyOf(take) : List.of());
    }
}
