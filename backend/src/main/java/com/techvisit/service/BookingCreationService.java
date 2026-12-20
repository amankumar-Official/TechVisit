package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.publicapi.CreateBookingIssueRequest;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.entity.User;
import com.techvisit.enums.ActorType;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import com.techvisit.exception.ConflictException;
import com.techvisit.exception.ResourceNotFoundException;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.util.PhoneNormalizer;
import com.techvisit.util.PricingCalculator;
import com.techvisit.util.SensitiveTextValidator;
import com.techvisit.util.ShopWindowUtils;
import com.techvisit.util.TrackingCodeUtils;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Shared booking creation service used by both public guest requests and admin walk-in/phone bookings.
 */
@Service
@RequiredArgsConstructor
public class BookingCreationService {

    private static final int MAX_SEQUENCE_RETRIES = 10;

    private final CustomerRepository customerRepository;
    private final JobCardRepository jobCardRepository;
    private final JobStatusHistoryRepository historyRepository;
    private final JobNumberGenerator jobNumberGenerator;
    private final ShopCapacityService shopCapacityService;
    private final TechVisitProperties properties;
    private final TrackingCodeCipher trackingCodeCipher;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public record BookingCommand(
            String name,
            String phone,
            String email,
            DeviceType deviceType,
            String deviceBrandModel,
            String serialOrImei,
            List<CreateBookingIssueRequest> reportedIssues,
            String area,
            String city,
            String postalCode,
            String addressLine,
            String visitInstructions,
            Instant visitStart,
            BigDecimal advancePaid,
            BigDecimal taxPercent,
            ActorType actorType,
            User createdBy,
            Long authenticatedCustomerId
    ) {
        public BookingCommand(
                String name,
                String phone,
                String email,
                DeviceType deviceType,
                String deviceBrandModel,
                String serialOrImei,
                List<CreateBookingIssueRequest> reportedIssues,
                String area,
                String city,
                String postalCode,
                String addressLine,
                String visitInstructions,
                Instant visitStart,
                BigDecimal advancePaid,
                BigDecimal taxPercent,
                ActorType actorType,
                User createdBy
        ) {
            this(
                    name,
                    phone,
                    email,
                    deviceType,
                    deviceBrandModel,
                    serialOrImei,
                    reportedIssues,
                    area,
                    city,
                    postalCode,
                    addressLine,
                    visitInstructions,
                    visitStart,
                    advancePaid,
                    taxPercent,
                    actorType,
                    createdBy,
                    null
            );
        }
    }

    public record BookingResult(
            Long jobId,
            String jobNumber,
            String trackingCode,
            JobStatus status,
            Instant visitStart,
            Instant visitEnd
    ) {
    }

    public BookingResult createBooking(BookingCommand cmd) {
        return createBooking(cmd, Map.of());
    }

    BookingResult createBooking(BookingCommand cmd, Map<Integer, List<String>> photos) {
        String normalizedPhone = PhoneNormalizer.normalize(cmd.phone());
        ShopWindowUtils.SlotWindow window = ShopWindowUtils.validateFutureShopWindow(
                cmd.visitStart(),
                properties.getShop().getTimeZone(),
                clock
        );

        SensitiveTextValidator.assertNoContactLeak(cmd.deviceBrandModel(), "deviceBrandModel");
        SensitiveTextValidator.assertNoContactLeak(cmd.area(), "area");
        SensitiveTextValidator.assertNoContactLeak(cmd.city(), "city");
        for (int i = 0; i < cmd.reportedIssues().size(); i++) {
            SensitiveTextValidator.assertNoContactLeak(
                    cmd.reportedIssues().get(i).symptom(),
                    "reportedIssues[" + i + "].symptom"
            );
        }

        BigDecimal effectiveTax = cmd.taxPercent() != null
                ? PricingCalculator.scale2(cmd.taxPercent())
                : PricingCalculator.scale2(properties.getPricing().getDefaultTaxPercent());
        BigDecimal effectiveAdvance = PricingCalculator.scale2(cmd.advancePaid());

        for (int attempt = 1; attempt <= MAX_SEQUENCE_RETRIES; attempt++) {
            try {
                return transactionTemplate.execute(status -> executeCreateAttempt(
                        cmd,
                        normalizedPhone,
                        window,
                        effectiveTax,
                        effectiveAdvance, photos
                ));
            } catch (DataIntegrityViolationException ignored) {
                // Retry on rare simultaneous customer phone insert or TV-YYYY-NNNN collision
            }
        }
        throw new ConflictException(
                "Could not allocate a unique booking reference due to concurrent traffic. Please retry."
        );
    }

