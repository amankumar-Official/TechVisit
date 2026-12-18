package com.techvisit.dto.publicapi;

import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.QuoteDecision;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PublicTrackResponse(
        String jobNumber,
        DeviceType deviceType,
        String deviceBrandModel,
        JobStatus status,
        boolean canCancel,
        Instant visitStart,
        Instant visitEnd,
        PublicTechnicianDto technician,
        List<PublicIssueDto> issues,
        BigDecimal estimatedCost,
        Instant estimateApprovedAt,
        QuoteDecision estimateDecision,
        String closingSummary,
        BigDecimal partsSubtotal,
        BigDecimal laborCharge,
        BigDecimal taxAmount,
        BigDecimal totalCost,
        BigDecimal advancePaid,
        BigDecimal balanceDue,
        List<PublicTimelineEventDto> timeline,
        Instant updatedAt
) {
    public record PublicTechnicianDto(String displayName, String staffReference) {
    }

    public record PublicIssueDto(
            String issueId,
            IssueCategory category,
            String symptom,
            IssueOutcome outcome,
            String resolution
    ) {
    }

    public record PublicTimelineEventDto(JobStatus status, String note, Instant changedAt) {
    }
}
