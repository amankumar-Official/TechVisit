package com.techvisit.dto.job;

import com.techvisit.enums.IssueOutcome;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateIssueOutcomeRequest(
        @NotNull(message = "Issue outcome is required.")
        IssueOutcome outcome,

        @Size(max = 1000, message = "Resolution notes must be 1000 characters or fewer.")
        String resolution,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
}
