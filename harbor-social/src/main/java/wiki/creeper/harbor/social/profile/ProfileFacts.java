package wiki.creeper.harbor.social.profile;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;

/**
 * Figures of other modules shown on the profile (job, collection, title). Only the server a player
 * is on knows them, so that server saves them (join, every few minutes, quit) and any server shows
 * the saved copy. A server without a module leaves its keys as they were (the lobby has no
 * Collection, so it never blanks the collection percent).
 */
public final class ProfileFacts {

    private final HarborApi api;
    private final ProfileStore store;

    public ProfileFacts(HarborApi api, ProfileStore store) {
        this.api = api;
        this.store = store;
    }

    private static boolean on(String plugin) {
        return Bukkit.getPluginManager().isPluginEnabled(plugin);
    }

    /** Facts of an online player. Main thread. */
    public Map<String, String> collect(UUID player) {
        Map<String, String> out = new LinkedHashMap<>();
        api.players()
                .get(player)
                .ifPresent(
                        hp -> hp.get(wiki.creeper.harbor.social.gather.Activity.DATA).facts(out));
        try {
            if (on("Harbor-Jobs")) {
                JobFacts.put(api, player, out);
            }
            if (on("Harbor-Collection")) {
                CollectionFacts.put(api, player, out);
            }
            if (on("Harbor-Season")) {
                TitleFacts.put(api, player, out);
            }
        } catch (RuntimeException e) {
            // A module that is not ready (player still loading) skips this round
        }
        return out;
    }

    /** Saves the facts of an online player. Main thread (the write is async). */
    public void save(Player player) {
        var _ = store.mergeFacts(player.getUniqueId(), collect(player.getUniqueId()));
    }
}
