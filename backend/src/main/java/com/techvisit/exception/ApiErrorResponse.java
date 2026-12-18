package com.techvisit.exception;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Standardized error payload returned for all validation, security, conflict,
 * rate-limit, and server errors.
 */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        Map<String, String> fieldErrors
) {
    public ApiErrorResponse {
        fieldErrors = fieldErrors == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(fieldErrors));
    }

    public static ApiErrorResponse of(Instant timestamp, int status, String error, String message) {
        return new ApiErrorResponse(timestamp, status, error, message, Collections.emptyMap());
    }

    public static ApiErrorResponse of(
            Instant timestamp,
            int status,
            String error,
            String message,
            Map<String, String> fieldErrors
    ) {
        return new ApiErrorResponse(timestamp, status, error, message, fieldErrors);
    }
}
