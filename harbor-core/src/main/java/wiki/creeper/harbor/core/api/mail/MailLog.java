package wiki.creeper.harbor.core.api.mail;

import java.util.UUID;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.PlayerLogService;

/** Mailbox entries in the player activity log (mail.received / mail.claimed, proposed). */
final class MailLog {

    private MailLog() {}

    /** After a new mailbox row (any thread; item bytes are decoded only for the text). */
    static void received(
            UUID player,
            String kind,
            byte @Nullable [] data,
            long gold,
            String source,
            @Nullable String refId,
            boolean held) {
        PlayerLogService log = log();
        if (PlayerLogService.NOOP.equals(log)) {
            return;
        }
        String what = kind.equals("gold") ? "gold=" + gold : item(log, data);
        log.record(
                player,
                "mail",
                "mail.received",
                what
                        + " source="
                        + source
                        + (refId == null ? "" : " ref=" + refId)
                        + (held ? " held" : ""));
    }

    /** After a claim committed (main thread). */
    static void claimed(UUID player, MailManager.Mail mail, @Nullable ItemStack item) {
        PlayerLogService log = log();
        String what =
                mail.kind().equals("gold")
                        ? "gold=" + mail.gold()
                        : item == null ? "item=?" : "item=" + log.describe(item);
        log.record(
                player,
                "mail",
                "mail.claimed",
                "#" + mail.id() + " " + what + " source=" + mail.source());
    }

    private static String item(PlayerLogService log, byte @Nullable [] data) {
        if (data == null) {
            return "item=?";
        }
        try {
            return "item=" + log.describe(ItemStack.deserializeBytes(data));
        } catch (RuntimeException e) {
            return "item=?";
        }
    }

    private static PlayerLogService log() {
        try {
            return Harbor.api().playerLog();
        } catch (RuntimeException e) {
            return PlayerLogService.NOOP;
        }
    }
}
