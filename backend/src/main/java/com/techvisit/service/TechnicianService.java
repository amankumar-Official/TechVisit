package com.techvisit.service;

import com.techvisit.dto.admin.CreateTechnicianRequest;
import com.techvisit.dto.admin.TechnicianSummaryDto;
import com.techvisit.dto.admin.UpdateTechnicianActiveRequest;
import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TechnicianService {

    private final UserRepository userRepository;
    private final JobCardRepository jobCardRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<TechnicianSummaryDto> listTechnicians() {
        return userRepository.findAllByRoleOrderByFullNameAsc(Role.TECHNICIAN).stream()
                .map(this::toSummary)
                .toList();
    }

    @Transactional
    public TechnicianSummaryDto createTechnician(CreateTechnicianRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("An account with this email already exists.");
        }

        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(normalizedEmail);
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setRole(Role.TECHNICIAN);
        user.setActive(true);
        user.setSpecialty(trimToNull(request.specialty()));
        user.setCreatedAt(Instant.now(clock));

        return toSummary(userRepository.saveAndFlush(user));
    }

    @Transactional
    public TechnicianSummaryDto updateTechnicianActive(Long id, UpdateTechnicianActiveRequest request) {
        User technician = userRepository.findByIdForUpdate(id)
                .filter(u -> u.getRole() == Role.TECHNICIAN)
                .orElseThrow(() -> new ResourceNotFoundException("Technician not found."));

        boolean targetActive = request.active();
        if (technician.isActive() == targetActive) {
            return toSummary(technician);
        }
        if (!targetActive
                && jobCardRepository.existsActiveVisitsByTechnicianId(id, JobStatusPolicy.ACTIVE_ASSIGNED_STATUSES)) {
            throw new ConflictException(
                    "Cannot deactivate a technician who holds active visits in progress.");
        }

        technician.setActive(targetActive);
        return toSummary(userRepository.saveAndFlush(technician));
    }

    private TechnicianSummaryDto toSummary(User user) {
        return new TechnicianSummaryDto(
                user.getId(),
                user.getFullName(),
                user.getSpecialty(),
                user.isActive()
        );
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
