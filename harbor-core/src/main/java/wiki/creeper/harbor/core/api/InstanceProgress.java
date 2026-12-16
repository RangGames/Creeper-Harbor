package wiki.creeper.harbor.core.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.SeasonId;

/**
 * Carries completed instance activities through the player's synced PDC (proposed). Main-thread
 * only. Each receiver has its own queue. The lobby leaves both untouched. Only identifiers cross
 * the handoff, never items, gold or reward commands.
 */
public enum InstanceProgress {
    OBJECTIVES("instance_objectives", "Harbor-Quest"),
    COLLECTION("instance_collection", "Harbor-Collection");

    private final String key;
    private final String receiver;

    InstanceProgress(String key, String receiver) {
        this.key = key;
        this.receiver = receiver;
    }

    private NamespacedKey key() {
        return Objects.requireNonNull(NamespacedKey.fromString("harbor:" + key));
    }

    static boolean forward(ServerRole role, java.util.function.BooleanSupplier local) {
        return role == ServerRole.INSTANCE && !local.getAsBoolean();
    }

    Optional<HarborId> read(String entry, SeasonId season) {
        String prefix = season.value() + " ";
        if (!entry.startsWith(prefix)) return Optional.empty();
        return HarborId.tryParse(entry.substring(prefix.length()))
                .filter(
                        id ->
                                switch (this) {
                                    case OBJECTIVES ->
                                            id.hasPrefix("boss/") || id.hasPrefix("item/food/");
                                    case COLLECTION -> id.hasPrefix("fish/");
                                });
    }

    /** Append in action order so later steps of a sequence cannot run before earlier ones. */
    public void append(HarborApi api, Player player, HarborId id) {
        ServerRole role = api.infra().role();
        if (!forward(role, () -> Bukkit.getPluginManager().isPluginEnabled(receiver))) return;
        if (!player.isOnline() || api.players().frozen(player.getUniqueId())) return;
        var hp = api.players().get(player.getUniqueId()).orElse(null);
        if (hp == null) return;
        String entry = hp.season().value() + " " + id;
        if (read(entry, hp.season()).isEmpty()) return;
        var pdc = player.getPersistentDataContainer();
        var type = PersistentDataType.LIST.strings();
        var pending = new ArrayList<>(pdc.getOrDefault(key(), type, List.of()));
        pending.add(entry);
        pdc.set(key(), type, pending);
        api.players().saveSoon(hp.uuid());
    }

    /** Called after inventory sync and expiry of prior board cycles on the main server. */
    public void apply(HarborApi api, Player player, Consumer<HarborId> action) {
        if (api.infra().role() != ServerRole.MAIN || api.players().frozen(player.getUniqueId()))
            return;
        var pdc = player.getPersistentDataContainer();
        var type = PersistentDataType.LIST.strings();
        var pending = pdc.get(key(), type);
        if (pending == null) return;
        var hp = api.players().get(player.getUniqueId()).orElse(null);
        if (hp == null) return;
        replay(
                pending,
                hp.season(),
                action,
                remaining -> {
                    if (remaining.isEmpty()) pdc.remove(key());
                    else pdc.set(key(), type, remaining);
                    api.players().saveSoon(hp.uuid());
                });
    }

    void replay(
            List<String> pending,
            SeasonId season,
            Consumer<HarborId> action,
            Consumer<List<String>> save) {
        int completed = 0;
        try {
            for (String entry : pending) {
                read(entry, season).ifPresent(action);
                completed++;
            }
        } finally {
            save.accept(List.copyOf(pending.subList(completed, pending.size())));
        }
    }
}
