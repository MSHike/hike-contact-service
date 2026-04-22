package com.hike.contact.dto.response;

/**
 * A single row in the authenticated user's contact list.
 * Exposes the contact's user ID, the name the caller has stored, and a
 * snapshot of relevant relationship flags derived from {@code contacts.properties}.
 */
public record ContactEntry(
        Long userId,
        String name,
        boolean favourite,
        boolean muted,
        boolean blocked
) {}
