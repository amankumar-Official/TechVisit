package com.techvisit.controller;

import com.techvisit.dto.auth.LoginRequest;
import com.techvisit.dto.auth.LoginResponse;
import com.techvisit.dto.auth.RegisterCustomerRequest;
import com.techvisit.dto.auth.RegisterCustomerResponse;
import com.techvisit.dto.auth.SendEmailOtpRequest;
import com.techvisit.dto.auth.SendEmailOtpResponse;
import com.techvisit.service.AuthService;
import com.techvisit.service.EmailOtpService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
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
}
