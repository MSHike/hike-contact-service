package com.hike.contact.constants;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContactPropertiesTest {

    @Test
    void forwardMatchedShouldEqualSeven() {
        assertEquals(7, ContactProperties.FORWARD_MATCHED,
                "FORWARD_MATCHED should be IS_FORWARD | IS_CHAT_USER | IS_SYNCED = 7");
    }

    @Test
    void backwardMatchedShouldEqualTwo() {
        assertEquals(2, ContactProperties.BACKWARD_MATCHED,
                "BACKWARD_MATCHED should be IS_CHAT_USER = 2");
    }

    @Test
    void hasShouldReturnTrueWhenBitIsSet() {
        int props = ContactProperties.IS_FORWARD | ContactProperties.IS_CHAT_USER;
        assertTrue(ContactProperties.has(props, ContactProperties.IS_FORWARD));
        assertTrue(ContactProperties.has(props, ContactProperties.IS_CHAT_USER));
    }

    @Test
    void hasShouldReturnFalseWhenBitIsNotSet() {
        int props = ContactProperties.IS_FORWARD;
        assertFalse(ContactProperties.has(props, ContactProperties.IS_CHAT_USER));
        assertFalse(ContactProperties.has(props, ContactProperties.IS_DELETED));
    }

    @Test
    void hasShouldHandleZeroProperties() {
        assertFalse(ContactProperties.has(0, ContactProperties.IS_FORWARD));
        assertFalse(ContactProperties.has(0, ContactProperties.IS_DELETED));
    }

    @Test
    void setShouldAddBit() {
        int props = 0;
        props = ContactProperties.set(props, ContactProperties.IS_FORWARD);
        assertTrue(ContactProperties.has(props, ContactProperties.IS_FORWARD));

        props = ContactProperties.set(props, ContactProperties.IS_CHAT_USER);
        assertTrue(ContactProperties.has(props, ContactProperties.IS_FORWARD));
        assertTrue(ContactProperties.has(props, ContactProperties.IS_CHAT_USER));
    }

    @Test
    void setShouldBeIdempotent() {
        int props = ContactProperties.IS_FORWARD;
        int result = ContactProperties.set(props, ContactProperties.IS_FORWARD);
        assertEquals(props, result, "Setting an already-set bit should not change the value");
    }

    @Test
    void clearShouldRemoveBit() {
        int props = ContactProperties.IS_FORWARD | ContactProperties.IS_CHAT_USER;
        props = ContactProperties.clear(props, ContactProperties.IS_FORWARD);
        assertFalse(ContactProperties.has(props, ContactProperties.IS_FORWARD));
        assertTrue(ContactProperties.has(props, ContactProperties.IS_CHAT_USER));
    }

    @Test
    void clearShouldBeIdempotentOnUnsetBit() {
        int props = ContactProperties.IS_CHAT_USER;
        int result = ContactProperties.clear(props, ContactProperties.IS_FORWARD);
        assertEquals(props, result, "Clearing an already-unset bit should not change the value");
    }

    @Test
    void hasNoneShouldReturnTrueWhenNoBitsAreSet() {
        int props = ContactProperties.IS_FORWARD;
        assertTrue(ContactProperties.hasNone(props,
                ContactProperties.IS_CHAT_USER,
                ContactProperties.IS_DELETED,
                ContactProperties.IS_BLOCKED));
    }

    @Test
    void hasNoneShouldReturnFalseWhenAnyBitIsSet() {
        int props = ContactProperties.IS_FORWARD | ContactProperties.IS_BLOCKED;
        assertFalse(ContactProperties.hasNone(props,
                ContactProperties.IS_CHAT_USER,
                ContactProperties.IS_BLOCKED));
    }

    @Test
    void hasNoneShouldReturnTrueForZeroProperties() {
        assertTrue(ContactProperties.hasNone(0,
                ContactProperties.IS_FORWARD,
                ContactProperties.IS_CHAT_USER));
    }

    @Test
    void hasAnyShouldReturnTrueWhenAnyBitMatches() {
        int props = ContactProperties.IS_FORWARD | ContactProperties.IS_DELETED;
        int mask = ContactProperties.IS_DELETED | ContactProperties.IS_BLOCKED;
        assertTrue(ContactProperties.hasAny(props, mask));
    }

    @Test
    void hasAnyShouldReturnFalseWhenNoBitsMatch() {
        int props = ContactProperties.IS_FORWARD;
        int mask = ContactProperties.IS_DELETED | ContactProperties.IS_BLOCKED;
        assertFalse(ContactProperties.hasAny(props, mask));
    }

    @Test
    void isDeletedBitShouldBe1024() {
        assertEquals(1024, ContactProperties.IS_DELETED);
    }

    @Test
    void bitPositionsShouldNotOverlap() {
        int[] allBits = {
                ContactProperties.IS_FORWARD,
                ContactProperties.IS_CHAT_USER,
                ContactProperties.IS_SYNCED,
                ContactProperties.IS_MUTED,
                ContactProperties.IS_BLOCKED,
                ContactProperties.IS_ADMIN_BLOCKED,
                ContactProperties.IS_FAVOURITE,
                ContactProperties.IS_ARCHIVED,
                ContactProperties.SEEN_RECEIPT,
                ContactProperties.HIDE_PROFILE,
                ContactProperties.IS_DELETED,
                ContactProperties.NOTIFICATION_MUTED,
                ContactProperties.IS_VERIFIED,
                ContactProperties.PIN_TO_TOP,
                ContactProperties.IS_ENTERPRISE
        };

        // Verify each bit is a power of 2 (single bit set)
        for (int bit : allBits) {
            assertEquals(1, Integer.bitCount(bit),
                    "Each property constant must be a single bit, but got: " + Integer.toBinaryString(bit));
        }

        // Verify no two bits are the same
        int combined = 0;
        for (int bit : allBits) {
            assertEquals(0, combined & bit,
                    "Bit overlap detected for: " + Integer.toBinaryString(bit));
            combined |= bit;
        }
    }
}
