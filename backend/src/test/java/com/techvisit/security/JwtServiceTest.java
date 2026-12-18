package com.techvisit.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    @Test
    void generatesValidJwtAndRespectsConfiguredExpirationClock() {
        TechVisitProperties props = new TechVisitProperties();
        props.getJwt().setSecret(Base64.getEncoder().encodeToString(
                "TechVisit-Unit-Test-Secret-Key-At-Least-64-Bytes-Long-1234567890!".getBytes()));
        props.getJwt().setIssuer("techvisit-unit");
        props.getJwt().setExpirationMinutes(60);

        Instant issuedAt = Instant.parse("2026-12-14T10:00:00Z");
        JwtService issuer = new JwtService(props, Clock.fixed(issuedAt, ZoneOffset.UTC));

        User user = new User();
        user.setId(42L);
        user.setEmail("rohan@techvisit.local");
        user.setFullName("Rohan Verma");
        user.setPassword("hashed");
        user.setRole(Role.TECHNICIAN);
        user.setActive(true);

        String token = issuer.generateToken(new TechVisitUserPrincipal(user));
        Claims claims = issuer.parseAndValidate(token);

        assertThat(claims.getSubject()).isEqualTo("rohan@techvisit.local");
        assertThat(claims.get("uid", Long.class)).isEqualTo(42L);
        assertThat(claims.get("role", String.class)).isEqualTo("TECHNICIAN");

        JwtService expiredClockReader = new JwtService(
                props,
                Clock.fixed(issuedAt.plus(61, ChronoUnit.MINUTES), ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> expiredClockReader.parseAndValidate(token))
                .isInstanceOf(ExpiredJwtException.class);

        byte[] keyBytes = Decoders.BASE64.decode(props.getJwt().getSecret());
        String downgradedAlgToken = Jwts.builder()
                .issuer("techvisit-unit")
                .subject("rohan@techvisit.local")
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plus(10, ChronoUnit.MINUTES)))
                .signWith(Keys.hmacShaKeyFor(keyBytes), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> issuer.parseAndValidate(downgradedAlgToken))
                .isInstanceOf(JwtException.class);
    }
}
