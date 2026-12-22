package com.techvisit.dto.auth;

import com.techvisit.enums.Role;

public record AuthMeResponse(
        String email,
        String fullName,
        Role role
) {
}
