package wiki.creeper.harbor.core.api;

import java.util.*;
import wiki.creeper.harbor.core.api.PartyService.Role;

/** Boss wire keys must survive server moves, including the leader's selected combat role. */
public final class PartyRoles {
    private PartyRoles() {}

    public static final List<Role> ROLES =
            List.of(Role.REELER, Role.HARPOONER, Role.CAPTAIN, Role.MECHANIC, Role.QUARTERMASTER);

    public static String key(Role role) {
        return role == Role.REELER ? "anchor" : role.name().toLowerCase(Locale.ROOT);
    }

    public static String label(Role role) {
        return switch (role) {
            case REELER -> "앵커";
            case HARPOONER -> "작살수";
            case CAPTAIN -> "선장";
            case MECHANIC -> "정비사";
            case QUARTERMASTER -> "보급관";
            default -> throw new IllegalArgumentException(role.name());
        };
    }

    public static Optional<Role> parse(String value) {
        if (value.equalsIgnoreCase("reeler") || value.equals("릴러")) return Optional.of(Role.REELER);
        if (value.equals("조타수")) return Optional.of(Role.CAPTAIN);
        return ROLES.stream()
                .filter(r -> label(r).equals(value) || key(r).equalsIgnoreCase(value))
                .findFirst();
    }
}
