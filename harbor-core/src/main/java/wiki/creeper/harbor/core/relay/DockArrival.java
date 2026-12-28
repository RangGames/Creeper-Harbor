package wiki.creeper.harbor.core.relay;

import com.google.gson.JsonObject;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Only a dock destination goes on the wire, never an executable command. */
public final class DockArrival {
    public static final String PREFIX = "harbor:world:arrive:";

    private enum Kind {
        HOME,
        FLEET,
        VISIT,
        ACTION,
        GALLERY
    }

    static final DockArrival PERSONAL = new DockArrival(Kind.HOME, "");
    private final Kind kind;
    private final String destination;

    private DockArrival(Kind kind, String destination) {
        this.kind = kind;
        this.destination = destination;
    }

    private static final Set<String> LISTS = Set.of("둘러보기", "순위", "협업", "최근", "추천목록");
    private static final Set<String> SORTS = Set.of("주간", "인기", "방문", "새", "성장", "협업", "최근", "추천");

    // Match the read-only entry points of HousingArgs. Never relay management actions as visits.
    static boolean visitAction(String action) {
        return LISTS.contains(action)
                || action.equals("방문")
                || action.equals("검색")
                || action.equals("목록")
                || action.equals("랜덤");
    }

    static Optional<DockArrival> visit(String target) {
        if (target.isEmpty()
                || target.length() > 256
                || target.chars().anyMatch(Character::isISOControl)) return Optional.empty();
        String[] parts = target.split(" ", -1);
        String action = parts[0];
        if (!visitAction(action)) return Optional.empty();
        boolean valid =
                switch (action) {
                    case "방문" ->
                            parts.length == 1
                                    || (parts.length == 2
                                            && parts[1].matches("[a-zA-Z0-9_]{1,16}"));
                    case "검색" -> parts.length == 1 || !target.substring(3).isBlank();
                    case "목록", "랜덤" -> parts.length == 1;
                    default -> {
                        int page =
                                action.equals("둘러보기")
                                                && parts.length > 1
                                                && SORTS.contains(parts[1])
                                        ? 2
                                        : 1;
                        yield parts.length == page
                                || (parts.length == page + 1 && validPage(parts[page]));
                    }
                };
        return valid ? Optional.of(new DockArrival(Kind.VISIT, target)) : Optional.empty();
    }

    private static boolean validPage(String text) {
        try {
            return text.matches("[0-9]+") && Integer.parseInt(text) > 0;
        } catch (NumberFormatException overflow) {
            return false;
        }
    }

    static Optional<DockArrival> fleet(String line) {
        if (line.equals("선단 부두")) return Optional.of(new DockArrival(Kind.FLEET, ""));
        if (!line.startsWith("선단 방문 ")) return Optional.empty();
        String name = line.substring("선단 방문 ".length());
        return validName(name) ? Optional.of(new DockArrival(Kind.FLEET, name)) : Optional.empty();
    }

    private static boolean validName(String name) {
        return name.matches("[가-힣a-zA-Z0-9_]{2,10}");
    }

    static Optional<DockArrival> action(String args) {
        return DockCommand.validAction(args)
                ? Optional.of(new DockArrival(Kind.ACTION, args))
                : Optional.empty();
    }

    static Optional<DockArrival> gallery(String args) {
        return args.isEmpty() || args.equals("내기록")
                ? Optional.of(new DockArrival(Kind.GALLERY, args))
                : Optional.empty();
    }

    String label() {
        return switch (kind) {
            case FLEET -> "선단";
            case GALLERY -> "어획전시";
            default -> "부두";
        };
    }

    public boolean isFleet() {
        return kind == Kind.FLEET;
    }

    public String command() {
        return switch (kind) {
            case HOME -> "부두 이동";
            case FLEET -> destination.isEmpty() ? "선단 부두" : "선단 방문 " + destination;
            case VISIT, ACTION -> "부두 " + destination;
            case GALLERY -> destination.isEmpty() ? "어획전시" : "어획전시 내기록";
        };
    }

    String ticket(String server) {
        JsonObject value = new JsonObject();
        value.addProperty("dockHome", server);
        value.addProperty("request", UUID.randomUUID().toString());
        if (kind == Kind.FLEET) value.addProperty("fleet", destination);
        if (kind == Kind.VISIT) value.addProperty("visit", destination);
        if (kind == Kind.ACTION) value.addProperty("action", destination);
        if (kind == Kind.GALLERY) value.addProperty("gallery", destination);
        return value.toString();
    }

    public static Optional<DockArrival> read(JsonObject value, String server) {
        if (!string(value, "dockHome")
                || !server.equals(value.get("dockHome").getAsString())
                || !string(value, "request")
                || value.get("request").getAsString().isBlank()) return Optional.empty();
        if (value.size() == 2) return Optional.of(PERSONAL);
        if (value.size() != 3) return Optional.empty();
        if (string(value, "visit")) return visit(value.get("visit").getAsString());
        if (string(value, "action")) return action(value.get("action").getAsString());
        if (string(value, "gallery")) return gallery(value.get("gallery").getAsString());
        if (!string(value, "fleet")) return Optional.empty();
        String name = value.get("fleet").getAsString();
        return name.isEmpty() || validName(name)
                ? Optional.of(new DockArrival(Kind.FLEET, name))
                : Optional.empty();
    }

    private static boolean string(JsonObject value, String key) {
        return value.has(key)
                && value.get(key).isJsonPrimitive()
                && value.getAsJsonPrimitive(key).isString();
    }
}
