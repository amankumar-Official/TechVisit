package com.techvisit.dto.admin;

import com.techvisit.dto.review.ReviewDtos.Score;

public record TechnicianSummaryDto(
        Long id,
        String fullName,
        String specialty,
        boolean active,
        Score rating
) {
}
