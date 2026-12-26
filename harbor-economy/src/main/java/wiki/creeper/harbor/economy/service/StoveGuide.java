package wiki.creeper.harbor.economy.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.economy.content.StationDef;

/** Use the same station definitions as the cooking range check. */
final class StoveGuide {
    private StoveGuide() {}

    static String location(StationDef s) {
        return s.name()
                + "  ("
                + (int) Math.floor(s.x())
                + ", "
                + (int) Math.floor(s.y())
                + ", "
                + (int) Math.floor(s.z())
                + ")";
    }

    static String[] hints(HarborApi api, String... instructions) {
        var lines = new ArrayList<>(List.of(instructions));
        api.content().snapshot().all(StationDef.TYPE).values().stream()
                .filter(s -> s.kind() == StationDef.Kind.COOKING)
                .sorted(Comparator.comparingDouble(s -> Math.hypot(s.x(), s.z())))
                .map(StoveGuide::location)
                .forEachOrdered(lines::add);
        return lines.toArray(String[]::new);
    }

    static void show(HarborApi api, Player player) {
        api.messages().send(player, "economy.inn.near_stove");
        for (String hint : hints(api))
            player.sendMessage(Component.text(hint, NamedTextColor.GRAY));
    }

    static String label(HarborApi api, String key) {
        return PlainTextComponentSerializer.plainText()
                .serialize(api.messages().get("economy.inn." + key));
    }
}
