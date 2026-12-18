package com.techvisit.dto.job;

import com.techvisit.enums.JobStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record UpdateJobStatusRequest(
        @NotNull(message = "Target status is required.")
        JobStatus status,

        @Size(max = 1000, message = "Note must be 1000 characters or fewer.")
        String note,

        Boolean internalOnly,

        @DecimalMin(value = "0.00", message = "Labor charge cannot be negative.")
        BigDecimal laborCharge,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