    private BookingResult executeCreateAttempt(
            BookingCommand cmd,
            String normalizedPhone,
            ShopWindowUtils.SlotWindow window,
            BigDecimal effectiveTax,
            BigDecimal effectiveAdvance, Map<Integer, List<String>> photos
    ) {
        List<User> activeTechnicians = shopCapacityService.lockActiveTechnicians();
        shopCapacityService.assertWindowHasCapacity(
                activeTechnicians.size(),
                window.visitStart(),
                window.visitEnd(),
                null
        );

        Instant now = Instant.now(clock);
        String trimmedName = cmd.name().trim();
        String trimmedEmail = trimToNull(cmd.email());

        Customer customer = cmd.authenticatedCustomerId() != null
                ? customerRepository.findById(cmd.authenticatedCustomerId())
                        .orElseThrow(() -> new ResourceNotFoundException("Customer profile was not found."))
                : customerRepository.findByPhone(normalizedPhone).orElseGet(() -> {
                    Customer created = new Customer();
                    created.setName(trimmedName);
                    created.setPhone(normalizedPhone);
                    created.setEmail(trimmedEmail);
                    created.setCreatedAt(now);
                    return customerRepository.saveAndFlush(created);
                });

        String rawTrackingCode = TrackingCodeUtils.generateTrackingCode();
        String trackingCodeHash = TrackingCodeUtils.sha256Hex(rawTrackingCode);
        String trackingCodeEncrypted = trackingCodeCipher.encrypt(rawTrackingCode);
        String jobNumber = jobNumberGenerator.nextJobNumber();

        List<ReportedIssue> issues = IntStream.range(0, cmd.reportedIssues().size())
                .mapToObj(index -> {
                    var req = cmd.reportedIssues().get(index);
                    return new ReportedIssue(
                        UUID.randomUUID().toString(),
                        req.category(),
                        req.symptom().trim(),
                        trimToNull(req.privateDetails()),
                        IssueOutcome.PENDING,
                        null,
                        photos.getOrDefault(index, List.of())
                    );
                }).toList();

        PricingCalculator.Breakdown billing = PricingCalculator.calculate(
                List.of(),
                BigDecimal.ZERO.setScale(2),
                effectiveTax,
                effectiveAdvance
        );

        JobCard job = new JobCard();
        job.setJobNumber(jobNumber);
        job.setCustomer(customer);
        job.setContactName(trimmedName);
        job.setDeviceType(cmd.deviceType());
        job.setDeviceBrandModel(cmd.deviceBrandModel().trim());
        job.setSerialOrImei(trimToNull(cmd.serialOrImei()));
        job.setReportedIssues(issues);
        job.setArea(cmd.area().trim());
        job.setCity(cmd.city().trim());
        job.setPostalCode(cmd.postalCode().trim());
        job.setAddressLine(cmd.addressLine().trim());
        job.setVisitInstructions(trimToNull(cmd.visitInstructions()));
        job.setVisitStart(window.visitStart());
        job.setVisitEnd(window.visitEnd());
        job.setStatus(JobStatus.OPEN);
        job.setLaborCharge(billing.laborCharge());
        job.setTaxPercent(effectiveTax);
        job.setAdvancePaid(billing.advancePaid());
        job.setTotalCost(billing.totalCost());
        job.setTrackingCodeHash(trackingCodeHash);
        job.setTrackingCodeEncrypted(trackingCodeEncrypted);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);

        job = jobCardRepository.saveAndFlush(job);

        JobStatusHistory createdEvent = new JobStatusHistory();
        createdEvent.setJobCard(job);
        createdEvent.setEventType(JobEventType.CREATED);
        createdEvent.setStatus(JobStatus.OPEN);
        createdEvent.setNote("Service visit scheduled for " + job.getArea() + ", " + job.getCity() + ".");
        createdEvent.setInternalOnly(false);
        createdEvent.setActorType(cmd.actorType());
        createdEvent.setUpdatedBy(cmd.createdBy());
        createdEvent.setChangedAt(now);
        historyRepository.save(createdEvent);

        return new BookingResult(
                job.getId(),
                job.getJobNumber(),
                rawTrackingCode,
                job.getStatus(),
                job.getVisitStart(),
                job.getVisitEnd()
        );
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
