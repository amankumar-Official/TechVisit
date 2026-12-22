package com.techvisit.dto.publicapi;

import com.techvisit.dto.review.ReviewDtos.Own;
import com.techvisit.dto.review.ReviewDtos.Score;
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
        boolean expired,
        boolean canReschedule,
        Instant visitStart,
        Instant visitEnd,
        PublicTechnicianDto technician,
        List<PublicIssueDto> issues,
        BigDecimal estimatedCost,
        Instant estimateApprovedAt,
        QuoteDecision estimateDecision,
        String closingSummary,
        List<PublicPartLineDto> parts,
        BigDecimal partsSubtotal,
        BigDecimal laborCharge,
        BigDecimal subtotal,
        BigDecimal taxPercent,
        BigDecimal taxAmount,
        BigDecimal totalCost,
        BigDecimal advancePaid,
        BigDecimal balanceDue,
        List<PublicTimelineEventDto> timeline,
        Instant updatedAt,
        Own review,
        String trackingCode,
        String quoteApprovalOtp,
        Long version
) {
    public record PublicTechnicianDto(String displayName, String staffReference, Score rating) {
    }

    public record PublicPartLineDto(
            String partName,
            String sku,
            int quantityUsed,
            BigDecimal unitPriceAtUse,
            BigDecimal lineTotal
    ) {
    }

    public record PublicIssueDto(
            String issueId,
            IssueCategory category,
            String symptom,
            IssueOutcome outcome,
            String resolution,
            List<String> photoIds
    ) {
    }

    public record PublicTimelineEventDto(JobStatus status, String note, Instant changedAt) {
    }
}
