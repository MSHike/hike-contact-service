package com.hike.contact.dto.response;

import java.util.List;

public record SyncContactsResponse(
        List<MatchedContact> matched,
        int unmatchedCount,
        String syncToken
) {}
