package com.hike.contact.util;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

/**
 * Encodes and decodes sync tokens used for incremental contact updates.
 * A sync token is a base64-encoded representation of a timestamp in epoch milliseconds.
 */
public final class SyncTokenUtil {

    private SyncTokenUtil() {}

    /**
     * Encodes an {@link Instant} into a base64 sync token.
     *
     * @param timestamp the point in time to encode
     * @return base64-encoded string of the epoch millis
     */
    public static String encode(Instant timestamp) {
        if (timestamp == null) {
            throw new IllegalArgumentException("Timestamp must not be null");
        }
        String millis = String.valueOf(timestamp.toEpochMilli());
        return Base64.getEncoder().encodeToString(millis.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodes a base64 sync token back to an {@link Instant}.
     *
     * @param syncToken the base64-encoded token
     * @return the decoded Instant
     * @throws IllegalArgumentException if the token is null, empty, or not a valid encoded timestamp
     */
    public static Instant decode(String syncToken) {
        if (syncToken == null || syncToken.isBlank()) {
            throw new IllegalArgumentException("Sync token must not be null or blank");
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(syncToken);
            long millis = Long.parseLong(new String(decoded, StandardCharsets.UTF_8));
            return Instant.ofEpochMilli(millis);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid sync token: " + syncToken, e);
        }
    }

    /**
     * Creates a sync token representing the current instant.
     *
     * @return base64-encoded string of the current epoch millis
     */
    public static String now() {
        return encode(Instant.now());
    }
}
