package com.techvisit.dto.publicapi;

import com.techvisit.enums.JobStatus;
import java.time.Instant;

public record BookingCreatedResponse(
        String jobNumber,
        String trackingCode,
        JobStatus status,
        Instant visitStart,
        Instant visitEnd
) {
}
