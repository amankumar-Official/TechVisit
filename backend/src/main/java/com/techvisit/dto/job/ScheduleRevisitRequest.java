package com.techvisit.dto.job;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record ScheduleRevisitRequest(
        @NotNull(message = "Revisit start window is required.")
        Instant visitStart,

        @Size(max = 500, message = "Note must be 500 characters or fewer.")
        String note,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
