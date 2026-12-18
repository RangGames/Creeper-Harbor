package wiki.creeper.harbor.core.item;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.ItemService;
import wiki.creeper.harbor.core.api.MessageService;

/**
 * Stat lines of fishing gear tooltips (rods and the line, float and reel parts): one line per stat
 * that has a message, in a fixed order, under a header. The values are the ones fishing actually
 * uses (Harbor-Fishing CastHandler, Minigame), so the tooltip never promises more than the game
 * applies. Messages: item.gear.stat.&lt;key&gt; (dots and pluses of conditional keys become
 * underscores), falling back to the bait wording item.stat.&lt;key&gt;; keys without either are not
 * shown (swing_ticks is only the hook animation).
 */
final class GearStatLines {

    /** Display order; keys not listed follow in name order. */
    private static final List<String> ORDER =
            List.of(
                    "bite_wait",
                    "line_strength",
                    "reel_speed",
                    "tension_safe_zone",
                    "stability",
                    "cast_distance",
                    "bite_proof",
                    "rare_weight",
                    "epic_weight",
                    "legend_chance");

    private GearStatLines() {}

    static boolean isGear(ItemDef.Type type) {
        return type == ItemDef.Type.ROD
                || type == ItemDef.Type.LINE
                || type == ItemDef.Type.FLOAT
                || type == ItemDef.Type.REEL;
    }

    /** Header and stat lines (empty for a part without shown stats). */
    static List<Component> lines(
            ItemDef def, Map<String, Double> base, MessageService messages, Balance balance) {
        List<Component> stats = new ArrayList<>();
        for (Map.Entry<String, Double> e : ordered(def.stats())) {
            String key = e.getKey();
            double v = e.getValue();
            if (v == 0 && base.getOrDefault(key, 0.0) == 0) {
                continue;
            }
            String message = messageKey(key, messages);
            if (message == null) {
                continue;
            }
            stats.add(
                    line(
                            messages,
                            message,
                            resolver(
                                    key,
                                    v,
                                    base.getOrDefault(key, 0.0),
                                    def.type() == ItemDef.Type.ROD,
                                    balance)));
        }
        boolean rod = def.type() == ItemDef.Type.ROD;
        if (stats.isEmpty() && !rod) {
            return List.of();
        }
        List<Component> result = new ArrayList<>();
        result.add(Component.empty());
        result.add(line(messages, rod ? "item.gear.header.rod" : "item.gear.header.part", null));
        if (stats.isEmpty()) {
            result.add(line(messages, "item.gear.none", null));
        }
        result.addAll(stats);
        return result;
    }

    private static List<Map.Entry<String, Double>> ordered(Map<String, Double> stats) {
        List<Map.Entry<String, Double>> result = new ArrayList<>();
        TreeMap<String, Double> rest = new TreeMap<>(stats);
        for (String base : ORDER) {
            // The plain key first, then its conditional variants (bite_wait.night …)
            for (String key : List.copyOf(rest.keySet())) {
                if (key.equals(base) || key.startsWith(base + ".")) {
                    result.add(Map.entry(key, rest.remove(key)));
                }
            }
        }
        result.addAll(rest.entrySet());
        return result;
    }

    private static @Nullable String messageKey(String stat, MessageService messages) {
        String gear = "item.gear.stat." + stat.replace('.', '_').replace('+', '_');
        if (messages.has(gear)) {
            return gear;
        }
        String bait = "item.stat." + stat;
        return messages.has(bait) ? bait : null;
    }

    private static TagResolver resolver(
            String key, double v, double base, boolean rod, Balance balance) {
        // Lower is better for the bite wait (a shorter wait), higher for everything else
        boolean good = key.startsWith("bite_wait") ? v < 0 : v > 0;
        var color =
                rod
                        ? (key.equals("stability")
                                ? ItemService.statColor(-Math.abs(v), -Math.abs(base))
                                : ItemService.statColor(v, base))
                        : (good ? NamedTextColor.GREEN : NamedTextColor.RED);
        double step = balance.number("fishing.line_strength_step", 0.08);
        return TagResolver.resolver(
                Placeholder.unparsed("percent", signed(v * 100, true)),
                Placeholder.unparsed("signed", signed(v, false)),
                Placeholder.unparsed("value", plain(v)),
                Placeholder.unparsed(
                        "amount", String.format(Locale.ROOT, "%.0f", Math.abs(v * 100))),
                Placeholder.component("limit", Component.text(signed(v * step * 100, true), color)),
                Placeholder.styling("good", color));
    }

    private static String signed(double v, boolean whole) {
        String text =
                whole || v == Math.rint(v)
                        ? String.format(Locale.ROOT, "%+.0f", v)
                        : String.format(Locale.ROOT, "%+.2f", v);
        return text.replace("-", "−");
    }

    private static String plain(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    private static Component line(
            MessageService messages, String key, @Nullable TagResolver resolver) {
        Component c = resolver == null ? messages.get(key) : messages.get(key, resolver);
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
