package com.hike.contact.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.FORBIDDEN)
public class TenantInactiveException extends RuntimeException {

    public TenantInactiveException(String message) {
        super(message);
    }

    public TenantInactiveException(String message, Throwable cause) {
        super(message, cause);
    }
}
