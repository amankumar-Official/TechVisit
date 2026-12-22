package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.job.AvailableJobCardDto;
import com.techvisit.dto.job.JobDetailResponse;
import com.techvisit.dto.job.JobSummaryDto;
import com.techvisit.dto.job.TechnicianRefDto;
import com.techvisit.dto.publicapi.PublicTrackResponse;
import com.techvisit.dto.review.ReviewDtos.Own;
import com.techvisit.dto.review.ReviewDtos.Score;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.User;
import com.techvisit.enums.Role;
import com.techvisit.util.PricingCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Centralizes role-aware and privacy-safe DTO projections across public,
 * technician, and admin endpoints.
 */
@Component
@RequiredArgsConstructor
public class JobMapper {

    private final Clock clock;
    private final TechVisitProperties properties;

    public String formatStaffReference(User technician) {
        if (technician == null || technician.getId() == null) {
            return null;
        }
        return String.format("TV-TECH-%04d", technician.getId());
    }

    public TechnicianRefDto toTechnicianRef(User technician) {
        if (technician == null) {
            return null;
        }
        return new TechnicianRefDto(
                technician.getId(),
                technician.getFullName(),
                formatStaffReference(technician),
                technician.getSpecialty()
        );
    }

    public AvailableJobCardDto toAvailableDto(JobCard job) {
        List<AvailableJobCardDto.AvailableQueueIssueDto> issues = job.getReportedIssues().stream()
                .map(issue -> new AvailableJobCardDto.AvailableQueueIssueDto(issue.category(), issue.symptom(), issue.photoIds()))
                .toList();
        return new AvailableJobCardDto(
                job.getId(),
                job.getJobNumber(),
                job.getDeviceType(),
                job.getDeviceBrandModel(),
                issues,
                job.getArea(),
                job.getCity(),
                job.getVisitStart(),
                job.getVisitEnd(),
                job.getVersion()
        );
    }

    public JobSummaryDto toSummaryDto(JobCard job, Role viewerRole) {
        boolean isAdmin = viewerRole == Role.ADMIN;
        boolean includeTechPrivate = JobStatusPolicy.isActiveAssigned(job.getStatus());
        String contactName = (isAdmin || includeTechPrivate) ? job.getContactName() : null;
        String customerPhone = isAdmin ? job.getCustomer().getPhone() : null;
        Instant now = Instant.now(clock);
        boolean expired = JobStatusPolicy.isExpired(
                job.getStatus(),
                job.getTechnician() != null,
                job.getVisitStart(),
                now
        );
        long earlyStartMinutes = properties.getVisit().getEarlyStartMinutes();
        Instant earliestDepartureTime = JobStatusPolicy.computeEarliestDepartureTime(
                job.getVisitStart(),
                earlyStartMinutes
        );
        boolean canStartTravel = JobStatusPolicy.canStartTravelAt(
                job.getStatus(),
                job.getVisitStart(),
                earlyStartMinutes,
                now
        );

        return new JobSummaryDto(
                job.getId(),
                job.getJobNumber(),
                job.getDeviceType(),
                job.getDeviceBrandModel(),
                job.getStatus(),
                expired,
                canStartTravel,
                earliestDepartureTime,
                job.getArea(),
                job.getCity(),
                job.getVisitStart(),
                job.getVisitEnd(),
                toTechnicianRef(job.getTechnician()),
                contactName,
                customerPhone,
                job.getReportedIssues().size(),
                job.getEstimatedCost(),
                job.getTotalCost(),
                job.getCreatedAt(),
                job.getUpdatedAt(),
                job.getVersion()
        );
    }

