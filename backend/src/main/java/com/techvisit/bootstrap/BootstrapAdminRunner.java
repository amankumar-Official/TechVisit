package com.techvisit.bootstrap;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import com.techvisit.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the initial {@code ADMIN} user once when bootstrap credentials are provided
 * in {@code application.properties} or environment variables and absent from the database.
 */
@Slf4j
@Component
@Order(10)
@RequiredArgsConstructor
public class BootstrapAdminRunner implements ApplicationRunner {

    private final TechVisitProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        TechVisitProperties.Bootstrap.Admin cfg = properties.getBootstrap().getAdmin();
        if (cfg.getEmail() == null || cfg.getEmail().isBlank()
                || cfg.getPassword() == null || cfg.getPassword().isBlank()) {
            return;
        }
        String normalizedEmail = cfg.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return;
        }

        User admin = new User();
        admin.setFullName(cfg.getFullName() == null || cfg.getFullName().isBlank()
                ? "TechVisit Admin"
                : cfg.getFullName().trim());
        admin.setEmail(normalizedEmail);
        admin.setPassword(passwordEncoder.encode(cfg.getPassword()));
        admin.setRole(Role.ADMIN);
        admin.setActive(true);
        admin.setCreatedAt(Instant.now(clock));
        userRepository.save(admin);
        log.info("Bootstrapped initial ADMIN account for {}", normalizedEmail);
    }
}
