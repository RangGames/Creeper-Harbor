package wiki.creeper.harbor.core.relay;

import com.google.gson.JsonObject;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Only a dock destination goes on the wire, never an executable command. */
public final class DockArrival {
    public static final String PREFIX = "harbor:world:arrive:";
    static final DockArrival PERSONAL = new DockArrival(null);

    // Null means personal, empty means the player's own fleet, otherwise a public fleet name.
    private final @Nullable String fleet;

    private DockArrival(@Nullable String fleet) {
        this.fleet = fleet;
    }

    static Optional<DockArrival> fleet(String line) {
        if (line.equals("선단 부두")) return Optional.of(new DockArrival(""));
        if (!line.startsWith("선단 방문 ")) return Optional.empty();
        String name = line.substring("선단 방문 ".length());
        return validName(name) ? Optional.of(new DockArrival(name)) : Optional.empty();
    }

    private static boolean validName(String name) {
        return name.matches("[가-힣a-zA-Z0-9_]{2,10}");
    }

    public boolean isFleet() {
        return fleet != null;
    }

    public String command() {
        if (fleet == null) return "부두 이동";
        return fleet.isEmpty() ? "선단 부두" : "선단 방문 " + fleet;
    }

    String ticket(String server) {
        JsonObject value = new JsonObject();
        value.addProperty("dockHome", server);
        value.addProperty("request", UUID.randomUUID().toString());
        if (fleet != null) value.addProperty("fleet", fleet);
        return value.toString();
    }

    public static Optional<DockArrival> read(JsonObject value, String server) {
        if (!string(value, "dockHome")
                || !server.equals(value.get("dockHome").getAsString())
                || !string(value, "request")
                || value.get("request").getAsString().isBlank()) return Optional.empty();
        if (value.size() == 2) return Optional.of(PERSONAL);
        if (value.size() != 3 || !string(value, "fleet")) return Optional.empty();
        String name = value.get("fleet").getAsString();
        return name.isEmpty() || validName(name)
                ? Optional.of(new DockArrival(name))
                : Optional.empty();
    }

    private static boolean string(JsonObject value, String key) {
        return value.has(key)
                && value.get(key).isJsonPrimitive()
                && value.getAsJsonPrimitive(key).isString();
    }
}
