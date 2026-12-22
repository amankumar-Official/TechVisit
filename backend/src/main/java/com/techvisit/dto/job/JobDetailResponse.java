package com.techvisit.dto.job;

import com.techvisit.enums.ActorType;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.QuoteDecision;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record JobDetailResponse(
        Long id,
        String jobNumber,
        JobStatus status,
        boolean expired,
        boolean canReschedule,
        boolean canStartTravel,
        Instant earliestDepartureTime,
        DeviceType deviceType,
        String deviceBrandModel,
        String serialOrImei,
        String area,
        String city,
        String postalCode,
        String addressLine,
        String visitInstructions,
        String contactName,
        String customerName,
        String customerPhone,
        String customerEmail,
        Instant visitStart,
        Instant visitEnd,
        Instant acceptedAt,
        Instant firstDepartedAt,
        Instant completedAt,
        TechnicianRefDto technician,
        List<JobDetailIssueDto> issues,
        String diagnosis,
        BigDecimal estimatedCost,
        Instant estimateApprovedAt,
        QuoteDecision estimateDecision,
        List<JobCardPartDto> parts,
        BigDecimal partsSubtotal,
        BigDecimal laborCharge,
        BigDecimal taxPercent,
        BigDecimal taxAmount,
        BigDecimal totalCost,
        BigDecimal advancePaid,
        BigDecimal balanceDue,
        String closingSummary,
        List<JobTimelineEventDto> timeline,
        Instant createdAt,
        Instant updatedAt,
        Long version
) {
    public record JobDetailIssueDto(
            String issueId,
            IssueCategory category,
            String symptom,
            String privateDetails,
            IssueOutcome outcome,
            String resolution,
            List<String> photoIds
    ) {
    }

    public record JobCardPartDto(
            Long id,
            Long sparePartId,
            String partName,
            String sku,
            int quantityUsed,
            BigDecimal unitPriceAtUse,
            BigDecimal lineTotal,
            Instant addedAt
    ) {
    }

    public record JobTimelineEventDto(
            Long id,
            JobEventType eventType,
            JobStatus status,
            String note,
            boolean internalOnly,
            ActorType actorType,
            String updatedByName,
            Instant changedAt
    ) {
    }
}
