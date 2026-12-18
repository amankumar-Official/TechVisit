package com.techvisit.dto.auth;

import com.techvisit.enums.Role;

public record RegisterCustomerResponse(
        String email,
        String fullName,
        Role role
) {
}
