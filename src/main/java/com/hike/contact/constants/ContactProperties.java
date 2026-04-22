package com.hike.contact.constants;

/**
 * Bitmask constants for the {@code contacts.properties} column.
 * Each flag occupies a single bit position, allowing multiple flags to be stored
 * in a single INT UNSIGNED column and tested with bitwise operations.
 */
public final class ContactProperties {

    private ContactProperties() {}

    public static final int IS_FORWARD          = 1 << 0;   // 1
    public static final int IS_CHAT_USER        = 1 << 1;   // 2
    public static final int IS_SYNCED           = 1 << 2;   // 4
    public static final int IS_MUTED            = 1 << 3;   // 8
    public static final int IS_BLOCKED          = 1 << 4;   // 16
    public static final int IS_ADMIN_BLOCKED    = 1 << 5;   // 32
    public static final int IS_FAVOURITE        = 1 << 6;   // 64
    public static final int IS_ARCHIVED         = 1 << 7;   // 128
    public static final int SEEN_RECEIPT        = 1 << 8;   // 256
    public static final int HIDE_PROFILE        = 1 << 9;   // 512
    public static final int IS_DELETED          = 1 << 10;  // 1024
    public static final int NOTIFICATION_MUTED  = 1 << 11;  // 2048
    public static final int IS_VERIFIED         = 1 << 12;  // 4096
    public static final int PIN_TO_TOP          = 1 << 13;  // 8192
    public static final int IS_ENTERPRISE       = 1 << 31;

    /** Forward entry: FORWARD | CHAT_USER | SYNCED = 7 */
    public static final int FORWARD_MATCHED = IS_FORWARD | IS_CHAT_USER | IS_SYNCED;

    /** Backward entry: CHAT_USER = 2 */
    public static final int BACKWARD_MATCHED = IS_CHAT_USER;

    public static boolean has(int p, int bit) {
        return (p & bit) != 0;
    }

    public static int set(int p, int bit) {
        return p | bit;
    }

    public static int clear(int p, int bit) {
        return p & ~bit;
    }

    public static boolean hasAny(int p, int mask) {
        return (p & mask) != 0;
    }

    public static boolean hasNone(int p, int... bits) {
        for (int b : bits) {
            if (has(p, b)) return false;
        }
        return true;
    }
}
