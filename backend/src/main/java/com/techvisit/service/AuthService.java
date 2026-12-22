package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.auth.AuthMeResponse;
import com.techvisit.dto.auth.LoginRequest;
import com.techvisit.dto.auth.LoginResponse;
import com.techvisit.dto.auth.RegisterCustomerRequest;
import com.techvisit.dto.auth.RegisterCustomerResponse;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.RefreshTokenSession;
import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.UnauthorizedException;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.RefreshTokenSessionRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.JwtService;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.util.PhoneNormalizer;
import com.techvisit.util.TrackingCodeUtils;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int REFRESH_TOKEN_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    public record IssuedSession(LoginResponse response, String rawRefreshToken) {
    }

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final JobCardRepository jobCardRepository;
    private final RefreshTokenSessionRepository refreshTokenSessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpService emailOtpService;
    private final TechVisitProperties properties;
    private final Clock clock;

    @Transactional
    public IssuedSession loginWithRefreshSession(LoginRequest request) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            request.email().trim(),
                            request.password()
                    )
            );
            TechVisitUserPrincipal principal = (TechVisitUserPrincipal) authentication.getPrincipal();
            if (!principal.isActive()) {
                throw new UnauthorizedException("Account is inactive.");
            }
            User user = userRepository.findById(principal.getId())
                    .orElseThrow(() -> new UnauthorizedException("Invalid user account."));
            return issueSessionForUser(user, UUID.randomUUID().toString());
        } catch (AuthenticationException ex) {
            throw new UnauthorizedException("Invalid email or password.");
        }
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public IssuedSession refreshSession(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new UnauthorizedException("Refresh session is missing.");
        }
        String tokenHash = TrackingCodeUtils.sha256Hex(rawRefreshToken);
        RefreshTokenSession existing = refreshTokenSessionRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Invalid or expired refresh session."));

        Instant now = Instant.now(clock);
        if (existing.getRevokedAt() != null) {
            refreshTokenSessionRepository.revokeFamily(existing.getFamilyId(), now);
            throw new UnauthorizedException("Refresh session has been revoked.");
        }
        if (!existing.getExpiresAt().isAfter(now)) {
            existing.setRevokedAt(now);
            refreshTokenSessionRepository.save(existing);
            throw new UnauthorizedException("Refresh session has expired.");
        }

        User user = existing.getUser();
        if (!user.isActive()) {
            refreshTokenSessionRepository.revokeAllActiveForUser(user.getId(), now);
            throw new UnauthorizedException("Account is inactive.");
        }

        IssuedSession next = issueSessionForUser(user, existing.getFamilyId());
        existing.setRevokedAt(now);
        existing.setReplacedByHash(TrackingCodeUtils.sha256Hex(next.rawRefreshToken()));
        refreshTokenSessionRepository.save(existing);
        return next;
    }

    @Transactional
    public void logoutSession(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String tokenHash = TrackingCodeUtils.sha256Hex(rawRefreshToken);
        refreshTokenSessionRepository.findByTokenHash(tokenHash).ifPresent(session ->
                refreshTokenSessionRepository.revokeFamily(session.getFamilyId(), Instant.now(clock))
        );
    }

    @Transactional(readOnly = true)
    public AuthMeResponse getCurrentUser(TechVisitUserPrincipal principal) {
        if (principal == null) {
            throw new UnauthorizedException("Authentication required.");
        }
        User user = userRepository.findById(principal.getId())
                .filter(User::isActive)
                .orElseThrow(() -> new UnauthorizedException("Account is inactive or unavailable."));
        return new AuthMeResponse(user.getEmail(), user.getFullName(), user.getRole());
    }

    private IssuedSession issueSessionForUser(User user, String familyId) {
        TechVisitUserPrincipal principal = new TechVisitUserPrincipal(user);
        String accessToken = jwtService.generateToken(principal);
        String rawRefreshToken = generateOpaqueRefreshToken();
        Instant now = Instant.now(clock);
        long expiryDays = Math.max(1L, properties.getAuth().getRefreshExpirationDays());

        RefreshTokenSession session = new RefreshTokenSession();
        session.setUser(user);
        session.setTokenHash(TrackingCodeUtils.sha256Hex(rawRefreshToken));
        session.setFamilyId(familyId);
        session.setCreatedAt(now);
        session.setExpiresAt(now.plus(expiryDays, ChronoUnit.DAYS));
        refreshTokenSessionRepository.saveAndFlush(session);

        return new IssuedSession(
                new LoginResponse(
                        accessToken,
                        user.getEmail(),
                        user.getFullName(),
                        user.getRole()
                ),
                rawRefreshToken
        );
    }

    private String generateOpaqueRefreshToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return URL_ENCODER.encodeToString(bytes);
    }

    /**
     * Registers a self-service customer account. If an unclaimed walk-in customer record already
     * exists for the same mobile number, verified ownership via an existing job number and tracking
     * code is required before linking the new login to that record.
     */
    @Transactional
    public RegisterCustomerResponse registerCustomer(RegisterCustomerRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("An account with this email address already exists.");
        }

        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        Customer existingCustomer = customerRepository.findByPhoneForUpdate(normalizedPhone).orElse(null);
        if (existingCustomer != null) {
            if (existingCustomer.getUser() != null) {
                throw new ConflictException("An account with this mobile number already exists.");
            }
            verifyWalkInOwnershipForRegistration(existingCustomer, request);
        }

        EmailOtpService.VerifiedOtpReceipt verifiedOtp = emailOtpService.verifyRegistrationOtp(
                normalizedEmail,
                request.emailOtp(),
                request.otpToken()
        );

        Instant now = Instant.now(clock);
        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(normalizedEmail);
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setRole(Role.CUSTOMER);
        user.setActive(true);
        user.setCreatedAt(now);
        user = userRepository.saveAndFlush(user);

        Customer customer = existingCustomer != null ? existingCustomer : new Customer();
        if (customer.getId() == null) {
            customer.setPhone(normalizedPhone);
            customer.setCreatedAt(now);
        }
        customer.setName(user.getFullName());
        if (customer.getEmail() == null || customer.getEmail().isBlank()) {
            customer.setEmail(normalizedEmail);
        }
        customer.setUser(user);
        customerRepository.saveAndFlush(customer);
        verifiedOtp.markConsumed();

        return new RegisterCustomerResponse(
                user.getEmail(),
                user.getFullName(),
                user.getRole()
        );
    }

    private void verifyWalkInOwnershipForRegistration(Customer existingCustomer, RegisterCustomerRequest request) {
        String jobNumber = trimToNull(request.verificationJobNumber());
        String trackingCode = trimToNull(request.verificationTrackingCode());
        if (trackingCode == null) {
            throw new ConflictException(
                    "A walk-in repair record already uses this mobile number. Enter your private Tracking Code to verify ownership, or ask our service desk to confirm linking.");
        }

        boolean matched;
        if (jobNumber != null) {
            JobCard job = jobCardRepository.findDetailByJobNumber(jobNumber.toUpperCase(Locale.ROOT)).orElse(null);
            matched = job != null
                    && job.getCustomer().getId().equals(existingCustomer.getId())
                    && TrackingCodeUtils.matches(trackingCode, job.getTrackingCodeHash());
        } else {
            matched = jobCardRepository.findByCustomerId(existingCustomer.getId()).stream()
                    .anyMatch(job -> TrackingCodeUtils.matches(trackingCode, job.getTrackingCodeHash()));
        }
        if (!matched) {
            throw new ConflictException(
                    "Verification tracking code did not match an existing repair record for this mobile number.");
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
