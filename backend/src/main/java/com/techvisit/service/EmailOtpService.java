package com.techvisit.service;

import com.techvisit.dto.auth.SendEmailOtpRequest;
import com.techvisit.dto.auth.SendEmailOtpResponse;
import com.techvisit.exception.BadRequestException;
import com.techvisit.exception.ConflictException;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.JwtService;
import com.techvisit.util.TrackingCodeUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Generates, emails via SMTP, and verifies signed single-use 6-digit email OTP challenges
 * before customer account registration completes.
 */
@Service
@RequiredArgsConstructor
public class EmailOtpService {

    private static final int OTP_EXPIRY_MINUTES = 10;

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final SmtpRegistrationMailSender mailSender;
    private final Clock clock;

    private final Map<String, Instant> consumedNonces = new ConcurrentHashMap<>();

    public SendEmailOtpResponse sendCustomerRegistrationOtp(SendEmailOtpRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("An account with this email address already exists.");
        }

        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(OTP_EXPIRY_MINUTES, ChronoUnit.MINUTES);
        String rawOtp = TrackingCodeUtils.generateQuoteApprovalOtp();
        String nonce = UUID.randomUUID().toString();
        String otpHash = TrackingCodeUtils.sha256Hex(otpMaterial(normalizedEmail, rawOtp, nonce));

        String signedToken = jwtService.generateEmailOtpToken(normalizedEmail, otpHash, nonce, now, expiresAt);
        mailSender.sendRegistrationOtp(normalizedEmail, request.fullName(), rawOtp, OTP_EXPIRY_MINUTES);

        return new SendEmailOtpResponse(normalizedEmail, signedToken, expiresAt);
    }

    public VerifiedOtpReceipt verifyRegistrationOtp(String normalizedEmail, String rawOtp, String otpToken) {
        if (otpToken == null || otpToken.isBlank()) {
            throw new BadRequestException(
                    "Click Send OTP to verify your email address before creating an account.",
                    Map.of("otpToken", "Email verification OTP must be requested first.")
            );
        }
        String cleanOtp = rawOtp == null ? "" : rawOtp.trim();
        if (!cleanOtp.matches("\\d{6}")) {
            throw new BadRequestException(
                    "Enter the 6-digit email verification OTP sent to your email address.",
                    Map.of("emailOtp", "Enter the 6-digit numeric email OTP.")
            );
        }

        Claims claims;
        try {
            claims = jwtService.parseEmailOtpClaims(otpToken.trim());
        } catch (JwtException | IllegalArgumentException ex) {
            throw new BadRequestException(
                    "Email verification OTP is invalid or expired. Request a new OTP.",
                    Map.of("emailOtp", "Invalid or expired email OTP.")
            );
        }

        String tokenEmail = claims.getSubject();
        String nonce = claims.get("nonce", String.class);
        String storedHash = claims.get("otpHash", String.class);
        if (tokenEmail == null
                || !tokenEmail.equals(normalizedEmail)
                || nonce == null
                || nonce.isBlank()
                || storedHash == null
                || storedHash.isBlank()) {
            throw new BadRequestException(
                    "Email OTP does not match this email address. Request a new OTP for your email.",
                    Map.of("emailOtp", "Email OTP does not match this email address.")
            );
        }

        purgeExpiredConsumedNonces();
        if (consumedNonces.containsKey(nonce)) {
            throw new BadRequestException(
                    "This email OTP was already used. Request a new OTP.",
                    Map.of("emailOtp", "Email OTP already used.")
            );
        }

        if (!TrackingCodeUtils.matches(otpMaterial(normalizedEmail, cleanOtp, nonce), storedHash)) {
            throw new BadRequestException(
                    "Incorrect email verification OTP. Please check your inbox and try again.",
                    Map.of("emailOtp", "Incorrect 6-digit email OTP.")
            );
        }

        Instant expiry = claims.getExpiration().toInstant();
        return () -> {
            purgeExpiredConsumedNonces();
            consumedNonces.put(nonce, expiry);
        };
    }

    private void purgeExpiredConsumedNonces() {
        Instant now = Instant.now(clock);
        consumedNonces.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
    }

    private String otpMaterial(String normalizedEmail, String cleanOtp, String nonce) {
        return normalizedEmail + ":" + cleanOtp + ":" + nonce;
    }

    @FunctionalInterface
    public interface VerifiedOtpReceipt {
        void markConsumed();
    }
}
