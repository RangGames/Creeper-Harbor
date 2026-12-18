package wiki.creeper.harbor.collection.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Preserve all legacy keys accepted by the ledger. Only overflow keys need a digest. */
final class CollectionRewardRef {
    private CollectionRewardRef() {}

    static String fit(String raw) {
        if (raw.length() <= 64) return raw;
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(raw.getBytes(StandardCharsets.UTF_8));
            return raw.substring(0, 7) + "h:" + HexFormat.of().formatHex(digest, 0, 27);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
