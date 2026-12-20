package com.techvisit.dto.auth;

import java.time.Instant;

public record SendEmailOtpResponse(
        String email,
        String otpToken,
        Instant expiresAt
) {
}
