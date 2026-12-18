package com.techvisit.dto.admin;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record AdminRescheduleRequest(
        @NotNull(message = "Visit start time is required.")
        Instant visitStart,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
