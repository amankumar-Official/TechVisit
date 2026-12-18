package com.techvisit.dto.publicapi;

import java.time.Instant;

public record SlotOptionDto(
        Instant visitStart,
        Instant visitEnd,
        String timeZone
) {
}
