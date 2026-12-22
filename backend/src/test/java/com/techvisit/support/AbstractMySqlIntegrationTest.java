package com.techvisit.support;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base class for local MySQL integration tests running against {@code techvisit_test_db}.
 * Generates a fresh ephemeral HMAC key per test JVM so no JWT secret is committed in config files.
 */
@ActiveProfiles("test")
@Import(MutableTestClock.Config.class)
public abstract class AbstractMySqlIntegrationTest {

    private static final String EPHEMERAL_TEST_JWT_SECRET = generateEphemeralJwtSecret();

    private static String generateEphemeralJwtSecret() {
        byte[] bytes = new byte[64];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @DynamicPropertySource
    static void registerDynamicTestProperties(DynamicPropertyRegistry registry) {
        registry.add("techvisit.jwt.secret", () -> EPHEMERAL_TEST_JWT_SECRET);
    }
}
