package com.hike.contact.dto.response;

import java.util.List;

public record ContactUpdateResponse(
        List<ContactChange> added,
        List<ContactChange> removed,
        String syncToken
) {}
