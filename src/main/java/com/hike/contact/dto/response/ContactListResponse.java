package com.hike.contact.dto.response;

import java.util.List;

/**
 * Paginated contact list response for {@code GET /v1/contacts}.
 *
 * @param contacts   page of contacts (only forward, non-deleted)
 * @param page       zero-based page index echoed from the request
 * @param size       page size echoed from the request
 * @param total      total count across all pages (use to compute hasMore)
 * @param syncToken  opaque token — pass this to {@code GET /v1/contacts/updates?since=} next time
 */
public record ContactListResponse(
        List<ContactEntry> contacts,
        int page,
        int size,
        long total,
        String syncToken
) {}
