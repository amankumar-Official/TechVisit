package com.techvisit.dto.job;

import com.techvisit.enums.QuoteDecision;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record RecordQuoteRequest(
        @NotBlank(message = "Please enter what you found during inspection.")
        @Size(max = 2000, message = "Inspection findings must be 2000 characters or fewer.")
        String diagnosis,

        @NotNull(message = "Estimated cost is required.")
        @DecimalMin(value = "0.00", message = "Estimated cost cannot be negative.")
        BigDecimal estimatedCost,

        @NotNull(message = "Quote decision is required.")
        QuoteDecision decision,

        @Size(max = 12, message = "Approval OTP must be 6 digits.")
        String approvalOtp,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
    /** Convenience constructor when no OTP is supplied (e.g. DECLINED or validation tests). */
    public RecordQuoteRequest(String diagnosis, BigDecimal estimatedCost, QuoteDecision decision, Long version) {
        this(diagnosis, estimatedCost, decision, null, version);
    }
}
