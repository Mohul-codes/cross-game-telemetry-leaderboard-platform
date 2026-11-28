package com.telemetry.events;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.UUID;

/**
 * Generates deterministic RFC 4122 version 5 (SHA-1 name-based) UUIDs derived from matchId.
 * Republishing the same match always produces the exact same {@code eventId}, enabling
 * application-level consumer idempotency across at-least-once outbox redeliveries.
 */
public final class EventIdGenerator {

    /** Fixed namespace UUID for match.completed.v1 events. */
    private static final UUID MATCH_COMPLETED_NAMESPACE =
            UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");

    private EventIdGenerator() {
    }

    public static UUID forMatchCompleted(UUID matchId) {
        Objects.requireNonNull(matchId, "matchId must not be null");
        return uuidV5(MATCH_COMPLETED_NAMESPACE, "match.completed.v1:" + matchId);
    }

    private static UUID uuidV5(UUID namespace, String name) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            ByteBuffer nsBytes = ByteBuffer.allocate(16);
            nsBytes.putLong(namespace.getMostSignificantBits());
            nsBytes.putLong(namespace.getLeastSignificantBits());
            sha1.update(nsBytes.array());
            sha1.update(name.getBytes(StandardCharsets.UTF_8));
            byte[] hash = sha1.digest();

            // Set version to 5 (0101)
            hash[6] = (byte) ((hash[6] & 0x0F) | 0x50);
            // Set variant to RFC 4122 (10xx)
            hash[8] = (byte) ((hash[8] & 0x3F) | 0x80);

            ByteBuffer result = ByteBuffer.wrap(hash, 0, 16);
            return new UUID(result.getLong(), result.getLong());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 algorithm unavailable", ex);
        }
    }
}
