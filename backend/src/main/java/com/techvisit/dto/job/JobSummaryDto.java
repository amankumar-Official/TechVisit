package com.techvisit.dto.job;

import com.techvisit.enums.DeviceType;
import com.techvisit.enums.JobStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record JobSummaryDto(
        Long id,
        String jobNumber,
        DeviceType deviceType,
        String deviceBrandModel,
        JobStatus status,
        boolean expired,
        boolean canStartTravel,
        Instant earliestDepartureTime,
        String area,
        String city,
        Instant visitStart,
        Instant visitEnd,
        TechnicianRefDto technician,
        String contactName,
        String customerPhone,
        int issueCount,
        BigDecimal estimatedCost,
        BigDecimal totalCost,
        Instant createdAt,
        Instant updatedAt,
        Long version
) {
}
