package com.hike.contact.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record SyncContactsRequest(
        @NotEmpty @Size(max = 5000) List<@Valid ContactItem> contacts,
        String syncToken
) {}
