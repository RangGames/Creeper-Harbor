package wiki.creeper.harbor.npc.affinity;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.FlagService;

/**
 * Permanent discoveries are scoped to one player, resident and item type, never a reaction tier.
 */
final class ResidentMemory {
    private final FlagService flags;
    private final Logger log;

    ResidentMemory(FlagService flags, Logger log) {
        this.flags = flags;
        this.log = log;
    }

    boolean knows(UUID player, NpcId npc, HarborId item) {
        return flags.hasPlayer(player, giftKey(npc, item));
    }

    void discover(UUID player, NpcId npc, HarborId item) {
        remember(player, giftKey(npc, item), "1");
    }

    Optional<String> choice(UUID player, NpcId npc, int story) {
        return flags.playerValue(player, storyKey(npc, story));
    }

    void answer(UUID player, NpcId npc, int story, String reply) {
        remember(player, storyKey(npc, story), reply);
    }

    private void remember(UUID player, String key, String value) {
        if (flags.hasPlayer(player, key)) return;
        // FlagService updates the cache on the main thread and holds transfers until the write
        // commits.
        var _ =
                flags.setPlayer(player, FlagService.Scope.PERM, key, value)
                        .exceptionally(
                                error -> {
                                    log.error("Failed to remember {} for {}", key, player, error);
                                    return null;
                                });
    }

    static String giftKey(NpcId npc, HarborId item) {
        return key("npc_gift", npc, item.namespace(), item.path());
    }

    static String storyKey(NpcId npc, int story) {
        return key("npc_story", npc, HarborId.DEFAULT_NAMESPACE, Integer.toString(story));
    }

    private static String key(String prefix, NpcId npc, String namespace, String subject) {
        String resident = npc.id().path().substring(NpcId.PREFIX.length());
        String raw = prefix + "/" + resident + "/" + subject;
        if (raw.length() <= 96
                && !resident.contains("/")
                && HarborId.DEFAULT_NAMESPACE.equals(npc.id().namespace())
                && HarborId.DEFAULT_NAMESPACE.equals(namespace)) return raw;
        String source = npc.id() + "|" + namespace + ":" + subject;
        return prefix
                + "_id/"
                + UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8))
                        .toString()
                        .replace("-", "");
    }
}
