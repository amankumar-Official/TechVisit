package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.admin.AdminBookingCreatedResponse;
import com.techvisit.dto.admin.AdminCancelJobCardRequest;
import com.techvisit.dto.admin.AdminCreateJobCardRequest;
import com.techvisit.dto.admin.AdminRescheduleRequest;
import com.techvisit.dto.admin.TrackingCodeRotatedResponse;
import com.techvisit.dto.common.PageResponse;
import com.techvisit.dto.job.AcceptJobCardRequest;
import com.techvisit.dto.job.AddJobPartRequest;
import com.techvisit.dto.job.AvailableJobCardDto;
import com.techvisit.dto.job.CloseJobCardRequest;
import com.techvisit.dto.job.JobDetailResponse;
import com.techvisit.dto.job.JobSummaryDto;
import com.techvisit.dto.job.RecordQuoteRequest;
import com.techvisit.dto.job.ReleaseJobCardRequest;
import com.techvisit.dto.job.ReleaseJobCardResponse;
import com.techvisit.dto.job.ScheduleRevisitRequest;
import com.techvisit.dto.job.UpdateIssueOutcomeRequest;
import com.techvisit.dto.job.UpdateJobStatusRequest;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.entity.SparePart;
import com.techvisit.entity.User;
import com.techvisit.enums.ActorType;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.QuoteDecision;
import com.techvisit.enums.Role;
import com.techvisit.exception.BadRequestException;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ForbiddenException;
import com.techvisit.exception.InsufficientStockException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.exception.UnauthorizedException;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.repository.SparePartRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.util.PricingCalculator;
import com.techvisit.util.SensitiveTextValidator;
import com.techvisit.util.ShopWindowUtils;
import com.techvisit.util.TrackingCodeUtils;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class JobCardService {

    private final JobCardRepository jobCardRepository;
    private final JobCardPartRepository jobCardPartRepository;
    private final JobStatusHistoryRepository historyRepository;
    private final SparePartRepository sparePartRepository;
    private final UserRepository userRepository;
    private final BookingCreationService bookingCreationService;
    private final ShopCapacityService shopCapacityService;
    private final JobMapper jobMapper;
    private final TechVisitProperties properties;
    private final TrackingCodeCipher trackingCodeCipher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public PageResponse<AvailableJobCardDto> getAvailableJobs(
            String area,
            DeviceType deviceType,
            int page,
            int size
    ) {
        Pageable pageable = boundedPageable(page, size);
        String cleanArea = trimToNull(area);
        Page<AvailableJobCardDto> mapped = jobCardRepository
                .findAvailableOpenJobs(JobStatus.OPEN, Instant.now(clock), cleanArea, deviceType, pageable)
                .map(jobMapper::toAvailableDto);
        return PageResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    public PageResponse<JobSummaryDto> listJobCards(
            JobStatus status,
            String search,
            Boolean expired,
            int page,
            int size,
            TechVisitUserPrincipal caller
    ) {
        Pageable pageable = boundedPageable(page, size);
        String cleanSearch = trimToNull(search);
        int expiredFilter = expired == null ? 0 : (expired ? 1 : 2);

        Page<JobCard> jobs = caller.getRole() == Role.ADMIN
                ? jobCardRepository.findAllForAdmin(
                        status,
                        cleanSearch,
                        expiredFilter,
                        JobStatus.OPEN,
                        Instant.now(clock),
                        pageable
                )
                : jobCardRepository.findAllForTechnician(
                        caller.getId(),
                        status,
                        cleanSearch,
                        JobStatusPolicy.ACTIVE_ASSIGNED_STATUSES,
                        pageable
                );

        return PageResponse.from(jobs.map(job -> jobMapper.toSummaryDto(job, caller.getRole())));
    }

    @Transactional(readOnly = true)
    public JobDetailResponse getJobCardDetail(Long id, TechVisitUserPrincipal caller) {
        JobCard job = jobCardRepository.findDetailById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job card not found."));
        if (caller.getRole() == Role.TECHNICIAN) {
            requireAssignedTechnician(job, caller);
        }
        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse acceptJobCard(Long id, AcceptJobCardRequest request, TechVisitUserPrincipal caller) {
        User technician = lockActiveUser(caller.getId());
        if (technician.getRole() != Role.TECHNICIAN) {
            throw new ForbiddenException("Only technicians can accept job cards.");
        }

        JobCard job = lockJobCard(id);
        if (job.getStatus() == JobStatus.CANCELLED) {
            throw new ConflictException("This job request was cancelled and is no longer available.");
        }
        if (job.getStatus() != JobStatus.OPEN || job.getTechnician() != null) {
            throw new ConflictException("This job request has already been accepted by another technician.");
        }
        verifyVersion(job, request.version());

        Instant now = Instant.now(clock);
        if (job.getVisitStart().isBefore(now)) {
            throw new ConflictException("Cannot accept a visit window that has already expired.");
        }

        boolean overlap = jobCardRepository.existsOverlappingActiveVisit(
                technician.getId(),
                JobStatusPolicy.ACTIVE_ASSIGNED_STATUSES,
                job.getVisitStart(),
                job.getVisitEnd(),
                job.getId()
        );
        if (overlap) {
            throw new ConflictException("You already have an active visit overlapping this time window.");
        }

        job.setTechnician(technician);
        job.setStatus(JobStatus.ACCEPTED);
        job.setAcceptedAt(now);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.ACCEPTED,
                JobStatus.ACCEPTED,
                "Accepted by technician " + technician.getFullName() + ".",
                false,
                ActorType.TECHNICIAN,
                technician,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public ReleaseJobCardResponse releaseJobCard(
            Long id,
            ReleaseJobCardRequest request,
            TechVisitUserPrincipal caller
    ) {
        JobCard job = lockJobCard(id);
        boolean isAdmin = caller.getRole() == Role.ADMIN;
        if (!isAdmin) {
            requireAssignedTechnician(job, caller);
        }
        verifyVersion(job, request.version());

        if (job.getStatus() != JobStatus.ACCEPTED || job.getFirstDepartedAt() != null) {
            throw new ConflictException(
                    "Job card can only be released while in ACCEPTED status prior to first departure.");
        }

        String cleanReason = trimToNull(request.reason());
        if (cleanReason != null) {
            SensitiveTextValidator.assertNoContactLeak(cleanReason, "reason");
        }

        User actor = loadActor(caller.getId());
        Instant now = Instant.now(clock);
        job.setTechnician(null);
        job.setAcceptedAt(null);
        clearQuoteOtp(job);
        job.setStatus(JobStatus.OPEN);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        String note = cleanReason == null
                ? "Visit returned to open technician queue."
                : "Visit returned to open technician queue: " + cleanReason;
        appendHistory(
                job,
                JobEventType.RELEASED,
                JobStatus.OPEN,
                note,
                false,
                isAdmin ? ActorType.ADMIN : ActorType.TECHNICIAN,
                actor,
                now
        );

        return new ReleaseJobCardResponse(job.getJobNumber(), job.getStatus());
    }

    @Transactional
    public JobDetailResponse updateJobStatus(
            Long id,
            UpdateJobStatusRequest request,
            TechVisitUserPrincipal caller
    ) {
        User technician = lockActiveUser(caller.getId());
        JobCard job = lockJobCard(id);
        requireAssignedTechnician(job, caller);
        verifyVersion(job, request.version());

        JobStatus current = job.getStatus();
        JobStatus target = request.status();
        if (!JobStatusPolicy.canPatchStatus(current, target)) {
            throw new ConflictException(
                    "Invalid status transition from " + current + " to " + target + " via status update.");
        }

        if (current != target && JobStatusPolicy.CONCURRENT_IN_FIELD_STATUSES.contains(target)) {
            boolean hasOtherInField = jobCardRepository.existsOtherVisitInStatusIn(
                    technician.getId(),
                    JobStatusPolicy.CONCURRENT_IN_FIELD_STATUSES,
                    job.getId()
            );
            if (hasOtherInField) {
                throw new ConflictException(
                        "You already have another visit actively in progress (on the way, on site, or in repair).");
            }
        }

        boolean internalOnly = Boolean.TRUE.equals(request.internalOnly());
        String cleanNote = trimToNull(request.note());
        if (!internalOnly && cleanNote != null) {
            SensitiveTextValidator.assertNoContactLeak(cleanNote, "note");
        }

        boolean laborUpdated = false;
        boolean laborProvided = request.laborCharge() != null;
        if (laborProvided) {
            if (current != JobStatus.IN_REPAIR) {
                throw new ConflictException("Labor charge can only be updated while the job is IN_REPAIR.");
            }
            BigDecimal newLabor = PricingCalculator.scale2(request.laborCharge());
            if (newLabor.compareTo(job.getLaborCharge()) != 0) {
                job.setLaborCharge(newLabor);
                recalculateJobTotals(job);
                assertWithinApprovedEstimate(job);
                laborUpdated = true;
            }
        }

        if (current == target && !laborUpdated && cleanNote == null) {
            return loadJobDetail(job, caller.getRole());
        }
        if (current == target && !laborUpdated && cleanNote != null
                && isDuplicateLatestEvent(
                        job.getId(),
                        laborProvided ? JobEventType.LABOR_UPDATED : JobEventType.STATUS_CHANGED,
                        target,
                        cleanNote,
                        internalOnly
                )) {
            return loadJobDetail(job, caller.getRole());
        }

        Instant now = Instant.now(clock);

        if (current == JobStatus.ACCEPTED && target == JobStatus.ON_THE_WAY) {
            long earlyStartMinutes = properties.getVisit().getEarlyStartMinutes();
            Instant earliestDeparture = JobStatusPolicy.computeEarliestDepartureTime(
                    job.getVisitStart(),
                    earlyStartMinutes
            );
            if (earliestDeparture != null && now.isBefore(earliestDeparture)) {
                DateTimeFormatter departureFmt = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a z", Locale.ENGLISH)
                        .withZone(properties.getShop().getTimeZone());
                throw new ConflictException(
                        "Too early to start travel. You can start travelling at "
                                + departureFmt.format(earliestDeparture)
                                + ", " + earlyStartMinutes + " minutes before your scheduled visit.");
            }
        }

        if (target == JobStatus.ON_THE_WAY && job.getFirstDepartedAt() == null) {
            job.setFirstDepartedAt(now);
        }
        if (target == JobStatus.ON_SITE && current != JobStatus.ON_SITE) {
            issueQuoteOtp(job);
        } else if (target == JobStatus.WAITING_FOR_PARTS) {
            clearQuoteOtp(job);
        }

        boolean statusChanged = current != target;
        job.setStatus(target);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        if (laborUpdated && !statusChanged) {
            String noteText = cleanNote != null
                    ? cleanNote
                    : "Updated labor charge to INR " + job.getLaborCharge() + ".";
            appendHistory(job, JobEventType.LABOR_UPDATED, target, noteText, internalOnly, ActorType.TECHNICIAN, technician, now);
        } else if (statusChanged || cleanNote != null) {
            if (laborUpdated) {
                appendHistory(
                        job,
                        JobEventType.LABOR_UPDATED,
                        target,
                        "Updated labor charge to INR " + job.getLaborCharge() + ".",
                        internalOnly,
                        ActorType.TECHNICIAN,
                        technician,
                        now
                );
            }
            if (internalOnly && statusChanged) {
                if (cleanNote != null) {
                    appendHistory(job, JobEventType.STATUS_CHANGED, target, cleanNote, true, ActorType.TECHNICIAN, technician, now);
                }
                appendHistory(job, JobEventType.STATUS_CHANGED, target, defaultStatusNote(target), false, ActorType.TECHNICIAN, technician, now);
            } else {
                String noteText = cleanNote != null ? cleanNote : defaultStatusNote(target);
                appendHistory(job, JobEventType.STATUS_CHANGED, target, noteText, internalOnly, ActorType.TECHNICIAN, technician, now);
            }
        }

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse recordQuote(
            Long id,
            RecordQuoteRequest request,
            TechVisitUserPrincipal caller
    ) {
        JobCard job = lockJobCard(id);
        requireAssignedTechnician(job, caller);
        verifyVersion(job, request.version());

        if (job.getStatus() != JobStatus.ON_SITE && job.getStatus() != JobStatus.IN_REPAIR) {
            throw new ConflictException("Quote can only be recorded while the technician is ON_SITE or IN_REPAIR.");
        }

        User technician = loadActor(caller.getId());
        Instant now = Instant.now(clock);
        String cleanDiagnosis = request.diagnosis().trim();
        BigDecimal scaledEstimate = PricingCalculator.scale2(request.estimatedCost());
        boolean sameRecordedQuote = job.getEstimateDecision() == request.decision()
                && Objects.equals(job.getDiagnosis(), cleanDiagnosis)
                && job.getEstimatedCost() != null
                && job.getEstimatedCost().compareTo(scaledEstimate) == 0;
        boolean wouldTransitionStatus =
                job.getStatus() == JobStatus.ON_SITE && request.decision() == QuoteDecision.APPROVED;
        if (sameRecordedQuote && !wouldTransitionStatus) {
            return loadJobDetail(job, caller.getRole());
        }

        boolean hasExistingApproval = job.getEstimateApprovedAt() != null;
        boolean isRevision = hasExistingApproval || job.getStatus() == JobStatus.IN_REPAIR;
        boolean resumingAlreadyApprovedScope =
                hasExistingApproval && sameRecordedQuote && request.decision() == QuoteDecision.APPROVED;

        String quoteNote;
        if (request.decision() == QuoteDecision.APPROVED) {
            if (!resumingAlreadyApprovedScope) {
                verifyCustomerOtp(job, request.approvalOtp(), "approvalOtp", "quote approval");
            }
            recalculateJobTotals(job);
            if (scaledEstimate.compareTo(job.getTotalCost()) < 0) {
                throw new ConflictException(
                        "Approved estimate (INR " + scaledEstimate
                                + ") cannot be lower than charges already incurred (INR " + job.getTotalCost() + ").");
            }
            job.setDiagnosis(cleanDiagnosis);
            job.setEstimatedCost(scaledEstimate);
            job.setEstimateDecision(QuoteDecision.APPROVED);
            job.setEstimateApprovedAt(now);
            if (job.getStatus() == JobStatus.ON_SITE) {
                job.setStatus(JobStatus.IN_REPAIR);
            }
            if (!resumingAlreadyApprovedScope || job.getQuoteOtpHash() == null) {
                // Rotate/issue active completion OTP so used fee-approval OTP cannot be replayed.
                issueQuoteOtp(job);
            }
            quoteNote = resumingAlreadyApprovedScope
                    ? "Technician resumed work under previously approved estimate (max INR " + scaledEstimate + ")."
                    : isRevision
                            ? "Technician recorded customer approval of revised estimate (max INR " + scaledEstimate + ")."
                            : "Technician recorded customer approval of repair estimate (max INR " + scaledEstimate + ").";
        } else if (hasExistingApproval) {
            // A declined revision—whether during IN_REPAIR or ON_SITE on a return visit—preserves the prior approved cap and charges.
            quoteNote = "Technician recorded customer decline of revised estimate (INR " + scaledEstimate
                    + "); retaining prior approved limit of INR " + job.getEstimatedCost() + ".";
            if (isDuplicateLatestEvent(job.getId(), JobEventType.QUOTE_RECORDED, job.getStatus(), quoteNote, false)) {
                return loadJobDetail(job, caller.getRole());
            }
        } else {
            job.setDiagnosis(cleanDiagnosis);
            job.setEstimatedCost(scaledEstimate);
            job.setEstimateDecision(QuoteDecision.DECLINED);
            job.setEstimateApprovedAt(null);
            quoteNote = "Technician recorded customer decline of initial repair estimate (INR " + scaledEstimate + ").";
        }

        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.QUOTE_RECORDED,
                job.getStatus(),
                quoteNote,
                false,
                ActorType.TECHNICIAN,
                technician,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse updateIssueOutcome(
            Long id,
            String issueId,
            UpdateIssueOutcomeRequest request,
            TechVisitUserPrincipal caller
    ) {
        JobCard job = lockJobCard(id);
        requireAssignedTechnician(job, caller);
        verifyVersion(job, request.version());

        if (job.getStatus() != JobStatus.IN_REPAIR) {
            throw new ConflictException("Issue outcomes can only be updated while the job is IN_REPAIR.");
        }

        if (request.outcome() == IssueOutcome.PENDING) {
            throw new BadRequestException(
                    "Issue outcome must be FIXED or UNRESOLVED.",
                    Map.of("outcome", "Select FIXED or UNRESOLVED for this reported issue.")
            );
        }

        String cleanResolution = trimToNull(request.resolution());
        if (request.outcome() == IssueOutcome.UNRESOLVED && cleanResolution == null) {
            throw new BadRequestException(
                    "Provide a reason or next step when marking an issue UNRESOLVED.",
                    Map.of("resolution", "Reason or next step is required for unresolved issues.")
            );
        }
        if (cleanResolution != null) {
            SensitiveTextValidator.assertNoContactLeak(cleanResolution, "resolution");
        }

        List<ReportedIssue> currentIssues = job.getReportedIssues();
        List<ReportedIssue> updatedIssues = new ArrayList<>(currentIssues.size());
        boolean found = false;
        boolean changed = false;
        ReportedIssue updatedTarget = null;
        for (ReportedIssue issue : currentIssues) {
            if (issue.issueId().equals(issueId)) {
                found = true;
                changed = issue.outcome() != request.outcome()
                        || !Objects.equals(issue.resolution(), cleanResolution);
                updatedTarget = changed ? issue.withOutcome(request.outcome(), cleanResolution) : issue;
                updatedIssues.add(updatedTarget);
            } else {
                updatedIssues.add(issue);
            }
        }
        if (!found) {
            throw new ResourceNotFoundException("Reported issue not found on this job card.");
        }
        if (!changed) {
            return loadJobDetail(job, caller.getRole());
        }

        User technician = loadActor(caller.getId());
        Instant now = Instant.now(clock);
        job.setReportedIssues(updatedIssues);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        String note = "Marked " + updatedTarget.category() + " issue as " + updatedTarget.outcome()
                + (cleanResolution != null ? ": " + cleanResolution : ".");
        appendHistory(
                job,
                JobEventType.ISSUE_UPDATED,
                job.getStatus(),
                note,
                false,
                ActorType.TECHNICIAN,
                technician,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse addPart(
            Long id,
            String idempotencyKeyHeader,
            AddJobPartRequest request,
            TechVisitUserPrincipal caller
    ) {
        String requestKey = parseIdempotencyKey(idempotencyKeyHeader);
        JobCard job = lockJobCard(id);
        requireAssignedTechnician(job, caller);

        var existingOpt = jobCardPartRepository.findByJobCardIdAndRequestKey(job.getId(), requestKey);
        if (existingOpt.isPresent()) {
            JobCardPart existing = existingOpt.get();
            if (!Objects.equals(existing.getSparePart().getId(), request.sparePartId())
                    || existing.getQuantityUsed() != request.quantityUsed()) {
                throw new ConflictException(
                        "Idempotency-Key has already been used with a different spare part or quantity.");
            }
            return loadJobDetail(job, caller.getRole());
        }

        if (job.getStatus() != JobStatus.IN_REPAIR) {
            throw new ConflictException("Spare parts can only be added while the job is IN_REPAIR.");
        }

        SparePart sparePart = sparePartRepository.findByIdForUpdate(request.sparePartId())
                .orElseThrow(() -> new ResourceNotFoundException("Spare part not found."));

        int qty = request.quantityUsed();
        if (sparePart.getStockQuantity() < qty) {
            throw new InsufficientStockException(
                    "Insufficient stock for " + sparePart.getPartName()
                            + " (requested " + qty + ", available " + sparePart.getStockQuantity() + ").");
        }

        User technician = loadActor(caller.getId());
        Instant now = Instant.now(clock);

        sparePart.setStockQuantity(sparePart.getStockQuantity() - qty);
        sparePartRepository.saveAndFlush(sparePart);

        JobCardPart line = new JobCardPart();
        line.setJobCard(job);
        line.setSparePart(sparePart);
        line.setQuantityUsed(qty);
        line.setUnitPriceAtUse(sparePart.getUnitPrice());
        line.setPartNameAtUse(sparePart.getPartName());
        line.setSkuAtUse(sparePart.getSku());
        line.setAddedAt(now);
        line.setRequestKey(requestKey);
        jobCardPartRepository.saveAndFlush(line);

        recalculateJobTotals(job);
        assertWithinApprovedEstimate(job);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.PART_ADDED,
                job.getStatus(),
                "Added " + qty + "x " + sparePart.getPartName() + " (" + sparePart.getSku() + ").",
                false,
                ActorType.TECHNICIAN,
                technician,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse scheduleRevisit(
            Long id,
            ScheduleRevisitRequest request,
            TechVisitUserPrincipal caller
    ) {
        ShopWindowUtils.SlotWindow window = ShopWindowUtils.validateFutureShopWindow(
                request.visitStart(),
                properties.getShop().getTimeZone(),
                clock
        );

        List<User> activeTechnicians = shopCapacityService.lockActiveTechnicians();
        User technician = activeTechnicians.stream()
                .filter(u -> Objects.equals(u.getId(), caller.getId()))
                .findFirst()
                .orElseGet(() -> lockActiveUser(caller.getId()));

        JobCard job = lockJobCard(id);
        requireAssignedTechnician(job, caller);
        verifyVersion(job, request.version());

        boolean eligible = job.getStatus() == JobStatus.WAITING_FOR_PARTS
                || job.getStatus() == JobStatus.IN_REPAIR
                || job.getStatus() == JobStatus.UNRESOLVED
                || (job.getStatus() == JobStatus.ACCEPTED && job.getFirstDepartedAt() != null);
        if (!eligible) {
            throw new ConflictException(
                    "Revisit window can only be scheduled while IN_REPAIR, WAITING_FOR_PARTS, UNRESOLVED, or on an active return visit.");
        }

        String cleanNote = trimToNull(request.note());
        if (cleanNote != null) {
            SensitiveTextValidator.assertNoContactLeak(cleanNote, "note");
        }
        if (job.getStatus() == JobStatus.ACCEPTED
                && Objects.equals(job.getVisitStart(), window.visitStart())
                && Objects.equals(job.getVisitEnd(), window.visitEnd())
                && cleanNote == null) {
            return loadJobDetail(job, caller.getRole());
        }

        shopCapacityService.assertWindowHasCapacity(
                activeTechnicians.size(),
                window.visitStart(),
                window.visitEnd(),
                job.getId()
        );

        boolean overlap = jobCardRepository.existsOverlappingActiveVisit(
                technician.getId(),
                JobStatusPolicy.ACTIVE_ASSIGNED_STATUSES,
                window.visitStart(),
                window.visitEnd(),
                job.getId()
        );
        if (overlap) {
            throw new ConflictException("You already have an active visit overlapping the selected revisit window.");
        }

        ZoneId shopZone = properties.getShop().getTimeZone();
        DateTimeFormatter windowFmt = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm").withZone(shopZone);
        String priorWindow = windowFmt.format(job.getVisitStart()) + " - " + windowFmt.format(job.getVisitEnd());
        String nextWindow = windowFmt.format(window.visitStart()) + " - " + windowFmt.format(window.visitEnd());

        Instant now = Instant.now(clock);
        job.setVisitStart(window.visitStart());
        job.setVisitEnd(window.visitEnd());
        job.setCompletedAt(null);
        job.setClosingSummary(null);
        clearQuoteOtp(job);
        job.setStatus(JobStatus.ACCEPTED);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        String historyNote = "Prior visit (" + priorWindow + ") rescheduled to " + nextWindow
                + (cleanNote != null ? ": " + cleanNote : ".");
        appendHistory(
                job,
                JobEventType.RESCHEDULED,
                JobStatus.ACCEPTED,
                historyNote,
                false,
                ActorType.TECHNICIAN,
                technician,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse closeJobCard(
            Long id,
            CloseJobCardRequest request,
            TechVisitUserPrincipal caller
    ) {
        JobCard job = lockJobCard(id);
        requireAssignedTechnician(job, caller);
        verifyVersion(job, request.version());

        String cleanSummary = request.summary().trim();
        SensitiveTextValidator.assertNoContactLeak(cleanSummary, "summary");

        JobStatus current = job.getStatus();
        JobStatus targetStatus;
        if (current == JobStatus.IN_REPAIR) {
            boolean hasPending = job.getReportedIssues().stream()
                    .anyMatch(issue -> issue.outcome() == IssueOutcome.PENDING);
            if (hasPending) {
                throw new ConflictException(
                        "All reported issues must be marked FIXED or UNRESOLVED before closing an in-repair visit.");
            }
            boolean allFixed = job.getReportedIssues().stream()
                    .allMatch(issue -> issue.outcome() == IssueOutcome.FIXED);
            targetStatus = allFixed ? JobStatus.COMPLETED : JobStatus.UNRESOLVED;
        } else if (current == JobStatus.ON_THE_WAY
                || current == JobStatus.ON_SITE
                || current == JobStatus.WAITING_FOR_PARTS) {
            List<ReportedIssue> unresolvedIssues = job.getReportedIssues().stream()
                    .map(issue -> issue.outcome() == IssueOutcome.PENDING
                            ? issue.withOutcome(IssueOutcome.UNRESOLVED, cleanSummary)
                            : issue)
                    .toList();
            job.setReportedIssues(unresolvedIssues);
            targetStatus = JobStatus.UNRESOLVED;
        } else {
            throw new ConflictException("Job card cannot be closed from status " + current + ".");
        }

        if (targetStatus == JobStatus.COMPLETED) {
            verifyCustomerOtp(job, request.completionOtp(), "completionOtp", "work completion");
        }

        User technician = loadActor(caller.getId());
        Instant now = Instant.now(clock);

        if (job.getEstimateApprovedAt() == null) {
            job.setLaborCharge(BigDecimal.ZERO.setScale(2));
            job.setTotalCost(BigDecimal.ZERO.setScale(2));
        } else {
            recalculateJobTotals(job);
        }
        job.setClosingSummary(cleanSummary);
        clearQuoteOtp(job);
        job.setStatus(targetStatus);
        job.setCompletedAt(now);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.CLOSED,
                targetStatus,
                cleanSummary,
                false,
                ActorType.TECHNICIAN,
                technician,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    public AdminBookingCreatedResponse createJobCardByAdmin(
            AdminCreateJobCardRequest request,
            TechVisitUserPrincipal caller
    ) {
        User admin = loadActor(caller.getId());
        BookingCreationService.BookingResult result = bookingCreationService.createBooking(
                new BookingCreationService.BookingCommand(
                        request.name(),
                        request.phone(),
                        request.email(),
                        request.deviceType(),
                        request.deviceBrandModel(),
                        request.serialOrImei(),
                        request.reportedIssues(),
                        request.area(),
                        request.city(),
                        request.postalCode(),
                        request.addressLine(),
                        request.visitInstructions(),
                        request.visitStart(),
                        request.advancePaid(),
                        request.taxPercent(),
                        ActorType.ADMIN,
                        admin
                )
        );
        return new AdminBookingCreatedResponse(
                result.jobId(),
                result.jobNumber(),
                result.trackingCode(),
                result.status(),
                result.visitStart(),
                result.visitEnd()
        );
    }

    @Transactional
    public JobDetailResponse cancelJobCardByAdmin(
            Long id,
            AdminCancelJobCardRequest request,
            TechVisitUserPrincipal caller
    ) {
        JobCard job = lockJobCard(id);
        verifyVersion(job, request.version());

        boolean cancellable = JobStatusPolicy.canCancelBeforeDeparture(
                job.getStatus(),
                job.getFirstDepartedAt()
        );
        if (!cancellable) {
            throw new ConflictException(
                    "Job card can only be cancelled while OPEN or ACCEPTED prior to technician departure.");
        }

        String cleanReason = trimToNull(request.reason());
        if (cleanReason != null) {
            SensitiveTextValidator.assertNoContactLeak(cleanReason, "reason");
        } else {
            cleanReason = "Cancelled by service desk admin.";
        }

        User admin = loadActor(caller.getId());
        Instant now = Instant.now(clock);
        clearQuoteOtp(job);
        job.setStatus(JobStatus.CANCELLED);
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.CANCELLED,
                JobStatus.CANCELLED,
                cleanReason,
                false,
                ActorType.ADMIN,
                admin,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public JobDetailResponse rescheduleJobCardByAdmin(
            Long id,
            AdminRescheduleRequest request,
            TechVisitUserPrincipal caller
    ) {
        ShopWindowUtils.SlotWindow window = ShopWindowUtils.validateFutureShopWindow(
                request.visitStart(),
                properties.getShop().getTimeZone(),
                clock
        );

        List<User> activeTechnicians = shopCapacityService.lockActiveTechnicians();
        JobCard job = lockJobCard(id);
        verifyVersion(job, request.version());

        if (job.getStatus() != JobStatus.OPEN) {
            throw new ConflictException("Only OPEN job cards can be rescheduled by admin.");
        }

        if (Objects.equals(job.getVisitStart(), window.visitStart())
                && Objects.equals(job.getVisitEnd(), window.visitEnd())) {
            return loadJobDetail(job, caller.getRole());
        }

        shopCapacityService.assertWindowHasCapacity(
                activeTechnicians.size(),
                window.visitStart(),
                window.visitEnd(),
                job.getId()
        );

        User admin = loadActor(caller.getId());
        Instant now = Instant.now(clock);
        job.setVisitStart(window.visitStart());
        job.setVisitEnd(window.visitEnd());
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.RESCHEDULED,
                JobStatus.OPEN,
                "Visit window rescheduled by admin.",
                false,
                ActorType.ADMIN,
                admin,
                now
        );

        return loadJobDetail(job, caller.getRole());
    }

    @Transactional
    public TrackingCodeRotatedResponse rotateTrackingCode(Long id, TechVisitUserPrincipal caller) {
        JobCard job = lockJobCard(id);
        User admin = loadActor(caller.getId());
        Instant now = Instant.now(clock);

        String newRawCode = TrackingCodeUtils.generateTrackingCode();
        job.setTrackingCodeHash(TrackingCodeUtils.sha256Hex(newRawCode));
        job.setTrackingCodeEncrypted(trackingCodeCipher.encrypt(newRawCode));
        job.setUpdatedAt(now);
        job = jobCardRepository.saveAndFlush(job);

        appendHistory(
                job,
                JobEventType.TRACKING_CODE_ROTATED,
                job.getStatus(),
                "Tracking code rotated by " + admin.getFullName() + ".",
                true,
                ActorType.ADMIN,
                admin,
                now
        );

        return new TrackingCodeRotatedResponse(job.getJobNumber(), newRawCode);
    }

    private JobCard lockJobCard(Long id) {
        return jobCardRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job card not found."));
    }

    private User lockActiveUser(Long userId) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new UnauthorizedException("User account not found."));
        if (!user.isActive()) {
            throw new UnauthorizedException("User account is inactive.");
        }
        return user;
    }

    private User loadActor(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User account not found."));
    }

    private void requireAssignedTechnician(JobCard job, TechVisitUserPrincipal caller) {
        if (job.getTechnician() == null || !Objects.equals(job.getTechnician().getId(), caller.getId())) {
            throw new ForbiddenException("Only the assigned technician can access or update this job card.");
        }
    }

    private void verifyVersion(JobCard job, Long expectedVersion) {
        if (!Objects.equals(job.getVersion(), expectedVersion)) {
            throw new ConflictException("This job card was updated concurrently. Refresh and try again.");
        }
    }

    private void recalculateJobTotals(JobCard job) {
        List<JobCardPart> parts = jobCardPartRepository.findByJobCardIdOrderByAddedAtAscIdAsc(job.getId());
        PricingCalculator.Breakdown breakdown = PricingCalculator.calculateForJob(job, parts);
        job.setLaborCharge(breakdown.laborCharge());
        job.setTotalCost(breakdown.totalCost());
    }

    private void assertWithinApprovedEstimate(JobCard job) {
        if (job.getEstimateDecision() == QuoteDecision.APPROVED
                && job.getEstimatedCost() != null
                && job.getTotalCost().compareTo(job.getEstimatedCost()) > 0) {
            throw new ConflictException(
                    "Updated total (INR " + job.getTotalCost()
                            + ") exceeds the approved estimate cap (INR " + job.getEstimatedCost()
                            + "). Record a revised quote approval before proceeding.");
        }
    }

    private JobDetailResponse loadJobDetail(JobCard job, Role viewerRole) {
        JobCard hydrated = jobCardRepository.findDetailById(job.getId()).orElse(job);
        List<JobCardPart> parts = jobCardPartRepository.findByJobCardIdOrderByAddedAtAscIdAsc(job.getId());
        List<JobStatusHistory> history = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(job.getId());
        return jobMapper.toDetailDto(hydrated, parts, history, viewerRole);
    }

    private void appendHistory(
            JobCard job,
            JobEventType eventType,
            JobStatus status,
            String note,
            boolean internalOnly,
            ActorType actorType,
            User actor,
            Instant changedAt
    ) {
        JobStatusHistory history = new JobStatusHistory();
        history.setJobCard(job);
        history.setEventType(eventType);
        history.setStatus(status);
        history.setNote(note);
        history.setInternalOnly(internalOnly);
        history.setActorType(actorType);
        history.setUpdatedBy(actor);
        history.setChangedAt(changedAt);
        historyRepository.save(history);
    }

    private String parseIdempotencyKey(String header) {
        if (header == null || header.isBlank() || header.trim().length() > 64) {
            throw new BadRequestException(
                    "Idempotency-Key header is required and must be a valid UUID.",
                    Map.of("Idempotency-Key", "Provide a valid UUID in the Idempotency-Key header.")
            );
        }
        try {
            return UUID.fromString(header.trim()).toString();
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "Idempotency-Key header must be a valid UUID.",
                    Map.of("Idempotency-Key", "Invalid UUID format.")
            );
        }
    }

    private Pageable boundedPageable(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageRequest.of(safePage, safeSize);
    }

    private String defaultStatusNote(JobStatus target) {
        return switch (target) {
            case ON_THE_WAY -> "Technician is on the way to the customer location.";
            case ON_SITE -> "Technician has arrived on site.";
            case WAITING_FOR_PARTS -> "Repair paused while waiting for spare parts.";
            case IN_REPAIR -> "Repair work in progress.";
            default -> "Status updated to " + target + ".";
        };
    }

    private boolean isDuplicateLatestEvent(
            Long jobId,
            JobEventType eventType,
            JobStatus status,
            String note,
            boolean internalOnly
    ) {
        List<JobStatusHistory> events = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(jobId);
        if (events.isEmpty()) {
            return false;
        }
        JobStatusHistory last = events.getLast();
        return last.getEventType() == eventType
                && last.getStatus() == status
                && last.isInternalOnly() == internalOnly
                && Objects.equals(last.getNote(), note);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void issueQuoteOtp(JobCard job) {
        String rawOtp = TrackingCodeUtils.generateQuoteApprovalOtp();
        job.setQuoteOtpHash(TrackingCodeUtils.sha256Hex(rawOtp));
        job.setQuoteOtpEncrypted(trackingCodeCipher.encrypt(rawOtp));
    }

    private void clearQuoteOtp(JobCard job) {
        job.setQuoteOtpHash(null);
        job.setQuoteOtpEncrypted(null);
    }

    private void verifyCustomerOtp(JobCard job, String rawOtp, String fieldKey, String stageLabel) {
        String cleanOtp = rawOtp == null ? "" : rawOtp.trim();
        if (!cleanOtp.matches("\\d{6}")) {
            throw new BadRequestException(
                    "Enter the 6-digit " + stageLabel + " OTP shared by the customer.",
                    Map.of(fieldKey, "Enter the 6-digit numeric " + stageLabel + " OTP shown on the customer's page.")
            );
        }
        if (!TrackingCodeUtils.matches(cleanOtp, job.getQuoteOtpHash())) {
            throw new BadRequestException(
                    "Customer " + stageLabel + " OTP does not match. Ask the customer for the active 6-digit OTP.",
                    Map.of(fieldKey, "Invalid customer " + stageLabel + " OTP.")
            );
        }
    }
}
