package com.techvisit.dto.publicapi;

import com.techvisit.enums.IssueCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateBookingIssueRequest(
        @NotNull(message = "Issue category is required.")
        IssueCategory category,

        @NotBlank(message = "Issue symptom description is required.")
        @Size(max = 500, message = "Symptom must be 500 characters or fewer.")
        String symptom,

        @Size(max = 1000, message = "Private details must be 1000 characters or fewer.")
        String privateDetails
) {
}
