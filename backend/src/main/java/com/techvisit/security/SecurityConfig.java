package com.techvisit.security;

import com.techvisit.config.TechVisitProperties;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final TechVisitProperties properties;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final RateLimitingFilter rateLimitingFilter;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;

    @Bean
    public CookieCsrfTokenRepository csrfTokenRepository() {
        CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
        Duration xsrfMaxAge = Duration.ofDays(Math.max(1L, properties.getAuth().getRefreshExpirationDays()));
        repo.setCookieCustomizer(cookie -> {
            // Preserve Max-Age=0 when clearing the cookie on logout (saveToken(null, ...)).
            if (!cookie.build().getMaxAge().isZero()) {
                cookie.maxAge(xsrfMaxAge);
            }
            cookie.path("/")
                    .secure(properties.getAuth().isRefreshCookieSecure())
                    .sameSite(properties.getAuth().getRefreshCookieSameSite());
        });
        return repo;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CookieCsrfTokenRepository csrfTokenRepository
    ) throws Exception {
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(csrfHandler)
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        .requireCsrfProtectionMatcher(refreshCookieCsrfMatcher())
                )
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/public/slots").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/public/reviews").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/reviews").authenticated();
                    auth.requestMatchers(HttpMethod.POST, "/api/reviews/*/vote").authenticated();
                    auth.requestMatchers(HttpMethod.GET, "/api/repair-photos/*/*").hasAnyRole("ADMIN", "TECHNICIAN", "CUSTOMER");
                    auth.requestMatchers(HttpMethod.GET, "/api/public/track/*").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/public/track/*/cancel").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/refresh").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/logout").permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated();
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/register/email-otp").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/auth/register").permitAll();

                    // Customer-only booking & self-service endpoints
                    auth.requestMatchers(HttpMethod.POST, "/api/public/requests").hasRole("CUSTOMER");
                    auth.requestMatchers("/api/customer/**").hasRole("CUSTOMER");

                    // Technician-only job workflow endpoints
                    auth.requestMatchers(HttpMethod.GET, "/api/job-cards/available").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/accept").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.PATCH, "/api/job-cards/*/status").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/quote").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.PATCH, "/api/job-cards/*/issues/*").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/parts").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/revisit").hasRole("TECHNICIAN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/close").hasRole("TECHNICIAN");

                    // Shared Staff endpoints (fine-grained assignment checks enforced in service layer)
                    auth.requestMatchers(HttpMethod.GET, "/api/job-cards").hasAnyRole("ADMIN", "TECHNICIAN");
                    auth.requestMatchers(HttpMethod.GET, "/api/job-cards/*").hasAnyRole("ADMIN", "TECHNICIAN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/release").hasAnyRole("ADMIN", "TECHNICIAN");
                    auth.requestMatchers(HttpMethod.GET, "/api/spare-parts").hasAnyRole("ADMIN", "TECHNICIAN");

                    // Admin-only endpoints
                    auth.requestMatchers(HttpMethod.GET, "/api/dashboard/summary").hasRole("ADMIN");
                    auth.requestMatchers("/api/users/technicians", "/api/users/technicians/**").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/customers/lookup").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/cancel").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.PATCH, "/api/job-cards/*/schedule").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/job-cards/*/tracking-code").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.GET, "/api/job-cards/*/invoice").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.POST, "/api/spare-parts").hasRole("ADMIN");
                    auth.requestMatchers(HttpMethod.PUT, "/api/spare-parts/*").hasRole("ADMIN");

                    auth.anyRequest().authenticated();
                })
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitingFilter, JwtAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> trimmedOrigins = properties.getCors().getAllowedOrigins().stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        config.setAllowedOrigins(trimmedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "X-Tracking-Code",
                "Idempotency-Key",
                "X-XSRF-TOKEN"
        ));
        config.setExposedHeaders(List.of("Content-Disposition", "Cache-Control"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    private RequestMatcher refreshCookieCsrfMatcher() {
        return request -> {
            if (!HttpMethod.POST.matches(request.getMethod())) {
                return false;
            }
            String path = request.getRequestURI();
            if (!"/api/auth/refresh".equals(path) && !"/api/auth/logout".equals(path)) {
                return false;
            }
            Cookie[] cookies = request.getCookies();
            if (cookies == null) {
                return false;
            }
            String cookieName = properties.getAuth().getRefreshCookieName();
            return Arrays.stream(cookies).anyMatch(c -> cookieName.equals(c.getName()));
        };
    }

    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> disableJwtAutoRegistration(JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<RateLimitingFilter> disableRateLimitAutoRegistration(RateLimitingFilter filter) {
        FilterRegistrationBean<RateLimitingFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
