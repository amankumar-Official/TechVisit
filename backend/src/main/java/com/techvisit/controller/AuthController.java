package com.techvisit.controller;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.auth.AuthMeResponse;
import com.techvisit.dto.auth.LoginRequest;
import com.techvisit.dto.auth.LoginResponse;
import com.techvisit.dto.auth.RegisterCustomerRequest;
import com.techvisit.dto.auth.RegisterCustomerResponse;
import com.techvisit.dto.auth.SendEmailOtpRequest;
import com.techvisit.dto.auth.SendEmailOtpResponse;
import com.techvisit.exception.UnauthorizedException;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.service.AuthService;
import com.techvisit.service.EmailOtpService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final EmailOtpService emailOtpService;
    private final TechVisitProperties properties;
    private final CookieCsrfTokenRepository csrfTokenRepository;

    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        ensureXsrfCookie(httpRequest, httpResponse);
        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        AuthService.IssuedSession issued = authService.loginWithRefreshSession(request);
        ensureXsrfCookie(httpRequest, httpResponse);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, buildRefreshCookie(issued.rawRefreshToken()).toString());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(issued.response());
    }

    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String rawRefreshToken = extractRefreshCookie(httpRequest);
        try {
            AuthService.IssuedSession issued = authService.refreshSession(rawRefreshToken);
            ensureXsrfCookie(httpRequest, httpResponse);
            httpResponse.addHeader(HttpHeaders.SET_COOKIE, buildRefreshCookie(issued.rawRefreshToken()).toString());
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(issued.response());
        } catch (UnauthorizedException ex) {
            httpResponse.addHeader(HttpHeaders.SET_COOKIE, buildClearRefreshCookie().toString());
            throw ex;
        }
    }

    @GetMapping("/me")
    public ResponseEntity<AuthMeResponse> me(@AuthenticationPrincipal TechVisitUserPrincipal principal) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authService.getCurrentUser(principal));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        String rawRefreshToken = extractRefreshCookie(httpRequest);
        authService.logoutSession(rawRefreshToken);
        csrfTokenRepository.saveToken(null, httpRequest, httpResponse);
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, buildClearRefreshCookie().toString());
        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }

    @PostMapping("/register/email-otp")
    public ResponseEntity<SendEmailOtpResponse> sendRegistrationEmailOtp(
            @Valid @RequestBody SendEmailOtpRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(emailOtpService.sendCustomerRegistrationOtp(request));
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterCustomerResponse> registerCustomer(
            @Valid @RequestBody RegisterCustomerRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(authService.registerCustomer(request));
    }

    private ResponseCookie buildRefreshCookie(String rawToken) {
        TechVisitProperties.Auth authProps = properties.getAuth();
        return ResponseCookie.from(authProps.getRefreshCookieName(), rawToken)
                .httpOnly(true)
                .secure(authProps.isRefreshCookieSecure())
                .sameSite(authProps.getRefreshCookieSameSite())
                .path(authProps.getRefreshCookiePath())
                .maxAge(Duration.ofDays(Math.max(1L, authProps.getRefreshExpirationDays())))
                .build();
    }

    private ResponseCookie buildClearRefreshCookie() {
        TechVisitProperties.Auth authProps = properties.getAuth();
        return ResponseCookie.from(authProps.getRefreshCookieName(), "")
                .httpOnly(true)
                .secure(authProps.isRefreshCookieSecure())
                .sameSite(authProps.getRefreshCookieSameSite())
                .path(authProps.getRefreshCookiePath())
                .maxAge(Duration.ZERO)
                .build();
    }

    private String extractRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = properties.getAuth().getRefreshCookieName();
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void ensureXsrfCookie(HttpServletRequest request, HttpServletResponse response) {
        CsrfToken existing = csrfTokenRepository.loadToken(request);
        CsrfToken token = (existing != null && existing.getToken() != null && !existing.getToken().isBlank())
                ? existing
                : csrfTokenRepository.generateToken(request);
        csrfTokenRepository.saveToken(token, request, response);
    }
}
