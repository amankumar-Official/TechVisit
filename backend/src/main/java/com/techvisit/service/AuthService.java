package com.techvisit.service;

import com.techvisit.dto.auth.LoginRequest;
import com.techvisit.dto.auth.LoginResponse;
import com.techvisit.dto.auth.RegisterCustomerRequest;
import com.techvisit.dto.auth.RegisterCustomerResponse;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.UnauthorizedException;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.JwtService;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.util.PhoneNormalizer;
import com.techvisit.util.TrackingCodeUtils;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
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

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final JobCardRepository jobCardRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpService emailOtpService;
    private final Clock clock;

    public LoginResponse login(LoginRequest request) {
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
            String token = jwtService.generateToken(principal);
            return new LoginResponse(
                    token,
                    principal.getEmail(),
                    principal.getFullName(),
                    principal.getRole()
            );
        } catch (AuthenticationException ex) {
            throw new UnauthorizedException("Invalid email or password.");
        }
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
