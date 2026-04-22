package com.hike.contact.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ResolveRequest(
        @NotEmpty @Size(max = 5000) List<@NotBlank String> hashedPhones
) {}
