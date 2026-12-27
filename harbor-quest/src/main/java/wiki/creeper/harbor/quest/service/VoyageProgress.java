package wiki.creeper.harbor.quest.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.fishing.api.CatchSource;

/** Permanent milestones. The HUD can be hidden, delayed or gone by the time a sale settles. */
final class VoyageProgress {
    static final String MODE = "tutorial/voyage";
    static final String FISH = "tutorial/rod_catch";
    static final String SOLD = "tutorial/first_sale";

    private final FlagService flags;
    private final Logger log;
    private final Map<UUID, CompletableFuture<?>> settling = new HashMap<>();

    VoyageProgress(FlagService flags, Logger log) {
        this.flags = flags;
        this.log = log;
    }

    boolean caught(UUID id) {
        return flags.hasPlayer(id, FISH);
    }

    boolean sold(UUID id) {
        return flags.hasPlayer(id, SOLD);
    }

    void guide(UUID id, boolean enabled) {
        String mode = enabled ? "on" : "off";
        if (!mode.equals(flags.playerValue(id, MODE).orElse(null))) save(id, MODE, mode);
    }

    void catchFish(UUID id, CatchSource source, boolean released, BooleanSupplier arrived) {
        if (source != CatchSource.ROD
                || released
                || !flags.hasPlayer(id, MODE)
                || caught(id)
                || sold(id)
                || !arrived.getAsBoolean()) return;
        save(id, FISH, "1");
    }

    // PlayerManager removes the online flag cache on quit. Retain eligibility only until the
    // already pending transaction has delivered its receipt. A finished trade alone is not a sale.
    void departing(UUID id, CompletableFuture<?> trade) {
        if (caught(id) && !sold(id)) settling.put(id, trade);
    }

    void settled(UUID id, CompletableFuture<?> trade) {
        settling.remove(id, trade);
    }

    void sale(UUID id) {
        if ((settling.remove(id) != null || caught(id)) && !sold(id)) save(id, SOLD, "1");
    }

    private void save(UUID id, String key, String value) {
        var _ =
                flags.setPlayer(id, FlagService.Scope.PERM, key, value)
                        .exceptionally(
                                error -> {
                                    log.warn(
                                            "Tutorial progress save failed for {} {}",
                                            id,
                                            key,
                                            error);
                                    return null;
                                });
    }
}
