package com.techvisit.service;

import com.techvisit.dto.review.ReviewDtos.Own;
import com.techvisit.dto.review.ReviewDtos.PublicReview;
import com.techvisit.dto.review.ReviewDtos.Score;
import com.techvisit.dto.review.ReviewDtos.Submit;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.RepairReview;
import com.techvisit.enums.JobStatus;
import com.techvisit.exception.BadRequestException;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.RepairReviewRepository;
import com.techvisit.util.SensitiveTextValidator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReviewService {
    private static final int MAX_TRACKED_VOTERS = 1000;
    private static final TypeReference<LinkedHashMap<String, String>> VOTER_MAP_TYPE = new TypeReference<>() {};

    private final JobCardRepository jobs;
    private final RepairReviewRepository reviews;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    @Transactional
    public Own submit(String number, Long userId, Submit input) {
        JobCard job = jobs.lockOwnedBooking(number.trim().toUpperCase(Locale.ROOT), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Repair request was not found."));
        if (job.getStatus() != JobStatus.COMPLETED || job.getTechnician() == null) {
            throw new BadRequestException("You can rate this visit once the repair is completed.");
        }
        String comment = input.comment() == null ? "" : input.comment().strip();
        if (!comment.isBlank()) {
            SensitiveTextValidator.assertNoContactLeak(comment, "comment");
        }
        RepairReview review = reviews.findByJobCardId(job.getId()).orElseGet(RepairReview::new);
        checkVersion(review, input.version());
        var now = clock.instant();
        if (review.getId() == null) {
            review.setJobCard(job);
            review.setCreatedAt(now);
        }
        review.setRating(input.rating());
        review.setComment(comment);
        review.setShareComment(!comment.isBlank());
        review.setHidden(false);
        review.setUpdatedAt(now);
        return Own.from(reviews.saveAndFlush(review));
    }

    public List<PublicReview> latest(String voterKey) {
        String voterHash = (voterKey == null || voterKey.isBlank()) ? null : hashVoterKey(voterKey);
        return reviews.findTop6ByHiddenFalseAndShareCommentTrueOrderByUpdatedAtDescIdDesc().stream()
                .map(r -> {
                    String myVote = null;
                    if (voterHash != null) {
                        Map<String, String> votes = parseVotes(r.getVoterVotesJson());
                        myVote = toVoteLabel(votes.get(voterHash));
                    }
                    return PublicReview.from(r, myVote);
                }).toList();
    }

    @Transactional
    public PublicReview vote(Long reviewId, String voterKey, boolean helpful) {
        RepairReview review = reviews.findPublicByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review was not found."));

        String voterHash = hashVoterKey(voterKey);
        LinkedHashMap<String, String> votes = parseVotes(review.getVoterVotesJson());
        String desiredCode = helpful ? "H" : "N";
        String previousCode = votes.get(voterHash);

        long helpfulCount = review.getHelpfulCount();
        long notHelpfulCount = review.getNotHelpfulCount();
        String resultingCode;

        if (desiredCode.equals(previousCode)) {
            votes.remove(voterHash);
            if ("H".equals(desiredCode)) {
                helpfulCount = Math.max(0L, helpfulCount - 1L);
            } else {
                notHelpfulCount = Math.max(0L, notHelpfulCount - 1L);
            }
            resultingCode = null;
        } else {
            if ("H".equals(previousCode)) {
                helpfulCount = Math.max(0L, helpfulCount - 1L);
            } else if ("N".equals(previousCode)) {
                notHelpfulCount = Math.max(0L, notHelpfulCount - 1L);
            }
            if ("H".equals(desiredCode)) {
                helpfulCount++;
            } else {
                notHelpfulCount++;
            }
            votes.remove(voterHash);
            votes.put(voterHash, desiredCode);
            while (votes.size() > MAX_TRACKED_VOTERS) {
                var oldestKey = votes.keySet().iterator().next();
                votes.remove(oldestKey);
            }
            resultingCode = desiredCode;
        }

        PublicReview response = PublicReview.from(review, helpfulCount, notHelpfulCount, toVoteLabel(resultingCode));
        reviews.updateVotes(reviewId, helpfulCount, notHelpfulCount, serializeVotes(votes));
        return response;
    }

    private LinkedHashMap<String, String> parseVotes(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            LinkedHashMap<String, String> parsed = objectMapper.readValue(json, VOTER_MAP_TYPE);
            return parsed != null ? parsed : new LinkedHashMap<>();
        } catch (RuntimeException ex) {
            return new LinkedHashMap<>();
        }
    }

    private String serializeVotes(Map<String, String> votes) {
        return votes.isEmpty() ? null : objectMapper.writeValueAsString(votes);
    }

    private static String toVoteLabel(String code) {
        if ("H".equals(code)) {
            return "HELPFUL";
        }
        if ("N".equals(code)) {
            return "NOT_HELPFUL";
        }
        return null;
    }

    private static String hashVoterKey(String voterKey) {
        String safe = (voterKey == null || voterKey.isBlank()) ? "anonymous" : voterKey.strip();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(safe.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 24);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable.", ex);
        }
    }

    private void checkVersion(RepairReview review, Long version) {
        if (!Objects.equals(review.getVersion(), version)) {
            throw new ConflictException("This review has changed. Refresh and try again.");
        }
    }

    public Map<Long, Own> forJobs(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return reviews.findByJobCardIdIn(ids).stream()
                .collect(Collectors.toMap(r -> r.getJobCard().getId(), Own::from));
    }

    public Map<Long, Score> scores(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return reviews.summarize(ids).stream().collect(Collectors.toMap(
                RepairReviewRepository.Summary::getTechnicianId,
                row -> new Score(BigDecimal.valueOf(row.getAverageRating()).setScale(1, RoundingMode.HALF_UP),
                        row.getReviewCount())));
    }
}
