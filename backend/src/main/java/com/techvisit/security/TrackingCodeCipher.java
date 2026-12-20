package com.techvisit.security;

import com.techvisit.config.TechVisitProperties;
import io.jsonwebtoken.io.Decoders;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Encrypts generated private tracking codes with AES-256-GCM so only the authenticated
 * booking owner can retrieve their code from My Requests without storing plaintext secrets.
 */
@Component
public class TrackingCodeCipher {

    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final SecretKey key;

    public TrackingCodeCipher(TechVisitProperties properties) {
        byte[] jwtSecretBytes;
        try {
            jwtSecretBytes = Decoders.BASE64.decode(properties.getJwt().getSecret().trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("techvisit.jwt.secret must be valid Base64.", ex);
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(jwtSecretBytes);
            this.key = new SecretKeySpec(digest, "AES");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable.", ex);
        }
    }

    public String encrypt(String rawTrackingCode) {
        if (rawTrackingCode == null || rawTrackingCode.isBlank()) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(rawTrackingCode.trim().getBytes(StandardCharsets.UTF_8));
            ByteBuffer combined = ByteBuffer.allocate(iv.length + encrypted.length);
            combined.put(iv);
            combined.put(encrypted);
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined.array());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Could not encrypt tracking code.", ex);
        }
    }

    public String decrypt(String encryptedPayload) {
        if (encryptedPayload == null || !encryptedPayload.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] combined = Base64.getUrlDecoder().decode(encryptedPayload.substring(PREFIX.length()));
            if (combined.length <= IV_BYTES) {
                return null;
            }
            byte[] iv = new byte[IV_BYTES];
            byte[] ciphertext = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            System.arraycopy(combined, IV_BYTES, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return null;
        }
    }
}
