package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.customer.CustomerPaymentRequest;
import com.techvisit.dto.customer.CustomerProfileResponse;
import com.techvisit.dto.customer.CustomerRescheduleRequest;
import com.techvisit.dto.publicapi.CancelBookingRequest;
import com.techvisit.dto.publicapi.PublicTrackResponse;
import com.techvisit.dto.review.ReviewDtos.Score;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.User;
import com.techvisit.enums.ActorType;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.util.PricingCalculator;
import com.techvisit.util.ShopWindowUtils;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provides authenticated customer self-service operations scoped strictly to the signed-in customer account.
 */
@Service
@RequiredArgsConstructor
public class CustomerPortalService {

    private static final String BOOKING_NOT_FOUND = "Repair request was not found.";

    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final JobCardRepository jobCardRepository;
    private final JobCardPartRepository jobCardPartRepository;
    private final JobStatusHistoryRepository historyRepository;
    private final PublicBookingService publicBookingService;
    private final ShopCapacityService shopCapacityService;
    private final JobMapper jobMapper;
    private final ReviewService reviews;
    private final TechVisitProperties properties;
    private final TrackingCodeCipher trackingCodeCipher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public CustomerProfileResponse getProfile(TechVisitUserPrincipal caller) {
        Customer customer = customerRepository.findByUserId(caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer profile was not found."));
        String email = (customer.getEmail() != null && !customer.getEmail().isBlank())
                ? customer.getEmail()
                : caller.getEmail();
        return new CustomerProfileResponse(caller.getFullName(), customer.getPhone(), email);
    }

    @Transactional(readOnly = true)
    public List<PublicTrackResponse> listMyBookings(TechVisitUserPrincipal caller) {
        List<JobCard> jobs = jobCardRepository.findAllByCustomerUserIdOrderByCreatedAtDesc(caller.getId());
        if (jobs.isEmpty()) {
            return List.of();
        }
        List<Long> jobIds = jobs.stream().map(JobCard::getId).toList();
        Map<Long, List<JobCardPart>> partsByJobId = jobCardPartRepository
                .findByJobCardIdInOrderByAddedAtAscIdAsc(jobIds)
                .stream()
                .collect(Collectors.groupingBy(part -> part.getJobCard().getId()));
        Map<Long, List<JobStatusHistory>> historyByJobId = historyRepository
                .findByJobCardIdInAndInternalOnlyFalseOrderByChangedAtAscIdAsc(jobIds)
                .stream()
                .collect(Collectors.groupingBy(evt -> evt.getJobCard().getId()));

        var ownReviews = reviews.forJobs(jobIds);
        var ratings = reviews.scores(jobs.stream().filter(job -> job.getTechnician() != null)
                .map(job -> job.getTechnician().getId()).distinct().toList());
        return jobs.stream()
                .map(job -> jobMapper.toPublicTrackDto(
                        job,
                        partsByJobId.getOrDefault(job.getId(), List.of()),
                        historyByJobId.getOrDefault(job.getId(), List.of()),
                        job.getTechnician() == null ? Score.EMPTY
                                : ratings.getOrDefault(job.getTechnician().getId(), Score.EMPTY),
                        true,
                        ownReviews.get(job.getId()),
                        trackingCodeCipher.decrypt(job.getTrackingCodeEncrypted()),
                        publicBookingService.resolveActiveQuoteOtp(job)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public PublicTrackResponse getMyBooking(String jobNumber, TechVisitUserPrincipal caller) {
        String normalizedJobNumber = jobNumber == null ? "" : jobNumber.trim().toUpperCase();
        JobCard job = jobCardRepository.findDetailByJobNumberAndCustomerUserId(normalizedJobNumber, caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        return publicBookingService.loadPublicTrackResponse(job, true);
    }

    @Transactional
    public PublicTrackResponse cancelMyBooking(
            String jobNumber,
            CancelBookingRequest request,
            TechVisitUserPrincipal caller
    ) {
        String normalizedJobNumber = jobNumber == null ? "" : jobNumber.trim().toUpperCase();
        JobCard ownedJob = jobCardRepository.findDetailByJobNumberAndCustomerUserId(normalizedJobNumber, caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        JobCard locked = jobCardRepository.findByIdForUpdate(ownedJob.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        User actor = userRepository.getReferenceById(caller.getId());
        return publicBookingService.cancelLockedJob(locked, request, actor);
    }

    @Transactional
    public PublicTrackResponse rescheduleMyBooking(
            String jobNumber,
            CustomerRescheduleRequest request,
            TechVisitUserPrincipal caller
    ) {
        ZoneId shopZone = properties.getShop().getTimeZone();
        ShopWindowUtils.SlotWindow window = ShopWindowUtils.validateFutureShopWindow(
                request.visitStart(),
                shopZone,
                clock
        );

        // Maintain consistent global lock ordering: technicians first, then job card.
        List<User> activeTechnicians = shopCapacityService.lockActiveTechnicians();

        String normalizedJobNumber = jobNumber == null ? "" : jobNumber.trim().toUpperCase(Locale.ROOT);
        JobCard ownedJob = jobCardRepository.findDetailByJobNumberAndCustomerUserId(normalizedJobNumber, caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        JobCard locked = jobCardRepository.findByIdForUpdate(ownedJob.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));

        if (locked.getCustomer().getUser() == null
                || !Objects.equals(locked.getCustomer().getUser().getId(), caller.getId())) {
            throw new ResourceNotFoundException(BOOKING_NOT_FOUND);
        }

        if (request.version() != null && !Objects.equals(locked.getVersion(), request.version())) {
            throw new ConflictException("This booking was updated concurrently. Refresh and try again.");
        }

        if (locked.getStatus() != JobStatus.OPEN || locked.getTechnician() != null) {
            throw new ConflictException("Only unassigned open bookings whose visit window passed can be rescheduled.");
        }

        Instant now = Instant.now(clock);
        if (!JobStatusPolicy.isExpired(locked.getStatus(), locked.getTechnician() != null, locked.getVisitStart(), now)) {
            throw new ConflictException("Only missed visits past their scheduled start time can be rescheduled here.");
        }

        shopCapacityService.assertWindowHasCapacity(
                activeTechnicians.size(),
                window.visitStart(),
                window.visitEnd(),
                locked.getId()
        );

        DateTimeFormatter windowFmt = DateTimeFormatter.ofPattern("dd MMM yyyy, h:mm a", Locale.ENGLISH)
                .withZone(shopZone);
        String previousWindow = windowFmt.format(locked.getVisitStart()) + " - " + windowFmt.format(locked.getVisitEnd());
        String nextWindow = windowFmt.format(window.visitStart()) + " - " + windowFmt.format(window.visitEnd());

        locked.setVisitStart(window.visitStart());
        locked.setVisitEnd(window.visitEnd());
        locked.setUpdatedAt(now);
        locked = jobCardRepository.saveAndFlush(locked);

        JobStatusHistory rescheduledEvent = new JobStatusHistory();
        rescheduledEvent.setJobCard(locked);
        rescheduledEvent.setEventType(JobEventType.RESCHEDULED);
        rescheduledEvent.setStatus(JobStatus.OPEN);
        rescheduledEvent.setNote(
                "Missed visit (" + previousWindow + ") rescheduled by customer to " + nextWindow + "."
        );
        rescheduledEvent.setInternalOnly(false);
        rescheduledEvent.setActorType(ActorType.CUSTOMER);
        rescheduledEvent.setUpdatedBy(userRepository.getReferenceById(caller.getId()));
        rescheduledEvent.setChangedAt(now);
        historyRepository.saveAndFlush(rescheduledEvent);

        return publicBookingService.loadPublicTrackResponse(locked, true);
    }

    @Transactional
    public PublicTrackResponse recordCustomerPayment(
            String jobNumber,
            CustomerPaymentRequest request,
            TechVisitUserPrincipal caller
    ) {
        String normalizedJobNumber = jobNumber == null ? "" : jobNumber.trim().toUpperCase();
        JobCard ownedJob = jobCardRepository.findDetailByJobNumberAndCustomerUserId(normalizedJobNumber, caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));
        JobCard locked = jobCardRepository.findByIdForUpdate(ownedJob.getId())
                .orElseThrow(() -> new ResourceNotFoundException(BOOKING_NOT_FOUND));

        if (!JobStatusPolicy.isInvoiceableClosed(locked.getStatus()) || locked.getEstimateApprovedAt() == null) {
            throw new ConflictException("Payment becomes available after the repair work and final bill are completed.");
        }

        List<JobCardPart> parts = jobCardPartRepository.findByJobCardIdOrderByAddedAtAscIdAsc(locked.getId());
        PricingCalculator.Breakdown billing = PricingCalculator.calculateForJob(locked, parts);
        if (billing.balanceDue().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ConflictException("This repair already has no pending balance due.");
        }

        Instant now = Instant.now(clock);
        BigDecimal paidAmount = billing.balanceDue();
        locked.setAdvancePaid(PricingCalculator.scale2(locked.getAdvancePaid().add(paidAmount)));
        locked.setUpdatedAt(now);
        locked = jobCardRepository.saveAndFlush(locked);

        String cleanRef = cleanReference(request.paymentReference());
        String note = "Payment of INR " + paidAmount + " recorded via " + request.paymentMethod().getLabel()
                + (cleanRef != null ? " (Ref: " + cleanRef + ")" : "") + ".";

        JobStatusHistory paymentEvent = new JobStatusHistory();
        paymentEvent.setJobCard(locked);
        paymentEvent.setEventType(JobEventType.PAYMENT_RECORDED);
        paymentEvent.setStatus(locked.getStatus());
        paymentEvent.setNote(note);
        paymentEvent.setInternalOnly(false);
        paymentEvent.setActorType(ActorType.CUSTOMER);
        paymentEvent.setUpdatedBy(userRepository.getReferenceById(caller.getId()));
        paymentEvent.setChangedAt(now);
        historyRepository.saveAndFlush(paymentEvent);

        return publicBookingService.loadPublicTrackResponse(locked, true);
    }

    private String cleanReference(String raw) {
        if (raw == null) {
            return null;
        }
        String sanitized = raw.replaceAll("[\\r\\n\\t]+", " ").trim();
        return sanitized.isEmpty() ? null : sanitized;
    }
}
