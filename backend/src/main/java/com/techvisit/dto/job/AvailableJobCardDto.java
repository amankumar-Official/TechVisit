package com.techvisit.dto.job;

import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import java.time.Instant;
import java.util.List;

public record AvailableJobCardDto(
        Long id,
        String jobNumber,
        DeviceType deviceType,
        String deviceBrandModel,
        List<AvailableQueueIssueDto> issues,
        String area,
        String city,
        Instant visitStart,
        Instant visitEnd,
        Long version
) {
    public record AvailableQueueIssueDto(IssueCategory category, String symptom, List<String> photoIds) {
    }
}
