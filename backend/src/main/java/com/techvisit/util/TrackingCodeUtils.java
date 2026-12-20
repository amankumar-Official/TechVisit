package com.techvisit.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generates 128-bit {@link SecureRandom} guest tracking codes and verifies them
 * via SHA-256 hashes and constant-time equality.
 */
public final class TrackingCodeUtils {

    private static final int ENTROPY_BYTES = 16; // 128 bits
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX_FORMAT = HexFormat.of();
    private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private TrackingCodeUtils() {
    }

    public static String generateTrackingCode() {
        byte[] randomBytes = new byte[ENTROPY_BYTES];
        SECURE_RANDOM.nextBytes(randomBytes);
        return "TV-" + TOKEN_ENCODER.encodeToString(randomBytes);
    }

    /** Generates a 6-digit numeric OTP for customer quote approval verification. */
    public static String generateQuoteApprovalOtp() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    public static String sha256Hex(String rawTrackingCode) {
        if (rawTrackingCode == null) {
            return "";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawTrackingCode.trim().getBytes(StandardCharsets.UTF_8));
            return HEX_FORMAT.formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    public static boolean matches(String rawTrackingCode, String storedHashHex) {
        if (rawTrackingCode == null || rawTrackingCode.isBlank()
                || storedHashHex == null || storedHashHex.isBlank()) {
            return false;
        }
        byte[] expected = storedHashHex.getBytes(StandardCharsets.UTF_8);
        byte[] actual = sha256Hex(rawTrackingCode).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, actual);
    }
}
