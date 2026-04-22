package com.hike.contact.dto.response;

import java.time.Instant;

public record ApiError(int status, String error, String message, Instant timestamp) {}
