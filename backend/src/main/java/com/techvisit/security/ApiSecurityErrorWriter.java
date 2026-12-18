package com.techvisit.security;

import com.techvisit.exception.ApiErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Serializes {@link ApiErrorResponse} payloads directly inside Servlet filters and security handlers.
 */
@Component
@RequiredArgsConstructor
public class ApiSecurityErrorWriter {

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public void write(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        ApiErrorResponse payload = ApiErrorResponse.of(
                Instant.now(clock),
                status.value(),
                status.getReasonPhrase(),
                message
        );
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(payload));
    }
}
