package ph.civiccare.application.ledger;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

/** The one place that defines how an entry's hash is computed (used both to write and to verify). */
final class HashChain {

    /** "Previous hash" of the very first entry. */
    static final String GENESIS = "0".repeat(64);

    private HashChain() {
    }

    static String hash(long seq, String prevHash, String operation, String payload, Instant createdAt) {
        String canonical = seq + "|" + prevHash + "|" + operation + "|" + payload + "|" + createdAt;
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
