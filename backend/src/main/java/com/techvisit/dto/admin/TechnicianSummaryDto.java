package com.techvisit.dto.admin;

public record TechnicianSummaryDto(
        Long id,
        String fullName,
        String specialty,
        boolean active
) {
}
