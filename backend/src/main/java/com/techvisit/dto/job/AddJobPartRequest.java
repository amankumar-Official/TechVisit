package com.techvisit.dto.job;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AddJobPartRequest(
        @NotNull(message = "Spare part ID is required.")
        Long sparePartId,

        @NotNull(message = "Quantity used is required.")
        @Positive(message = "Quantity used must be at least 1.")
        Integer quantityUsed
) {
}
