package com.hike.contact.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class SyncTokenUtilTest {

    @Test
    void encodeThenDecodeShouldReturnSameInstantToMillisecondPrecision() {
        Instant original = Instant.now();
        String token = SyncTokenUtil.encode(original);
        Instant decoded = SyncTokenUtil.decode(token);

        assertEquals(original.toEpochMilli(), decoded.toEpochMilli(),
                "Decoded instant should match original to millisecond precision");
    }

    @Test
    void encodeThenDecodeShouldWorkWithEpochZero() {
        Instant epoch = Instant.EPOCH;
        String token = SyncTokenUtil.encode(epoch);
        Instant decoded = SyncTokenUtil.decode(token);
        assertEquals(0L, decoded.toEpochMilli());
    }

    @Test
    void encodeThenDecodeShouldWorkWithSpecificTimestamp() {
        Instant specific = Instant.ofEpochMilli(1700000000000L);
        String token = SyncTokenUtil.encode(specific);
        Instant decoded = SyncTokenUtil.decode(token);
        assertEquals(specific.toEpochMilli(), decoded.toEpochMilli());
    }

    @Test
    void decodeShouldThrowForGarbageInput() {
        assertThrows(IllegalArgumentException.class, () -> SyncTokenUtil.decode("not-a-valid-token!!!"));
    }

    @Test
    void decodeShouldThrowForEmptyString() {
        assertThrows(IllegalArgumentException.class, () -> SyncTokenUtil.decode(""));
    }

    @Test
    void decodeShouldThrowForBlankString() {
        assertThrows(IllegalArgumentException.class, () -> SyncTokenUtil.decode("   "));
    }

    @Test
    void decodeShouldThrowForNull() {
        assertThrows(IllegalArgumentException.class, () -> SyncTokenUtil.decode(null));
    }

    @Test
    void encodeShouldThrowForNull() {
        assertThrows(IllegalArgumentException.class, () -> SyncTokenUtil.encode(null));
    }

    @Test
    void nowShouldReturnDecodableToken() {
        String token = SyncTokenUtil.now();
        assertNotNull(token);
        assertFalse(token.isBlank());

        Instant decoded = SyncTokenUtil.decode(token);
        assertNotNull(decoded);

        // Should be within a few seconds of now
        long diffMs = Math.abs(Instant.now().toEpochMilli() - decoded.toEpochMilli());
        assertTrue(diffMs < 5000, "now() token should decode to a recent timestamp");
    }
}
