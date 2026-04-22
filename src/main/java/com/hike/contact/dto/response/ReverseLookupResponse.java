package com.hike.contact.dto.response;

import java.util.List;

/**
 * Paginated response for {@code GET /v1/contacts/reverse} — "who has added me".
 */
public record ReverseLookupResponse(
        List<ReverseContact> contacts,
        int page,
        int size,
        long total
) {}
