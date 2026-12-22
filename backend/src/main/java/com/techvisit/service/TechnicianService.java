package com.techvisit.service;

import com.techvisit.dto.admin.CreateTechnicianRequest;
import com.techvisit.dto.admin.TechnicianProfileResponse;
import com.techvisit.dto.admin.TechnicianProfileResponse.RatingBucket;
import com.techvisit.dto.admin.TechnicianProfileResponse.TechnicianJobDto;
import com.techvisit.dto.admin.TechnicianProfileResponse.TechnicianReviewDto;
import com.techvisit.dto.admin.TechnicianSummaryDto;
import com.techvisit.dto.admin.UpdateTechnicianActiveRequest;
import com.techvisit.dto.review.ReviewDtos;
import com.techvisit.dto.review.ReviewDtos.Score;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.RepairReview;
import com.techvisit.entity.User;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.Role;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.RefreshTokenSessionRepository;
import com.techvisit.repository.RepairReviewRepository;
import com.techvisit.repository.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TechnicianService {

    private final UserRepository userRepository;
    private final JobCardRepository jobCardRepository;
    private final RefreshTokenSessionRepository refreshTokenSessionRepository;
    private final RepairReviewRepository repairReviewRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final ReviewService reviews;
    private final JobMapper jobMapper;

    @Transactional(readOnly = true)
    public List<TechnicianSummaryDto> listTechnicians() {
        var users = userRepository.findAllByRoleOrderByFullNameAsc(Role.TECHNICIAN);
        var ratings = reviews.scores(users.stream().map(User::getId).toList());
        return users.stream()
                .map(user -> toSummary(user, ratings.getOrDefault(user.getId(), Score.EMPTY)))
                .toList();
    }

    @Transactional(readOnly = true)
    public TechnicianProfileResponse getTechnicianProfile(Long id) {
        User technician = userRepository.findById(id)
                .filter(u -> u.getRole() == Role.TECHNICIAN)
                .orElseThrow(() -> new ResourceNotFoundException("Technician not found."));

        List<RepairReview> techReviews = repairReviewRepository
                .findAllByJobCardTechnicianIdAndHiddenFalseOrderByUpdatedAtDescIdDesc(id);

        Score score = techReviews.isEmpty()
                ? Score.EMPTY
                : new Score(
                        BigDecimal.valueOf(
                                        techReviews.stream().mapToInt(RepairReview::getRating).average().orElse(0.0))
                                .setScale(1, RoundingMode.HALF_UP),
                        techReviews.size());

        Map<Integer, Long> countsByStar = techReviews.stream()
                .collect(Collectors.groupingBy(RepairReview::getRating, Collectors.counting()));
        List<RatingBucket> ratingBreakdown = IntStream.of(5, 4, 3, 2, 1)
                .mapToObj(stars -> new RatingBucket(stars, countsByStar.getOrDefault(stars, 0L)))
                .toList();

        List<TechnicianReviewDto> reviewDtos = techReviews.stream()
                .map(r -> {
                    JobCard job = r.getJobCard();
                    return new TechnicianReviewDto(
                            r.getId(),
                            job.getId(),
                            job.getJobNumber(),
                            job.getDeviceType(),
                            job.getDeviceBrandModel(),
                            ReviewDtos.resolveCustomerName(job),
                            r.getRating(),
                            r.getComment(),
                            r.getHelpfulCount(),
                            r.getNotHelpfulCount(),
                            r.getUpdatedAt());
                })
                .toList();

        List<TechnicianJobDto> recentJobs = jobCardRepository
                .findTop20ByTechnicianIdOrderByUpdatedAtDescIdDesc(id)
                .stream()
                .map(job -> new TechnicianJobDto(
                        job.getId(),
                        job.getJobNumber(),
                        job.getDeviceType(),
                        job.getDeviceBrandModel(),
                        job.getStatus(),
                        job.getVisitStart(),
                        job.getVisitEnd(),
                        job.getTotalCost()))
                .toList();

        long activeVisits = jobCardRepository.countByTechnicianIdAndStatusIn(id, JobStatusPolicy.ACTIVE_ASSIGNED_STATUSES);
        long completedJobs = jobCardRepository.countByTechnicianIdAndStatus(id, JobStatus.COMPLETED);
        long unresolvedJobs = jobCardRepository.countByTechnicianIdAndStatus(id, JobStatus.UNRESOLVED);

        return new TechnicianProfileResponse(
                technician.getId(),
                technician.getFullName(),
                technician.getEmail(),
                technician.getSpecialty(),
                jobMapper.formatStaffReference(technician),
                technician.isActive(),
                technician.getCreatedAt(),
                score,
                ratingBreakdown,
                activeVisits,
                completedJobs,
                unresolvedJobs,
                reviewDtos,
                recentJobs);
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
        User saved = userRepository.saveAndFlush(technician);
        if (!targetActive) {
            refreshTokenSessionRepository.revokeAllActiveForUser(id, Instant.now(clock));
        }
        return toSummary(saved);
    }

    private TechnicianSummaryDto toSummary(User user) {
        return toSummary(user, reviews.scores(List.of(user.getId())).getOrDefault(user.getId(), Score.EMPTY));
    }

    private TechnicianSummaryDto toSummary(User user, Score rating) {
        return new TechnicianSummaryDto(
                user.getId(),
                user.getFullName(),
                user.getSpecialty(),
                user.isActive(),
                rating);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
