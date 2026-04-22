package com.hike.contact.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for POST /v1/contacts — add a single contact.
 * Mirrors a single {@link ContactItem} from the bulk sync payload.
 */
public record AddContactRequest(
        @NotBlank String hashedPhone,
        @Size(max = 255) String name
) {}