    public JobDetailResponse toDetailDto(
            JobCard job,
            List<JobCardPart> parts,
            List<JobStatusHistory> history,
            Role viewerRole
    ) {
        boolean includePrivate = viewerRole == Role.ADMIN || JobStatusPolicy.isActiveAssigned(job.getStatus());
        PricingCalculator.Breakdown billing = PricingCalculator.calculateForJob(job, parts);
        Instant now = Instant.now(clock);
        boolean expired = JobStatusPolicy.isExpired(
                job.getStatus(),
                job.getTechnician() != null,
                job.getVisitStart(),
                now
        );
        boolean canReschedule = expired || (viewerRole == Role.ADMIN && job.getStatus() == com.techvisit.enums.JobStatus.OPEN);
        long earlyStartMinutes = properties.getVisit().getEarlyStartMinutes();
        Instant earliestDepartureTime = JobStatusPolicy.computeEarliestDepartureTime(
                job.getVisitStart(),
                earlyStartMinutes
        );
        boolean canStartTravel = JobStatusPolicy.canStartTravelAt(
                job.getStatus(),
                job.getVisitStart(),
                earlyStartMinutes,
                now
        );

        List<JobDetailResponse.JobDetailIssueDto> issueDtos = job.getReportedIssues().stream()
                .map(issue -> new JobDetailResponse.JobDetailIssueDto(
                        issue.issueId(),
                        issue.category(),
                        issue.symptom(),
                        includePrivate ? issue.privateDetails() : null,
                        issue.outcome(),
                        issue.resolution(),
                        issue.photoIds()
                ))
                .toList();

        List<JobDetailResponse.JobCardPartDto> partDtos = parts.stream()
                .map(part -> new JobDetailResponse.JobCardPartDto(
                        part.getId(),
                        part.getSparePart().getId(),
                        part.getPartNameAtUse(),
                        part.getSkuAtUse(),
                        part.getQuantityUsed(),
                        part.getUnitPriceAtUse(),
                        part.getUnitPriceAtUse()
                                .multiply(BigDecimal.valueOf(part.getQuantityUsed()))
                                .setScale(2, RoundingMode.HALF_UP),
                        part.getAddedAt()
                ))
                .toList();

        List<JobDetailResponse.JobTimelineEventDto> timelineDtos = history.stream()
                .map(evt -> new JobDetailResponse.JobTimelineEventDto(
                        evt.getId(),
                        evt.getEventType(),
                        evt.getStatus(),
                        evt.getNote(),
                        evt.isInternalOnly(),
                        evt.getActorType(),
                        evt.getUpdatedBy() != null ? evt.getUpdatedBy().getFullName() : null,
                        evt.getChangedAt()
                ))
                .toList();

        return new JobDetailResponse(
                job.getId(),
                job.getJobNumber(),
                job.getStatus(),
                expired,
                canReschedule,
                canStartTravel,
                earliestDepartureTime,
                job.getDeviceType(),
                job.getDeviceBrandModel(),
                includePrivate ? job.getSerialOrImei() : null,
                job.getArea(),
                job.getCity(),
                includePrivate ? job.getPostalCode() : null,
                includePrivate ? job.getAddressLine() : null,
                includePrivate ? job.getVisitInstructions() : null,
                includePrivate ? job.getContactName() : null,
                includePrivate ? job.getCustomer().getName() : null,
                includePrivate ? job.getCustomer().getPhone() : null,
                includePrivate ? job.getCustomer().getEmail() : null,
                job.getVisitStart(),
                job.getVisitEnd(),
                job.getAcceptedAt(),
                job.getFirstDepartedAt(),
                job.getCompletedAt(),
                toTechnicianRef(job.getTechnician()),
                issueDtos,
                job.getDiagnosis(),
                job.getEstimatedCost(),
                job.getEstimateApprovedAt(),
                job.getEstimateDecision(),
                partDtos,
                billing.partsSubtotal(),
                billing.laborCharge(),
                job.getTaxPercent(),
                billing.taxAmount(),
                billing.totalCost(),
                billing.advancePaid(),
                billing.balanceDue(),
                job.getClosingSummary(),
                timelineDtos,
                job.getCreatedAt(),
                job.getUpdatedAt(),
                job.getVersion()
        );
    }

    public PublicTrackResponse toPublicTrackDto(
            JobCard job,
            List<JobCardPart> parts,
            List<JobStatusHistory> publicHistory,
            Score score, boolean owner, Own review, String ownerTrackingCode, String quoteApprovalOtp
    ) {
        PricingCalculator.Breakdown billing = PricingCalculator.calculateForJob(job, parts);
        List<JobCardPart> authorizedParts = job.getEstimateApprovedAt() != null ? parts : List.of();
        List<PublicTrackResponse.PublicPartLineDto> partLines = authorizedParts.stream()
                .map(part -> new PublicTrackResponse.PublicPartLineDto(
                        part.getPartNameAtUse(),
                        part.getSkuAtUse(),
                        part.getQuantityUsed(),
                        part.getUnitPriceAtUse(),
                        part.getUnitPriceAtUse()
                                .multiply(BigDecimal.valueOf(part.getQuantityUsed()))
                                .setScale(2, RoundingMode.HALF_UP)
                ))
                .toList();

        PublicTrackResponse.PublicTechnicianDto techDto = job.getTechnician() == null
                ? null
                : new PublicTrackResponse.PublicTechnicianDto(
                        job.getTechnician().getFullName(),
                        formatStaffReference(job.getTechnician()), score
                );

        List<PublicTrackResponse.PublicIssueDto> issues = job.getReportedIssues().stream()
                .map(issue -> new PublicTrackResponse.PublicIssueDto(
                        issue.issueId(),
                        issue.category(),
                        issue.symptom(),
                        issue.outcome(),
                        issue.resolution(),
                        owner ? issue.photoIds() : List.of()
                ))
                .toList();

        List<PublicTrackResponse.PublicTimelineEventDto> timeline = publicHistory.stream()
                .map(evt -> new PublicTrackResponse.PublicTimelineEventDto(
                        evt.getStatus(),
                        evt.getNote(),
                        evt.getChangedAt()
                ))
                .toList();

        boolean canCancel = JobStatusPolicy.canCancelBeforeDeparture(
                job.getStatus(),
                job.getFirstDepartedAt()
        );
        boolean expired = JobStatusPolicy.isExpired(
                job.getStatus(),
                job.getTechnician() != null,
                job.getVisitStart(),
                Instant.now(clock)
        );
        boolean canReschedule = owner && expired;

        return new PublicTrackResponse(
                job.getJobNumber(),
                job.getDeviceType(),
                job.getDeviceBrandModel(),
                job.getStatus(),
                canCancel,
                expired,
                canReschedule,
                job.getVisitStart(),
                job.getVisitEnd(),
                techDto,
                issues,
                job.getEstimatedCost(),
                job.getEstimateApprovedAt(),
                job.getEstimateDecision(),
                job.getClosingSummary(),
                partLines,
                billing.partsSubtotal(),
                billing.laborCharge(),
                billing.subtotal(),
                job.getTaxPercent(),
                billing.taxAmount(),
                billing.totalCost(),
                billing.advancePaid(),
                billing.balanceDue(),
                timeline,
                job.getUpdatedAt(),
                owner ? review : null,
                owner ? ownerTrackingCode : null,
                quoteApprovalOtp,
                job.getVersion()
        );
    }
}
