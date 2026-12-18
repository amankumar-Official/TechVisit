package com.techvisit.dto.job;

import jakarta.validation.constraints.NotNull;

public record AcceptJobCardRequest(
        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
