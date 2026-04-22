package com.hike.contact.dto.response;

import java.time.Instant;

/**
 * A single "someone added me" entry returned by {@code GET /v1/contacts/reverse}.
 *
 * @param userId         the user who added the caller
 * @param mutual         true if the caller has also added this user (forward contact exists both ways)
 * @param addedAt        when the reverse relationship was first recorded (from updated_at)
 */
public record ReverseContact(
        Long userId,
        boolean mutual,
        Instant addedAt
) {}
