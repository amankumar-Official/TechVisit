package com.techvisit.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Thread-safe mutable {@link Clock} bean for integration tests exercising time-based
 * expiration, departure lead-time gates, and token expiration without modifying production defaults.
 */
public final class MutableTestClock extends Clock {

    private final AtomicReference<Clock> delegate = new AtomicReference<>(Clock.systemUTC());

    public void setInstant(Instant instant) {
        delegate.set(Clock.fixed(instant, ZoneOffset.UTC));
    }

    public void reset() {
        delegate.set(Clock.systemUTC());
    }

    @Override
    public ZoneId getZone() {
        return delegate.get().getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return delegate.get().withZone(zone);
    }

    @Override
    public Instant instant() {
        return delegate.get().instant();
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Config {

        @Bean
        @Primary
        public MutableTestClock mutableTestClock() {
            return new MutableTestClock();
        }
    }
}
