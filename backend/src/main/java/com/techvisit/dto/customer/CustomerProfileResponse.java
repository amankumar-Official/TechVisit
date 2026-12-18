package com.techvisit.dto.customer;

public record CustomerProfileResponse(
        String fullName,
        String phone,
        String email
) {
}
