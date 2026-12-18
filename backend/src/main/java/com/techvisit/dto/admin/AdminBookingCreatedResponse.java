package com.techvisit.dto.admin;

import com.techvisit.enums.JobStatus;
import java.time.Instant;

public record AdminBookingCreatedResponse(
        Long jobId,
        String jobNumber,
        String trackingCode,
        JobStatus status,
        Instant visitStart,
        Instant visitEnd
) {
}
