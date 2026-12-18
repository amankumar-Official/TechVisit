package com.techvisit.dto.admin;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AdminCancelJobCardRequest(
        @Size(max = 500, message = "Reason must be 500 characters or fewer.")
        String reason,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
