package com.techvisit.security;

import com.techvisit.config.TechVisitProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sliding-window in-memory rate limiter protecting public booking, tracking, and login endpoints.
 */
@Component
@RequiredArgsConstructor
public class RateLimitingFilter extends OncePerRequestFilter {

    private final TechVisitProperties properties;
    private final Clock clock;
    private final ApiSecurityErrorWriter errorWriter;

    private final Map<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!properties.getRateLimit().isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        RuleMatch match = resolveRule(request);
        if (match == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientKey = match.bucketName() + ":" + resolveClientKey(request);
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(1, ChronoUnit.MINUTES);

        Deque<Instant> timestamps = buckets.computeIfAbsent(clientKey, k -> new ArrayDeque<>());
        boolean allowed;
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= match.limitPerMinute()) {
                allowed = false;
            } else {
                timestamps.addLast(now);
                allowed = true;
            }
        }

        if (!allowed) {
            response.setHeader("Retry-After", "60");
            errorWriter.write(
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Please wait a minute and try again."
            );
            return;
        }

        filterChain.doFilter(request, response);
    }

    public void reset() {
        buckets.clear();
    }

    private RuleMatch resolveRule(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();

        if (HttpMethod.POST.matches(method)
                && ("/api/public/requests".equals(path) || "/api/customer/bookings".equals(path))) {
            return new RuleMatch("public-requests", properties.getRateLimit().getPublicRequestsPerMinute());
        }
        if (path.startsWith("/api/public/track/")
                && (HttpMethod.GET.matches(method) || HttpMethod.POST.matches(method))) {
            return new RuleMatch("public-track", properties.getRateLimit().getPublicTrackingPerMinute());
        }
        if (HttpMethod.POST.matches(method) && "/api/auth/login".equals(path)) {
            return new RuleMatch("auth-login", properties.getRateLimit().getAuthLoginPerMinute());
        }
        if (HttpMethod.POST.matches(method) && "/api/auth/refresh".equals(path)) {
            return new RuleMatch("auth-refresh", Math.max(60, properties.getRateLimit().getAuthLoginPerMinute() * 4));
        }
        if (HttpMethod.POST.matches(method)
                && ("/api/auth/register".equals(path) || "/api/auth/register/email-otp".equals(path))) {
            return new RuleMatch("auth-register", properties.getRateLimit().getAuthLoginPerMinute());
        }
        if (HttpMethod.POST.matches(method)
                && path.startsWith("/api/reviews/")
                && path.endsWith("/vote")) {
            return new RuleMatch("review-vote", properties.getRateLimit().getPublicTrackingPerMinute());
        }
        return null;
    }

    private String resolveClientKey(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        return (remoteAddr == null || remoteAddr.isBlank()) ? "unknown" : remoteAddr;
    }

    private record RuleMatch(String bucketName, int limitPerMinute) {
    }
}
