package com.techvisit.dto.admin;

import java.time.Instant;

public record CustomerLookupResponse(
        boolean found,
        CustomerDto customer
) {
    public record CustomerDto(
            Long id,
            String name,
            String phone,
            String email,
            Instant createdAt
    ) {
    }
}
