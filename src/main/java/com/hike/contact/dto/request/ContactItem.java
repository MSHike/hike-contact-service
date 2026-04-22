package com.hike.contact.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ContactItem(
        @NotBlank String hashedPhone,
        @Size(max = 255) String name
) {}
