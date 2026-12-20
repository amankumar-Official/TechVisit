package com.techvisit.security;

import com.techvisit.config.TechVisitProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.MacAlgorithm;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies HMAC-signed JWT access tokens using JJWT 0.12.7.
 */
@Service
public class JwtService {

    private static final String EMAIL_OTP_PURPOSE = "EMAIL_OTP";

    private final TechVisitProperties properties;
    private final Clock clock;
    private final SecretKey signingKey;
    private final MacAlgorithm expectedAlgorithm;

    public JwtService(TechVisitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(properties.getJwt().getSecret().trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("techvisit.jwt.secret must be a valid Base64-encoded key.", ex);
        }
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "techvisit.jwt.secret must decode to at least 32 bytes (256 bits) for HMAC-SHA signing.");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.expectedAlgorithm = keyBytes.length >= 64 ? Jwts.SIG.HS512 : Jwts.SIG.HS256;
    }

    public String generateToken(TechVisitUserPrincipal principal) {
        Instant now = Instant.now(clock);
        Instant expiry = now.plus(properties.getJwt().getExpirationMinutes(), ChronoUnit.MINUTES);
        return Jwts.builder()
                .issuer(properties.getJwt().getIssuer())
                .subject(principal.getEmail())
                .claim("uid", principal.getId())
                .claim("role", principal.getRole().name())
                .claim("name", principal.getFullName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(signingKey, expectedAlgorithm)
                .compact();
    }

    public String generateEmailOtpToken(
            String normalizedEmail,
            String otpHash,
            String nonce,
            Instant now,
            Instant expiresAt
    ) {
        return Jwts.builder()
                .issuer(properties.getJwt().getIssuer())
                .subject(normalizedEmail)
                .claim("purpose", EMAIL_OTP_PURPOSE)
                .claim("otpHash", otpHash)
                .claim("nonce", nonce)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey, expectedAlgorithm)
                .compact();
    }

    public Claims parseAndValidate(String token) {
        Claims claims = parseSignedClaims(token);
        if (claims.get("purpose") != null) {
            throw new JwtException("Token purpose is not valid for API authentication.");
        }
        return claims;
    }

    public Claims parseEmailOtpClaims(String token) {
        Claims claims = parseSignedClaims(token);
        if (!EMAIL_OTP_PURPOSE.equals(claims.get("purpose", String.class))) {
            throw new JwtException("Invalid email OTP verification token.");
        }
        return claims;
    }

    private Claims parseSignedClaims(String token) {
        Jws<Claims> jws = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(properties.getJwt().getIssuer())
                .clock(() -> Date.from(Instant.now(clock)))
                .build()
                .parseSignedClaims(token);
        String actualAlg = jws.getHeader().getAlgorithm();
        if (!expectedAlgorithm.getId().equals(actualAlg)) {
            throw new JwtException("Unexpected JWT signing algorithm: " + actualAlg);
        }
        return jws.getPayload();
    }
}
