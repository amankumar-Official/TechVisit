package com.techvisit.dto.auth;

import com.techvisit.enums.Role;

public record LoginResponse(
        String token,
        String email,
        String fullName,
        Role role
) {
}
