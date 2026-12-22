package com.techvisit.dto.customer;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record CustomerRescheduleRequest(
        @NotNull(message = "Visit window start time is required.")
        Instant visitStart,

        Long version
) {
}
