package com.techvisit.dto.review;

import com.techvisit.entity.JobCard;
import com.techvisit.entity.RepairReview;
import com.techvisit.enums.DeviceType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

public final class ReviewDtos {
    private ReviewDtos() {}

    public record Submit(@NotNull @Min(1) @Max(5) Integer rating,
                         @Size(max = 1000) String comment,
                         boolean shareComment, @PositiveOrZero Long version) {}

    public record Vote(@NotNull Boolean helpful) {}

    public record Own(int rating, String comment, boolean shareComment, boolean hidden, Long version) {
        public static Own from(RepairReview review) {
            return new Own(review.getRating(), review.getComment(), review.isShareComment(),
                    review.isHidden(), review.getVersion());
        }
    }

    public record PublicReview(Long id, int rating, String comment, DeviceType deviceType, String customerName,
                               long helpfulCount, long notHelpfulCount, String myVote, Instant updatedAt) {
        public static PublicReview from(RepairReview review, String myVote) {
            return from(review, review.getHelpfulCount(), review.getNotHelpfulCount(), myVote);
        }

        public static PublicReview from(RepairReview review, long helpfulCount, long notHelpfulCount, String myVote) {
            var job = review.getJobCard();
            return new PublicReview(review.getId(), review.getRating(), review.getComment(), job.getDeviceType(),
                    resolveCustomerName(job), helpfulCount, notHelpfulCount, myVote, review.getUpdatedAt());
        }
    }

    public static String resolveCustomerName(JobCard job) {
        if (job.getCustomer() != null && job.getCustomer().getName() != null
                && !job.getCustomer().getName().isBlank()) {
            return job.getCustomer().getName().strip();
        }
        if (job.getContactName() != null && !job.getContactName().isBlank()) {
            return job.getContactName().strip();
        }
        return "Verified Customer";
    }

    public record Score(BigDecimal average, long count) {
        public static final Score EMPTY = new Score(null, 0);
    }
}
