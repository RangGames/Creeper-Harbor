package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.RegionId;

/** Filters authored destination hints, never user messages or stored objective data. */
public final class RegionCoordinates {
    private RegionCoordinates() {}

    private static final String NUMBER = "-?[0-9]{1,7}(?:[.][0-9]+)?";
    private static final Pattern POINT =
            Pattern.compile(
                    "X +("
                            + NUMBER
                            + ")[ ,/]+(?:Y +"
                            + NUMBER
                            + "[ ,/]+)?Z +("
                            + NUMBER
                            + ")"
                            + "|[(] *("
                            + NUMBER
                            + ") *, *"
                            + NUMBER
                            + " *, *("
                            + NUMBER
                            + ") *[)]");

    public static boolean visited(HarborApi api, UUID player, RegionId region) {
        return api.flags().hasPlayer(player, "visited/" + region.id().name());
    }

    private static boolean visible(HarborApi api, Player viewer, double x, double z) {
        for (var region : api.content().snapshot().all(RegionDef.TYPE).values()) {
            if (region.world().equals("harbor_main") && region.contains(x, z))
                return visited(api, viewer.getUniqueId(), region.id());
        }
        return false;
    }

    private static boolean allowed(MatchResult match, BiPredicate<Double, Double> known) {
        int i = match.group(1) == null ? 3 : 1;
        return known.test(
                Double.parseDouble(match.group(i)), Double.parseDouble(match.group(i + 1)));
    }

    static String filter(String text, BiPredicate<Double, Double> known) {
        if (!text.contains("X ") && !text.contains("(")) return text;
        return POINT.matcher(text).replaceAll(m -> allowed(m, known) ? m.group() : "???");
    }

    public static String filter(HarborApi api, Player viewer, String text) {
        return filter(text, (x, z) -> visible(api, viewer, x, z));
    }

    public static Component filter(HarborApi api, Player viewer, Component text) {
        return text.replaceText(
                b ->
                        b.match(POINT)
                                .replacement(
                                        (m, builder) ->
                                                allowed(m, (x, z) -> visible(api, viewer, x, z))
                                                        ? builder
                                                        : builder.content("???")));
    }
}
