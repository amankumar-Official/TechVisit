package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.publicapi.BookingCreatedResponse;
import com.techvisit.dto.publicapi.CancelBookingRequest;
import com.techvisit.dto.publicapi.CreatePublicBookingRequest;
import com.techvisit.dto.publicapi.PublicTrackResponse;
import com.techvisit.dto.publicapi.SlotOptionDto;
import com.techvisit.dto.review.ReviewDtos.Score;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.User;
import com.techvisit.enums.ActorType;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.Role;
import com.techvisit.exception.BadRequestException;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ForbiddenException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.util.PhoneNormalizer;
import com.techvisit.util.SensitiveTextValidator;
import com.techvisit.util.ShopWindowUtils;
import com.techvisit.util.TrackingCodeUtils;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PublicBookingService {

    private static final String GENERIC_TRACKING_NOT_FOUND =
            "Job card was not found or tracking code is invalid.";

    private final BookingCreationService bookingCreationService;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final JobCardRepository jobCardRepository;
    private final JobCardPartRepository jobCardPartRepository;
    private final JobStatusHistoryRepository historyRepository;
    private final JobMapper jobMapper;
    private final ReviewService reviews;
    private final ShopCapacityService shopCapacityService;
    private final TechVisitProperties properties;
    private final TrackingCodeCipher trackingCodeCipher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<SlotOptionDto> getAvailableSlots(LocalDate date) {
        return ShopWindowUtils.availableWindowsForDate(date, properties.getShop().getTimeZone(), clock)
                .stream()
                .filter(slot -> shopCapacityService.hasAvailableCapacity(slot.visitStart(), slot.visitEnd()))
                .map(slot -> new SlotOptionDto(slot.visitStart(), slot.visitEnd(), slot.timeZone().getId()))
                .toList();
    }

    public BookingCreatedResponse createPublicBooking(
            CreatePublicBookingRequest request,
            TechVisitUserPrincipal caller
    ) {
        return createPublicBooking(request, caller, Map.of());
    }

    public BookingCreatedResponse createPublicBooking(CreatePublicBookingRequest request,
            TechVisitUserPrincipal caller, Map<Integer, List<String>> photos) {
        if (caller == null || caller.getRole() != Role.CUSTOMER) {
            throw new ForbiddenException("Customer login is required to submit a repair request.");
        }

        Customer customer = customerRepository.findByUserId(caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer profile not found for signed-in user."));

        String normalizedRequestPhone = PhoneNormalizer.normalize(request.phone());
        if (!normalizedRequestPhone.equals(customer.getPhone())) {
            throw new BadRequestException(
                    "Mobile number must match your registered account phone (" + customer.getPhone() + ").",
                    Map.of("phone", "Use your registered mobile number (" + customer.getPhone() + ").")
            );
        }

        User customerActor = userRepository.getReferenceById(caller.getId());
        BookingCreationService.BookingResult result = bookingCreationService.createBooking(
                new BookingCreationService.BookingCommand(
                        request.name(),
                        customer.getPhone(),
                        request.email(),
                        request.deviceType(),
                        request.deviceBrandModel(),
                        null,
                        request.reportedIssues(),
                        request.area(),
                        request.city(),
                        request.postalCode(),
                        request.addressLine(),
                        request.visitInstructions(),
                        request.visitStart(),
                        null,
                        null,
                        ActorType.CUSTOMER,
                        customerActor,
                        customer.getId()
                ), photos
        );
        return new BookingCreatedResponse(
                result.jobNumber(),
                result.trackingCode(),
                result.status(),
                result.visitStart(),
                result.visitEnd()
        );
    }

    @Transactional(readOnly = true)
    public PublicTrackResponse trackBooking(String jobNumber, String trackingCode) {
        JobCard job = findVerifiedJobForTracking(jobNumber, trackingCode);
        return loadPublicTrackResponse(job, false);
    }

    @Transactional
    public PublicTrackResponse cancelBooking(String jobNumber, String trackingCode, CancelBookingRequest request) {
        JobCard job = findVerifiedJobForTracking(jobNumber, trackingCode);
        JobCard locked = jobCardRepository.findByIdForUpdate(job.getId())
                .orElseThrow(() -> new ResourceNotFoundException(GENERIC_TRACKING_NOT_FOUND));
        return cancelLockedJob(locked, request, null);
    }

    PublicTrackResponse cancelLockedJob(JobCard locked, CancelBookingRequest request, User actorUser) {
        boolean cancellable = JobStatusPolicy.canCancelBeforeDeparture(
                locked.getStatus(),
                locked.getFirstDepartedAt()
        );
        if (!cancellable) {
            throw new ConflictException(
                    "Booking can only be cancelled while OPEN or ACCEPTED prior to technician departure.");
        }

        String rawReason = request != null ? request.reason() : null;
        String cleanReason = (rawReason == null || rawReason.isBlank())
                ? "Cancelled by customer."
                : rawReason.trim();
        SensitiveTextValidator.assertNoContactLeak(cleanReason, "reason");

        Instant now = Instant.now(clock);
        locked.setStatus(JobStatus.CANCELLED);
        locked.setQuoteOtpHash(null);
        locked.setQuoteOtpEncrypted(null);
        locked.setUpdatedAt(now);
        jobCardRepository.saveAndFlush(locked);

        JobStatusHistory cancelledEvent = new JobStatusHistory();
        cancelledEvent.setJobCard(locked);
        cancelledEvent.setEventType(JobEventType.CANCELLED);
        cancelledEvent.setStatus(JobStatus.CANCELLED);
        cancelledEvent.setNote(cleanReason);
        cancelledEvent.setInternalOnly(false);
        cancelledEvent.setActorType(ActorType.CUSTOMER);
        cancelledEvent.setUpdatedBy(actorUser);
        cancelledEvent.setChangedAt(now);
        historyRepository.save(cancelledEvent);

        return loadPublicTrackResponse(locked, actorUser != null);
    }

    private JobCard findVerifiedJobForTracking(String jobNumber, String trackingCode) {
        if (jobNumber == null || jobNumber.isBlank() || trackingCode == null || trackingCode.isBlank()) {
            throw new ResourceNotFoundException(GENERIC_TRACKING_NOT_FOUND);
        }
        JobCard job = jobCardRepository.findDetailByJobNumber(jobNumber.trim().toUpperCase())
                .orElseThrow(() -> new ResourceNotFoundException(GENERIC_TRACKING_NOT_FOUND));
        if (!TrackingCodeUtils.matches(trackingCode, job.getTrackingCodeHash())) {
            throw new ResourceNotFoundException(GENERIC_TRACKING_NOT_FOUND);
        }
        return job;
    }

    PublicTrackResponse loadPublicTrackResponse(JobCard job, boolean owner) {
        List<JobCardPart> parts = jobCardPartRepository.findByJobCardIdOrderByAddedAtAscIdAsc(job.getId());
        List<JobStatusHistory> publicHistory = historyRepository
                .findByJobCardIdAndInternalOnlyFalseOrderByChangedAtAscIdAsc(job.getId());
        var tech = job.getTechnician();
        Score rating = tech == null ? Score.EMPTY
                : reviews.scores(List.of(tech.getId())).getOrDefault(tech.getId(), Score.EMPTY);
        var review = owner ? reviews.forJobs(List.of(job.getId())).get(job.getId()) : null;
        String ownerTrackingCode = owner ? trackingCodeCipher.decrypt(job.getTrackingCodeEncrypted()) : null;
        String quoteApprovalOtp = resolveActiveQuoteOtp(job);
        return jobMapper.toPublicTrackDto(job, parts, publicHistory, rating, owner, review, ownerTrackingCode, quoteApprovalOtp);
    }

    String resolveActiveQuoteOtp(JobCard job) {
        if (job.getStatus() != JobStatus.ON_SITE && job.getStatus() != JobStatus.IN_REPAIR) {
            return null;
        }
        return trackingCodeCipher.decrypt(job.getQuoteOtpEncrypted());
    }
}
