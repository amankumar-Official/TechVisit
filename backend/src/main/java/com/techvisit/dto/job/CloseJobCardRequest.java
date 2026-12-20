package com.techvisit.dto.job;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CloseJobCardRequest(
        @NotBlank(message = "Closing summary is required.")
        @Size(max = 2000, message = "Closing summary must be 2000 characters or fewer.")
        String summary,

        @Size(max = 12, message = "Completion OTP must be 6 digits.")
        String completionOtp,

        @NotNull(message = "Version is required for optimistic locking.")
        Long version
) {
    /** Convenience constructor for early/UNRESOLVED closures that do not complete work. */
    public CloseJobCardRequest(String summary, Long version) {
        this(summary, null, version);
    }
}
