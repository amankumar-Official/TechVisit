package com.techvisit.dto.admin;

import com.techvisit.dto.review.ReviewDtos.Score;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.JobStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record TechnicianProfileResponse(
        Long id,
        String fullName,
        String email,
        String specialty,
        String staffReference,
        boolean active,
        Instant createdAt,
        Score rating,
        List<RatingBucket> ratingBreakdown,
        long activeVisitsCount,
        long completedJobsCount,
        long unresolvedJobsCount,
        List<TechnicianReviewDto> reviews,
        List<TechnicianJobDto> recentJobs
) {

    public record RatingBucket(int stars, long count) {
    }

    public record TechnicianReviewDto(
            Long id,
            Long jobId,
            String jobNumber,
            DeviceType deviceType,
            String deviceBrandModel,
            String customerName,
            int rating,
            String comment,
            long helpfulCount,
            long notHelpfulCount,
            Instant updatedAt
    ) {
    }

    public record TechnicianJobDto(
            Long id,
            String jobNumber,
            DeviceType deviceType,
            String deviceBrandModel,
            JobStatus status,
            Instant visitStart,
            Instant visitEnd,
            BigDecimal totalCost
    ) {
    }
}
