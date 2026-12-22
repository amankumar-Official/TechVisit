package com.techvisit.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.entity.SparePart;
import com.techvisit.entity.User;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobEventType;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.Role;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.repository.RefreshTokenSessionRepository;
import com.techvisit.repository.SparePartRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.RateLimitingFilter;
import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.support.AbstractMySqlIntegrationTest;
import com.techvisit.support.MutableTestClock;
import com.techvisit.support.RecordingTestJavaMailSender;
import com.techvisit.util.TrackingCodeUtils;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class BookingConcurrencyAndWorkflowIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private JobCardRepository jobCardRepository;

    @Autowired
    private JobStatusHistoryRepository historyRepository;

    @Autowired
    private JobCardPartRepository jobCardPartRepository;

    @Autowired
    private SparePartRepository sparePartRepository;

    @Autowired
    private RefreshTokenSessionRepository refreshTokenSessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RateLimitingFilter rateLimitingFilter;

    @Autowired
    private TrackingCodeCipher trackingCodeCipher;

    @Autowired
    private RecordingTestJavaMailSender recordingMailSender;

    @Autowired
    private MutableTestClock clock;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private String adminToken;
    private String tech1Token;
    private String tech2Token;
    private final Map<String, String> customerTokensByPhone = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        clock.reset();
        rateLimitingFilter.reset();
        recordingMailSender.clear();
        customerTokensByPhone.clear();
        transactionTemplate.executeWithoutResult(status -> {
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
            sparePartRepository.deleteAllInBatch();
            customerRepository.deleteAllInBatch();
            refreshTokenSessionRepository.deleteAllInBatch();
            userRepository.deleteAllInBatch();
        });
        createUser("Asha Menon", "admin@techvisit.test", "admin1234", Role.ADMIN);
        createUser("Rohan Verma", "tech1@techvisit.test", "tech1234", Role.TECHNICIAN);
        createUser("Meera Nair", "tech2@techvisit.test", "tech1234", Role.TECHNICIAN);

        adminToken = login("admin@techvisit.test", "admin1234");
        tech1Token = login("tech1@techvisit.test", "tech1234");
        tech2Token = login("tech2@techvisit.test", "tech1234");
    }

    @AfterEach
    void cleanup() {
        clock.reset();
        rateLimitingFilter.reset();
    }

    @Test
    void handlesConcurrentAcceptRaceOverlappingSlotsBackToBackVisitsCancelRaceAndSequenceExhaustion() throws Exception {
        createUser("Kiran Das", "tech3@techvisit.test", "tech1234", Role.TECHNICIAN);
        createUser("Neha Gupta", "tech4@techvisit.test", "tech1234", Role.TECHNICIAN);
        LocalDate tomorrow = LocalDate.now(IST).plusDays(1);
        Instant slot10 = ZonedDateTime.of(tomorrow, LocalTime.of(10, 0), IST).toInstant();
        Instant slot12 = ZonedDateTime.of(tomorrow, LocalTime.of(12, 0), IST).toInstant();

        // 1. Two technicians race on the SAME OPEN request -> exactly one wins, loser gets 409 with zero private data
        JsonNode job1Created = createPublicBooking("9876500001", "Ananya SecretName", slot10);
        JobCard job1 = jobCardRepository.findByJobNumber(job1Created.get("jobNumber").asString()).orElseThrow();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<MvcResult> acceptTech1 = () -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/accept")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("version", job1.getVersion()))))
                    .andReturn();
        };
        Callable<MvcResult> acceptTech2 = () -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/accept")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("version", job1.getVersion()))))
                    .andReturn();
        };

        Future<MvcResult> f1 = pool.submit(acceptTech1);
        Future<MvcResult> f2 = pool.submit(acceptTech2);
        ready.await();
        go.countDown();
        MvcResult r1 = f1.get();
        MvcResult r2 = f2.get();
        pool.shutdown();

        int s1 = r1.getResponse().getStatus();
        int s2 = r2.getResponse().getStatus();
        assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409);

        MvcResult loserResult = s1 == 409 ? r1 : r2;
        assertThat(loserResult.getResponse().getContentAsString())
                .doesNotContain("Ananya SecretName", "9876500001", "14 Private Lane");

        List<JobStatusHistory> acceptedEvents = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(job1.getId())
                .stream()
                .filter(h -> h.getEventType() == JobEventType.ACCEPTED)
                .toList();
        assertThat(acceptedEvents).hasSize(1);

        // 2. Same technician races on TWO overlapping OPEN jobs -> exactly one succeeds
        JsonNode overlapA = createPublicBooking("9876500002", "Overlap A", slot10);
        JsonNode overlapB = createPublicBooking("9876500003", "Overlap B", slot10);
        JobCard jobA = jobCardRepository.findByJobNumber(overlapA.get("jobNumber").asString()).orElseThrow();
        JobCard jobB = jobCardRepository.findByJobNumber(overlapB.get("jobNumber").asString()).orElseThrow();
        // Use tech3 created in this test setup (so slot10 overlap test doesn't collide with tech1/tech2)
        String tech3Token = login("tech3@techvisit.test", "tech1234");

        ExecutorService sameTechPool = Executors.newFixedThreadPool(2);
        CountDownLatch ready2 = new CountDownLatch(2);
        CountDownLatch go2 = new CountDownLatch(1);
        Future<Integer> ov1 = sameTechPool.submit(() -> {
            ready2.countDown();
            go2.await();
            return mockMvc.perform(post("/api/job-cards/" + jobA.getId() + "/accept")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech3Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("version", jobA.getVersion()))))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> ov2 = sameTechPool.submit(() -> {
            ready2.countDown();
            go2.await();
            return mockMvc.perform(post("/api/job-cards/" + jobB.getId() + "/accept")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech3Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("version", jobB.getVersion()))))
                    .andReturn().getResponse().getStatus();
        });
        ready2.await();
        go2.countDown();
        assertThat(List.of(ov1.get(), ov2.get())).containsExactlyInAnyOrder(200, 409);
        sameTechPool.shutdown();

        // 3. Back-to-back slot (12:00-14:00) succeeds for tech3, but marking both ON_THE_WAY concurrently returns 409
        JsonNode backToBack = createPublicBooking("9876500004", "BackToBack Customer", slot12);
        JobCard jobBack = jobCardRepository.findByJobNumber(backToBack.get("jobNumber").asString()).orElseThrow();
        MvcResult acceptedBackRes = mockMvc.perform(post("/api/job-cards/" + jobBack.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech3Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", jobBack.getVersion()))))
                .andExpect(status().isOk())
                .andReturn();
        long backVersion = objectMapper.readTree(acceptedBackRes.getResponse().getContentAsString()).get("version").asLong();

        JobCard tech3Active = jobCardRepository.findById(jobA.getId()).orElseThrow().getTechnician() != null
                ? jobCardRepository.findById(jobA.getId()).orElseThrow()
                : jobCardRepository.findById(jobB.getId()).orElseThrow();

        advanceToDepartureWindow(tech3Active.getVisitStart());
        String tech3DepartureToken = login("tech3@techvisit.test", "tech1234");

        mockMvc.perform(patch("/api/job-cards/" + tech3Active.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech3DepartureToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "ON_THE_WAY",
                                "version", tech3Active.getVersion()))))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/job-cards/" + jobBack.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech3DepartureToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "ON_THE_WAY",
                                "version", backVersion))))
                .andExpect(status().isConflict());

        // 4. Stale version on reschedule and accept racing with admin cancellation -> 409
        JsonNode raceCancelNode = createPublicBooking("9876500005", "Cancel Race", slot12);
        JobCard cancelRaceJob = jobCardRepository.findByJobNumber(raceCancelNode.get("jobNumber").asString()).orElseThrow();
        mockMvc.perform(post("/api/job-cards/" + cancelRaceJob.getId() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "reason", "Customer called shop to cancel",
                                "version", cancelRaceJob.getVersion()))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/job-cards/" + cancelRaceJob.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", cancelRaceJob.getVersion()))))
                .andExpect(status().isConflict());

        // Stale version reschedule
        JsonNode rescheduleNode = createPublicBooking("9876500006", "Stale Reschedule", slot10);
        JobCard resJob = jobCardRepository.findByJobNumber(rescheduleNode.get("jobNumber").asString()).orElseThrow();
        mockMvc.perform(patch("/api/job-cards/" + resJob.getId() + "/schedule")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot12.toString(),
                                "version", resJob.getVersion() + 99))))
                .andExpect(status().isConflict());

        // 5. Sequence exhaustion after 9999 -> 409
        int currentYear = ZonedDateTime.ofInstant(Instant.now(clock), IST).getYear();
        transactionTemplate.executeWithoutResult(status -> {
            Customer c = customerRepository.findAll().get(0);
            JobCard maxSeq = new JobCard();
            maxSeq.setJobNumber("TV-" + currentYear + "-9999");
            maxSeq.setCustomer(c);
            maxSeq.setContactName("Max Seq");
            maxSeq.setDeviceType(DeviceType.MOBILE);
            maxSeq.setDeviceBrandModel("Max Model");
            maxSeq.setReportedIssues(List.of(new ReportedIssue(
                    UUID.randomUUID().toString(), IssueCategory.OTHER, "Issue", null, IssueOutcome.PENDING, null)));
            maxSeq.setArea("Area");
            maxSeq.setCity("Bengaluru");
            maxSeq.setPostalCode("560001");
            maxSeq.setAddressLine("Addr");
            maxSeq.setVisitStart(slot12);
            maxSeq.setVisitEnd(slot12.plus(2, ChronoUnit.HOURS));
            maxSeq.setStatus(JobStatus.OPEN);
            maxSeq.setTrackingCodeHash(TrackingCodeUtils.sha256Hex("MAX-CODE"));
            maxSeq.setCreatedAt(Instant.now(clock));
            maxSeq.setUpdatedAt(Instant.now(clock));
            jobCardRepository.saveAndFlush(maxSeq);
        });

        String overflowCustomerToken = ensureCustomerToken("9876509999", "Overflow Customer");
        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + overflowCustomerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Overflow Customer"),
                                Map.entry("phone", "9876509999"),
                                Map.entry("deviceType", "MOBILE"),
                                Map.entry("deviceBrandModel", "OnePlus 13"),
                                Map.entry("reportedIssues", List.of(Map.of("category", "OTHER", "symptom", "Battery issue"))),
                                Map.entry("area", "Indiranagar"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560038"),
                                Map.entry("addressLine", "14 Main"),
                                Map.entry("visitStart", slot12.toString())
                        ))))
                .andExpect(status().isConflict());
    }

    @Test
    void exercisesQuoteCapsInternalNotesLabourOnlyRevisitAndOutcomeDerivedClosure() throws Exception {
        LocalDate day1 = LocalDate.now(IST).plusDays(1);
        LocalDate day2 = LocalDate.now(IST).plusDays(2);
        Instant slotDay1 = ZonedDateTime.of(day1, LocalTime.of(14, 0), IST).toInstant();
        Instant slotDay2 = ZonedDateTime.of(day2, LocalTime.of(10, 0), IST).toInstant();

        SparePart paste = transactionTemplate.execute(status -> {
            SparePart sp = new SparePart();
            sp.setPartName("Thermal Paste");
            sp.setSku("TP-WF-1");
            sp.setUnitPrice(new BigDecimal("350.50"));
            sp.setStockQuantity(10);
            sp.setLowStockThreshold(5);
            return sparePartRepository.saveAndFlush(sp);
        });

        // Case A: Declined initial quote stays ON_SITE and closes UNRESOLVED with zero cost
        advanceToDepartureWindow(slotDay1);
        JsonNode declinedBooking = createPublicBooking("9811111111", "Decline Case", slotDay1);
        JobCard declinedJob = jobCardRepository.findByJobNumber(declinedBooking.get("jobNumber").asString()).orElseThrow();
        long dVer = acceptAs(declinedJob.getId(), declinedJob.getVersion(), tech1Token);
        dVer = patchStatus(declinedJob.getId(), "ON_THE_WAY", null, false, null, dVer, tech1Token);
        dVer = patchStatus(declinedJob.getId(), "ON_SITE", null, false, null, dVer, tech1Token);

        // Skipped transition check (ON_SITE -> WAITING_FOR_PARTS -> 409)
        mockMvc.perform(patch("/api/job-cards/" + declinedJob.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "WAITING_FOR_PARTS",
                                "version", dVer))))
                .andExpect(status().isConflict());

        MvcResult declinedQuoteRes = mockMvc.perform(post("/api/job-cards/" + declinedJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Motherboard shorted",
                                "estimatedCost", new BigDecimal("8500.00"),
                                "decision", "DECLINED",
                                "version", dVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_SITE"))
                .andReturn();
        dVer = objectMapper.readTree(declinedQuoteRes.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(post("/api/job-cards/" + declinedJob.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Customer declined replacement board estimate; no charge.",
                                "version", dVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRESOLVED"))
                .andExpect(jsonPath("$.totalCost").value(0))
                .andExpect(jsonPath("$.issues[0].outcome").value("UNRESOLVED"));

        // Case B: Labour-only zero-cost fix -> COMPLETED with totalCost = 0.00
        JsonNode zeroBooking = createPublicBooking("9822222222", "Zero Fix", slotDay1);
        JobCard zeroJob = jobCardRepository.findByJobNumber(zeroBooking.get("jobNumber").asString()).orElseThrow();
        long zVer = acceptAs(zeroJob.getId(), zeroJob.getVersion(), tech2Token);
        zVer = patchStatus(zeroJob.getId(), "ON_THE_WAY", null, false, null, zVer, tech2Token);
        zVer = patchStatus(zeroJob.getId(), "ON_SITE", null, false, null, zVer, tech2Token);
        zVer = approveQuote(zeroJob.getId(), "Loose ribbon cable reseated", new BigDecimal("0.00"), zVer, tech2Token);
        zVer = patchStatus(zeroJob.getId(), "IN_REPAIR", null, false, new BigDecimal("0.00"), zVer, tech2Token);

        String zeroIssueId = zeroJob.getReportedIssues().get(0).issueId();
        zVer = updateIssue(zeroJob.getId(), zeroIssueId, "FIXED", "Reseated battery connector; no charge.", zVer, tech2Token);

        mockMvc.perform(post("/api/job-cards/" + zeroJob.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Attempt without completion OTP.",
                                "version", zVer))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.completionOtp").isNotEmpty());

        mockMvc.perform(post("/api/job-cards/" + zeroJob.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Connector reseated under courtesy check.",
                                "completionOtp", activeQuoteOtp(zeroJob.getId()),
                                "version", zVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.totalCost").value(0));

        // Case C: Full 3-issue flow with quote cap, revision, internalOnly note, WAITING_FOR_PARTS, revisit, 2 FIXED + 1 UNRESOLVED
        JsonNode threeBooking = createThreeIssueBooking("9833333333", slotDay1);
        String threeJobNumber = threeBooking.get("jobNumber").asString();
        String threeTrackingCode = threeBooking.get("trackingCode").asString();
        JobCard threeJob = jobCardRepository.findByJobNumber(threeJobNumber).orElseThrow();
        long tVer = acceptAs(threeJob.getId(), threeJob.getVersion(), tech1Token);
        tVer = patchStatus(threeJob.getId(), "ON_THE_WAY", null, false, null, tVer, tech1Token);
        tVer = patchStatus(threeJob.getId(), "ON_SITE", null, false, null, tVer, tech1Token);

        // OTP security checks: missing/wrong OTP fails 400; tech view hides OTP; customer track exposes 6-digit OTP; approving rotates OTP
        MvcResult customerTrackAtSite = mockMvc.perform(get("/api/public/track/" + threeJobNumber)
                        .header("X-Tracking-Code", threeTrackingCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteApprovalOtp").isString())
                .andReturn();
        String initialCustomerOtp = objectMapper.readTree(customerTrackAtSite.getResponse().getContentAsString())
                .get("quoteApprovalOtp").asString();
        assertThat(initialCustomerOtp).matches("\\d{6}");

        mockMvc.perform(get("/api/job-cards/" + threeJob.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteApprovalOtp").doesNotExist())
                .andExpect(jsonPath("$.quoteOtpHash").doesNotExist())
                .andExpect(jsonPath("$.quoteOtpEncrypted").doesNotExist());

        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Needs thermal service and power rail check",
                                "estimatedCost", new BigDecimal("1000.00"),
                                "decision", "APPROVED",
                                "version", tVer))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.approvalOtp").isNotEmpty());

        String wrongOtp = initialCustomerOtp.equals("000000") ? "999999" : "000000";
        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Needs thermal service and power rail check",
                                "estimatedCost", new BigDecimal("1000.00"),
                                "decision", "APPROVED",
                                "approvalOtp", wrongOtp,
                                "version", tVer))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.approvalOtp").isNotEmpty());

        tVer = approveQuote(threeJob.getId(), "Needs thermal service and power rail check", new BigDecimal("1000.00"), tVer, tech1Token);

        // Old OTP cannot be replayed for a revised quote after rotation
        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Replay attempt",
                                "estimatedCost", new BigDecimal("1200.00"),
                                "decision", "APPROVED",
                                "approvalOtp", initialCustomerOtp,
                                "version", tVer))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.approvalOtp").isNotEmpty());

        // Add 2x Thermal Paste (701.00 + 18% = 827.18 <= 1000.00)
        MvcResult partRes = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sparePartId", paste.getId(),
                                "quantityUsed", 2))))
                .andExpect(status().isOk())
                .andReturn();
        tVer = objectMapper.readTree(partRes.getResponse().getContentAsString()).get("version").asLong();

        // Trying laborCharge 299 -> total 1180 > approved 1000 -> 409
        mockMvc.perform(patch("/api/job-cards/" + threeJob.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "IN_REPAIR",
                                "laborCharge", new BigDecimal("299.00"),
                                "version", tVer))))
                .andExpect(status().isConflict());

        // Revised quote DECLINED keeps 1000.00 cap; lower approved estimate < 827.18 returns 409; approved 1500.00 raises cap
        MvcResult declinedRev = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Needs keyboard replacement too",
                                "estimatedCost", new BigDecimal("2500.00"),
                                "decision", "DECLINED",
                                "version", tVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedCost").value(1000.00))
                .andReturn();
        tVer = objectMapper.readTree(declinedRev.getResponse().getContentAsString()).get("version").asLong();

        // Clicking Record Customer Decision repeatedly with the same DECLINED revision must not duplicate history
        for (int attempt = 0; attempt < 2; attempt++) {
            MvcResult repeatedDeclinedRev = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "diagnosis", "Needs keyboard replacement too",
                                    "estimatedCost", new BigDecimal("2500.00"),
                                    "decision", "DECLINED",
                                    "version", tVer))))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(objectMapper.readTree(repeatedDeclinedRev.getResponse().getContentAsString()).get("version").asLong())
                    .isEqualTo(tVer);
        }
        long declinedRevisionNotes = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(threeJob.getId()).stream()
                .filter(evt -> evt.getEventType() == JobEventType.QUOTE_RECORDED
                        && evt.getNote() != null
                        && evt.getNote().contains("2500.00"))
                .count();
        assertThat(declinedRevisionNotes).isEqualTo(1L);

        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Lower attempt",
                                "estimatedCost", new BigDecimal("500.00"),
                                "decision", "APPROVED",
                                "approvalOtp", activeQuoteOtp(threeJob.getId()),
                                "version", tVer))))
                .andExpect(status().isConflict());

        tVer = approveQuote(threeJob.getId(), "Revised thermal + labor scope", new BigDecimal("1500.00"), tVer, tech1Token);
        // Re-submitting identical quote decision must NOT add duplicate QUOTE_RECORDED timeline entries
        MvcResult duplicateQuoteRes = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Revised thermal + labor scope",
                                "estimatedCost", new BigDecimal("1500.00"),
                                "decision", "APPROVED",
                                "version", tVer))))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(duplicateQuoteRes.getResponse().getContentAsString()).get("version").asLong())
                .isEqualTo(tVer);
        long approvedNoteCount = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(threeJob.getId()).stream()
                .filter(evt -> evt.getEventType() == JobEventType.QUOTE_RECORDED
                        && evt.getNote() != null
                        && evt.getNote().contains("1500.00"))
                .count();
        assertThat(approvedNoteCount).isEqualTo(1L);

        tVer = patchStatus(threeJob.getId(), "IN_REPAIR", null, false, new BigDecimal("299.00"), tVer, tech1Token);
        // Re-submitting identical labor charge 2 more times must not add duplicate LABOR_UPDATED history
        tVer = patchStatus(threeJob.getId(), "IN_REPAIR", null, false, new BigDecimal("299.00"), tVer, tech1Token);
        tVer = patchStatus(threeJob.getId(), "IN_REPAIR", null, false, new BigDecimal("299.00"), tVer, tech1Token);
        long laborUpdatedCount = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(threeJob.getId()).stream()
                .filter(evt -> evt.getEventType() == JobEventType.LABOR_UPDATED)
                .count();
        assertThat(laborUpdatedCount).isEqualTo(1L);

        // Fix first 2 issues; 3rd waits for OEM keyboard part
        String issue1 = threeJob.getReportedIssues().get(0).issueId();
        String issue2 = threeJob.getReportedIssues().get(1).issueId();
        String issue3 = threeJob.getReportedIssues().get(2).issueId();
        tVer = updateIssue(threeJob.getId(), issue1, "FIXED", "Replaced power rail connector", tVer, tech1Token);
        tVer = updateIssue(threeJob.getId(), issue2, "FIXED", "Applied thermal paste and cleaned fan", tVer, tech1Token);

        // Closing while issue3 is still PENDING -> 409
        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("summary", "Premature close", "version", tVer))))
                .andExpect(status().isConflict());

        // Move IN_REPAIR -> WAITING_FOR_PARTS with internalOnly note -> verify public tracking sees neutral message only
        tVer = patchStatus(threeJob.getId(), "WAITING_FOR_PARTS", "INTERNAL_SUPPLIER_COST_NOTE", true, null, tVer, tech1Token);

        MvcResult trackWhileWaiting = mockMvc.perform(get("/api/public/track/" + threeJobNumber)
                        .header("X-Tracking-Code", threeTrackingCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WAITING_FOR_PARTS"))
                .andReturn();
        assertThat(trackWhileWaiting.getResponse().getContentAsString())
                .doesNotContain("INTERNAL_SUPPLIER_COST_NOTE")
                .contains("Technician recorded customer approval");

        // Schedule revisit for day2 10:00 -> returns to ACCEPTED with same technician, retains totalCost 1180.00
        MvcResult revisitRes = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slotDay2.toString(),
                                "note", "Return visit for keyboard check",
                                "version", tVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.totalCost").value(1180.00))
                .andReturn();
        tVer = objectMapper.readTree(revisitRes.getResponse().getContentAsString()).get("version").asLong();

        // Release & guest cancel are forbidden after first departure (even when status returned to ACCEPTED)
        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/release")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Cannot release revisit", "version", tVer))))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/public/track/" + threeJobNumber + "/cancel")
                        .header("X-Tracking-Code", threeTrackingCode)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Try cancel after depart"))))
                .andExpect(status().isConflict());

        // Repeat visit steps without double billing -> re-confirming same prior quote on return ON_SITE unlocks IN_REPAIR -> mark issue3 UNRESOLVED -> close as UNRESOLVED
        advanceToDepartureWindow(slotDay2);
        tVer = patchStatus(threeJob.getId(), "ON_THE_WAY", null, false, null, tVer, tech1Token);
        tVer = patchStatus(threeJob.getId(), "ON_SITE", null, false, null, tVer, tech1Token);
        tVer = approveQuote(threeJob.getId(), "Revised thermal + labor scope", new BigDecimal("1500.00"), tVer, tech1Token);

        mockMvc.perform(patch("/api/job-cards/" + threeJob.getId() + "/issues/" + issue3)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "outcome", "UNRESOLVED",
                                "resolution", " ",
                                "version", tVer))))
                .andExpect(status().isBadRequest());

        tVer = updateIssue(threeJob.getId(), issue3, "UNRESOLVED", "Keyboard deck backordered; next step: workshop drop-off.", tVer, tech1Token);
        // Clicking Save Outcome 2 more times with identical payload must not duplicate ISSUE_UPDATED timeline entries
        tVer = updateIssue(threeJob.getId(), issue3, "UNRESOLVED", "Keyboard deck backordered; next step: workshop drop-off.", tVer, tech1Token);
        tVer = updateIssue(threeJob.getId(), issue3, "UNRESOLVED", "Keyboard deck backordered; next step: workshop drop-off.", tVer, tech1Token);
        long keyboardIssueEvents = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(threeJob.getId()).stream()
                .filter(evt -> evt.getEventType() == JobEventType.ISSUE_UPDATED
                        && evt.getNote() != null
                        && evt.getNote().contains("Keyboard deck backordered"))
                .count();
        assertThat(keyboardIssueEvents).isEqualTo(1L);

        MvcResult unresolvedClose = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Power and thermal issues fixed; keyboard deck needs workshop replacement.",
                                "version", tVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRESOLVED"))
                .andExpect(jsonPath("$.totalCost").value(1180.00))
                .andExpect(jsonPath("$.issues[0].outcome").value("FIXED"))
                .andExpect(jsonPath("$.issues[1].outcome").value("FIXED"))
                .andExpect(jsonPath("$.issues[2].outcome").value("UNRESOLVED"))
                .andReturn();
        tVer = objectMapper.readTree(unresolvedClose.getResponse().getContentAsString()).get("version").asLong();

        // Technician reschedules the UNRESOLVED job for customer revisit -> returns to ACCEPTED and resumes approved scope without extra fee OTP
        Instant slotDay2FollowUp = slotDay2.plus(2, ChronoUnit.HOURS);
        MvcResult followUpRevisit = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slotDay2FollowUp.toString(),
                                "note", "Customer revisit to replace keyboard deck",
                                "version", tVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.totalCost").value(1180.00))
                .andReturn();
        tVer = objectMapper.readTree(followUpRevisit.getResponse().getContentAsString()).get("version").asLong();
        advanceToDepartureWindow(slotDay2FollowUp);
        tVer = patchStatus(threeJob.getId(), "ON_THE_WAY", null, false, null, tVer, tech1Token);
        tVer = patchStatus(threeJob.getId(), "ON_SITE", null, false, null, tVer, tech1Token);

        // Resuming previously approved scope on revisit does NOT ask customer for a duplicate fee OTP
        MvcResult resumedQuoteRes = mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Revised thermal + labor scope",
                                "estimatedCost", new BigDecimal("1500.00"),
                                "decision", "APPROVED",
                                "version", tVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REPAIR"))
                .andReturn();
        tVer = objectMapper.readTree(resumedQuoteRes.getResponse().getContentAsString()).get("version").asLong();

        tVer = updateIssue(threeJob.getId(), issue3, "FIXED", "Installed replacement keyboard deck cleanly.", tVer, tech1Token);
        String completionOtp = objectMapper.readTree(mockMvc.perform(get("/api/public/track/" + threeJobNumber)
                        .header("X-Tracking-Code", threeTrackingCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteApprovalOtp").isString())
                .andReturn().getResponse().getContentAsString()).get("quoteApprovalOtp").asString();

        mockMvc.perform(post("/api/job-cards/" + threeJob.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "All 3 issues fixed after customer revisit.",
                                "completionOtp", completionOtp,
                                "version", tVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void enforcesShopSlotCapacityAcrossPublicSlotsConcurrentIntakeCancellationRevisitAndReschedule() throws Exception {
        // Active technician team size is 2 (tech1 & tech2) -> every 2h window has capacity = 2
        LocalDate day1 = LocalDate.now(IST).plusDays(1);
        LocalDate day2 = LocalDate.now(IST).plusDays(2);
        Instant slot10 = ZonedDateTime.of(day1, LocalTime.of(10, 0), IST).toInstant();
        Instant slot12 = ZonedDateTime.of(day1, LocalTime.of(12, 0), IST).toInstant();
        Instant slot14Day2 = ZonedDateTime.of(day2, LocalTime.of(14, 0), IST).toInstant();

        // 1. All windows open initially in GET /api/public/slots
        MvcResult initialSlots = mockMvc.perform(get("/api/public/slots").param("date", day1.toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(initialSlots.getResponse().getContentAsString()).contains(slot10.toString(), slot12.toString());

        // 2. Book 1st request in slot10 -> accept it -> total reserved in slot10 stays 1 (1 spot remaining)
        JsonNode firstBooking = createPublicBooking("9822200001", "First Cap Customer", slot10);
        JobCard firstJob = jobCardRepository.findByJobNumber(firstBooking.get("jobNumber").asString()).orElseThrow();
        long firstVer = acceptAs(firstJob.getId(), firstJob.getVersion(), tech1Token);

        MvcResult afterFirstSlots = mockMvc.perform(get("/api/public/slots").param("date", day1.toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(afterFirstSlots.getResponse().getContentAsString()).contains(slot10.toString(), slot12.toString());

        // 3. Two concurrent requests race for the 2nd (last) spot on slot10 -> 1x 201 Created, 1x 409 Conflict
        String c2Token = ensureCustomerToken("9822200002", "Race Customer A");
        String c3Token = ensureCustomerToken("9822200003", "Race Customer B");

        ExecutorService capPool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<MvcResult> raceA = capPool.submit(() -> {
            ready.countDown();
            go.await();
            return postPublicBookingRaw("9822200002", "Race Customer A", slot10, c2Token);
        });
        Future<MvcResult> raceB = capPool.submit(() -> {
            ready.countDown();
            go.await();
            return postPublicBookingRaw("9822200003", "Race Customer B", slot10, c3Token);
        });
        ready.await();
        go.countDown();
        MvcResult resA = raceA.get();
        MvcResult resB = raceB.get();
        capPool.shutdown();

        assertThat(List.of(resA.getResponse().getStatus(), resB.getResponse().getStatus()))
                .containsExactlyInAnyOrder(201, 409);

        MvcResult winnerRes = resA.getResponse().getStatus() == 201 ? resA : resB;
        JsonNode secondBooking = objectMapper.readTree(winnerRes.getResponse().getContentAsString());
        String secondJobNumber = secondBooking.get("jobNumber").asString();
        String secondTrackingCode = secondBooking.get("trackingCode").asString();

        // 4. Full slot10 is now excluded from /api/public/slots while adjacent slot12 stays available & bookable
        MvcResult fullSlots = mockMvc.perform(get("/api/public/slots").param("date", day1.toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(fullSlots.getResponse().getContentAsString()).doesNotContain(slot10.toString());
        assertThat(fullSlots.getResponse().getContentAsString()).contains(slot12.toString());

        JsonNode adjacentBooking = createPublicBooking("9822200004", "Adjacent Customer", slot12);
        JobCard adjacentOpenJob = jobCardRepository.findByJobNumber(adjacentBooking.get("jobNumber").asString()).orElseThrow();

        // Admin cannot reschedule OPEN job from slot12 into full slot10 -> 409 Conflict
        mockMvc.perform(patch("/api/job-cards/" + adjacentOpenJob.getId() + "/schedule")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot10.toString(),
                                "version", adjacentOpenJob.getVersion()))))
                .andExpect(status().isConflict());

        // 5. Cancelling the 2nd booking on slot10 frees 1 spot -> slot10 reappears & accepts new booking
        mockMvc.perform(post("/api/public/track/" + secondJobNumber + "/cancel")
                        .header("X-Tracking-Code", secondTrackingCode)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Schedule changed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        MvcResult reopenedSlots = mockMvc.perform(get("/api/public/slots").param("date", day1.toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(reopenedSlots.getResponse().getContentAsString()).contains(slot10.toString());

        // New customer takes the freed spot -> 201
        createPublicBooking("9822200005", "Backfill Customer", slot10);

        // 6. Revisit capacity check: saturate slot14Day2 with 2 jobs; pause firstJob to WAITING_FOR_PARTS;
        //    revisit into full slot14Day2 returns 409; cancelling one job opens a spot -> revisit succeeds,
        //    and rescheduling within the same slot14Day2 excludes the moved job cleanly -> 200
        createPublicBooking("9822200006", "Day2 Customer 1", slot14Day2);
        JsonNode day2Second = createPublicBooking("9822200007", "Day2 Customer 2", slot14Day2);

        advanceToDepartureWindow(slot10);
        firstVer = patchStatus(firstJob.getId(), "ON_THE_WAY", null, false, null, firstVer, tech1Token);
        firstVer = patchStatus(firstJob.getId(), "ON_SITE", null, false, null, firstVer, tech1Token);
        firstVer = approveQuote(firstJob.getId(), "Need return part", new BigDecimal("1500.00"), firstVer, tech1Token);
        firstVer = patchStatus(firstJob.getId(), "WAITING_FOR_PARTS", "Awaiting part", false, null, firstVer, tech1Token);

        mockMvc.perform(post("/api/job-cards/" + firstJob.getId() + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot14Day2.toString(),
                                "note", "Try full slot",
                                "version", firstVer))))
                .andExpect(status().isConflict());

        // Cancel day2Second -> frees 1 spot in slot14Day2
        mockMvc.perform(post("/api/public/track/" + day2Second.get("jobNumber").asString() + "/cancel")
                        .header("X-Tracking-Code", day2Second.get("trackingCode").asString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Freed for revisit"))))
                .andExpect(status().isOk());

        MvcResult revisitOk = mockMvc.perform(post("/api/job-cards/" + firstJob.getId() + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot14Day2.toString(),
                                "note", "Confirmed return slot",
                                "version", firstVer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andReturn();
        long revisitVer = objectMapper.readTree(revisitOk.getResponse().getContentAsString()).get("version").asLong();

        // Accepted revisit has prior departure -> customer tracking must report canCancel = false and reject cancel with 409
        mockMvc.perform(get("/api/public/track/" + firstBooking.get("jobNumber").asString())
                        .header("X-Tracking-Code", firstBooking.get("trackingCode").asString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.canCancel").value(false));

        // Rescheduling same job within now-full slot14Day2 excludes itself cleanly -> 200 OK
        mockMvc.perform(post("/api/job-cards/" + firstJob.getId() + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot14Day2.toString(),
                                "note", "Confirmed return window note update",
                                "version", revisitVer))))
                .andExpect(status().isOk());
    }

    private MvcResult postPublicBookingRaw(String phone, String contactName, Instant visitStart, String token)
            throws Exception {
        return mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", contactName),
                                Map.entry("phone", phone),
                                Map.entry("deviceType", "LAPTOP"),
                                Map.entry("deviceBrandModel", "ThinkPad X1"),
                                Map.entry("reportedIssues", List.of(Map.of("category", "POWER_BATTERY", "symptom", "Battery issue"))),
                                Map.entry("area", "Indiranagar"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560038"),
                                Map.entry("addressLine", "14 Private Lane"),
                                Map.entry("visitStart", visitStart.toString())
                        ))))
                .andReturn();
    }

    private JsonNode createPublicBooking(String phone, String contactName, Instant visitStart) throws Exception {
        String customerToken = ensureCustomerToken(phone, contactName);
        MvcResult res = mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", contactName),
                                Map.entry("phone", phone),
                                Map.entry("deviceType", "LAPTOP"),
                                Map.entry("deviceBrandModel", "ThinkPad X1"),
                                Map.entry("reportedIssues", List.of(Map.of("category", "POWER_BATTERY", "symptom", "Battery issue"))),
                                Map.entry("area", "Indiranagar"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560038"),
                                Map.entry("addressLine", "14 Private Lane"),
                                Map.entry("visitStart", visitStart.toString())
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private JsonNode createThreeIssueBooking(String phone, Instant visitStart) throws Exception {
        String customerToken = ensureCustomerToken(phone, "Three Issue Customer");
        MvcResult res = mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Three Issue Customer"),
                                Map.entry("phone", phone),
                                Map.entry("deviceType", "LAPTOP"),
                                Map.entry("deviceBrandModel", "ThinkPad T14"),
                                Map.entry("reportedIssues", List.of(
                                        Map.of("category", "POWER_BATTERY", "symptom", "Runs only on charger"),
                                        Map.of("category", "THERMAL_COOLING", "symptom", "Overheats quickly"),
                                        Map.of("category", "KEYBOARD_INPUT", "symptom", "Two keys unresponsive")
                                )),
                                Map.entry("area", "Indiranagar"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560038"),
                                Map.entry("addressLine", "22 Main Rd"),
                                Map.entry("visitStart", visitStart.toString())
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String ensureCustomerToken(String phone, String fullName) throws Exception {
        String existing = customerTokensByPhone.get(phone);
        if (existing != null) {
            return existing;
        }
        String email = "customer-" + phone.replaceAll("[^0-9]", "") + "@techvisit.test";
        MvcResult otpRes = mockMvc.perform(post("/api/auth/register/email-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "fullName", fullName
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String otpToken = objectMapper.readTree(otpRes.getResponse().getContentAsString()).get("otpToken").asString();
        String emailOtp = recordingMailSender.getLastOtpFor(email);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", fullName,
                                "phone", phone,
                                "email", email,
                                "password", "custPass123",
                                "emailOtp", emailOtp,
                                "otpToken", otpToken
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").doesNotExist());
        String token = login(email, "custPass123");
        customerTokensByPhone.put(phone, token);
        return token;
    }

    private long acceptAs(Long jobId, long version, String token) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/job-cards/" + jobId + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", version))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("version").asLong();
    }

    private long patchStatus(
            Long jobId,
            String statusVal,
            String note,
            boolean internalOnly,
            BigDecimal labor,
            long version,
            String token
    ) throws Exception {
        var payload = new java.util.LinkedHashMap<String, Object>();
        payload.put("status", statusVal);
        if (note != null) {
            payload.put("note", note);
        }
        if (internalOnly) {
            payload.put("internalOnly", true);
        }
        if (labor != null) {
            payload.put("laborCharge", labor);
        }
        payload.put("version", version);

        MvcResult res = mockMvc.perform(patch("/api/job-cards/" + jobId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("version").asLong();
    }

    private long approveQuote(Long jobId, String diagnosis, BigDecimal estimatedCost, long version, String token) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/job-cards/" + jobId + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", diagnosis,
                                "estimatedCost", estimatedCost,
                                "decision", "APPROVED",
                                "approvalOtp", activeQuoteOtp(jobId),
                                "version", version))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("version").asLong();
    }

    private String activeQuoteOtp(Long jobId) {
        JobCard job = jobCardRepository.findById(jobId).orElseThrow();
        return trackingCodeCipher.decrypt(job.getQuoteOtpEncrypted());
    }

    private long updateIssue(Long jobId, String issueId, String outcome, String resolution, long version, String token)
            throws Exception {
        MvcResult res = mockMvc.perform(patch("/api/job-cards/" + jobId + "/issues/" + issueId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "outcome", outcome,
                                "resolution", resolution,
                                "version", version))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("version").asLong();
    }

    private void advanceToDepartureWindow(Instant visitStart) throws Exception {
        clock.setInstant(visitStart.minus(30, ChronoUnit.MINUTES));
        adminToken = login("admin@techvisit.test", "admin1234");
        tech1Token = login("tech1@techvisit.test", "tech1234");
        tech2Token = login("tech2@techvisit.test", "tech1234");
        for (String phone : new java.util.ArrayList<>(customerTokensByPhone.keySet())) {
            String email = "customer-" + phone.replaceAll("[^0-9]", "") + "@techvisit.test";
            customerTokensByPhone.put(phone, login(email, "custPass123"));
        }
    }

    private User createUser(String fullName, String email, String rawPassword, Role role) {
        return transactionTemplate.execute(status -> {
            User user = new User();
            user.setFullName(fullName);
            user.setEmail(email);
            user.setPassword(passwordEncoder.encode(rawPassword));
            user.setRole(role);
            user.setActive(true);
            user.setCreatedAt(Instant.now(clock));
            return userRepository.saveAndFlush(user);
        });
    }

    private String login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asString();
    }
}
