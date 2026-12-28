package wiki.creeper.harbor.core.relay;

import com.google.gson.JsonObject;
import java.util.UUID;

/** One-use dock intent in the world router's arrival slot. Never contains an executable command. */
public final class DockArrival {
    private DockArrival() {}

    public static final String PREFIX = "harbor:world:arrive:";

    static String ticket(String server) {
        JsonObject value = new JsonObject();
        value.addProperty("dockHome", server);
        value.addProperty("request", UUID.randomUUID().toString());
        return value.toString();
    }

    public static boolean matches(JsonObject value, String server) {
        return value.has("dockHome")
                && !value.has("world")
                && server.equals(value.get("dockHome").getAsString())
                && value.has("request")
                && !value.get("request").getAsString().isBlank();
    }
}
