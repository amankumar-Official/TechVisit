package com.techvisit.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CustomerLookupRequest(
        @NotBlank(message = "Phone number is required.")
        @Size(max = 20, message = "Phone must be 20 characters or fewer.")
        String phone
) {
}
