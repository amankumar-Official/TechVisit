package com.techvisit.dto.publicapi;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CancelBookingRequest(
        @NotBlank(message = "Cancellation reason is required.")
        @Size(max = 500, message = "Cancellation reason must be 500 characters or fewer.")
        String reason
) {
}
