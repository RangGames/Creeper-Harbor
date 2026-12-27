package wiki.creeper.harbor.world.housing;

import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.DecorDef;

/** Check the host's live installation list, including local overrides, before charging off-host. */
final class DecorCatalogue {
    private static final String KEY = "harbor:housing:catalogue:";
    private final WorldKit kit;
    private CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);

    DecorCatalogue(WorldKit kit) {
        this.kit = kit;
    }

    void start() {
        // Lease (proposed): expire after missed refreshes instead of selling from a stale list.
        var _ = kit.tasks().timer(1, 20 * 30, this::publish);
    }

    void publish() {
        if (!HousingWorld.hostedHere(kit)) return;
        var snapshot = kit.api().content().snapshot();
        String key = KEY + kit.api().infra().serverId();
        pending =
                pending.thenRunAsync(
                                () -> {
                                    String list =
                                            snapshot.all(DecorDef.TYPE).values().stream()
                                                    .map(DecorCatalogue::entry)
                                                    .collect(Collectors.joining("\n"));
                                    kit.api()
                                            .redis()
                                            .sync()
                                            .set(key, list, io.lettuce.core.SetArgs.Builder.ex(90));
                                },
                                kit.tasks().virtual())
                        .exceptionally(
                                error -> {
                                    kit.log().warn("Could not publish dock decor catalogue", error);
                                    return null;
                                });
    }

    // Compare placement data only. The shop may have its own prices, names and sort order.
    static String entry(DecorDef d) {
        return d.id()
                + "|"
                + d.kind()
                + "|"
                + d.furniture()
                + "|"
                + d.block()
                + "|"
                + d.material()
                + "|"
                + d.model()
                + "|"
                + d.size()
                + "|"
                + d.fish()
                + "|"
                + d.tankModel()
                + "|"
                + d.tankModelSize();
    }

    CompletableFuture<Boolean> available(DecorDef d) {
        String host = kit.balance().b().string("world.housing.server").orElse("");
        if (host.isBlank() || HousingWorld.hostedHere(kit))
            return CompletableFuture.completedFuture(true);
        return kit.tasks()
                .supplyAsync(
                        () -> {
                            String list = kit.api().redis().sync().get(KEY + host);
                            return list != null && list.lines().anyMatch(entry(d)::equals);
                        });
    }
}
