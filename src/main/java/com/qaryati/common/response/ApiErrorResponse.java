package com.qaryati.common.response;

import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.modulith.NamedInterface;

@NamedInterface("errors")
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path
) {
    public static ApiErrorResponse of(HttpStatus status, String message, String path) {
        return new ApiErrorResponse(Instant.now(), status.value(), status.getReasonPhrase(), message, path);
    }
}
