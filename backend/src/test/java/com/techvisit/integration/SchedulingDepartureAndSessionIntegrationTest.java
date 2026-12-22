package com.techvisit.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techvisit.entity.JobCard;
import com.techvisit.entity.User;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.Role;
import com.techvisit.repository.CustomerRepository;
import com.techvisit.repository.JobCardPartRepository;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.JobStatusHistoryRepository;
import com.techvisit.repository.RefreshTokenSessionRepository;
import com.techvisit.repository.RepairReviewRepository;
import com.techvisit.repository.SparePartRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.JwtService;
import com.techvisit.security.RateLimitingFilter;
import com.techvisit.security.TechVisitUserPrincipal;
import com.techvisit.security.TrackingCodeCipher;
import com.techvisit.support.AbstractMySqlIntegrationTest;
import com.techvisit.support.MutableTestClock;
import com.techvisit.support.RecordingTestJavaMailSender;
import jakarta.servlet.http.Cookie;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class SchedulingDepartureAndSessionIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @TempDir
    static java.nio.file.Path photoDir;

    @DynamicPropertySource
    static void photoDirProp(DynamicPropertyRegistry registry) {
        registry.add("techvisit.photo-directory", () -> photoDir.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MutableTestClock clock;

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
    private RepairReviewRepository repairReviewRepository;

    @Autowired
    private RefreshTokenSessionRepository refreshTokenSessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RateLimitingFilter rateLimitingFilter;

    @Autowired
    private RecordingTestJavaMailSender recordingMailSender;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private TrackingCodeCipher trackingCodeCipher;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User adminUser;
    private User tech1User;
    private User tech2User;

    @BeforeEach
    void setUp() {
        clock.reset();
        rateLimitingFilter.reset();
        recordingMailSender.clear();
        transactionTemplate.executeWithoutResult(status -> {
            repairReviewRepository.deleteAllInBatch();
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
            sparePartRepository.deleteAllInBatch();
            customerRepository.deleteAllInBatch();
            refreshTokenSessionRepository.deleteAllInBatch();
            userRepository.deleteAllInBatch();
        });
        adminUser = createUser("Asha Menon", "admin@techvisit.test", "admin1234", Role.ADMIN, true, null);
        tech1User = createUser("Rohan Verma", "tech1@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Laptops");
        tech2User = createUser("Meera Nair", "tech2@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Mobiles");
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        rateLimitingFilter.reset();
    }

    @Test
    void problem03_determinesExpirationBoundariesAllowsOwnerRescheduleRejectsInvalidMovesAndHandlesRace()
            throws Exception {
        LocalDate day1 = LocalDate.now(IST).plusDays(2);
        LocalDate day2 = LocalDate.now(IST).plusDays(3);
        Instant pastOrOriginalSlot = ZonedDateTime.of(day1, LocalTime.of(10, 0), IST).toInstant();
        Instant futureSlot = ZonedDateTime.of(day2, LocalTime.of(12, 0), IST).toInstant();
        Instant fullSlot = ZonedDateTime.of(day2, LocalTime.of(14, 0), IST).toInstant();

        String ownerToken = registerCustomerAndGetToken("Ananya Sharma", "9876500111", "ananya03@example.test");
        String otherToken = registerCustomerAndGetToken("Ritu Verma", "9876500222", "ritu03@example.test");

        // Submit multipart booking with a problem photo so photo preservation across reschedule is verified
        byte[] samplePng = tinyPngBytes();
        String bookingJson = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("name", "Ananya Sharma"),
                Map.entry("phone", "9876500111"),
                Map.entry("deviceType", "LAPTOP"),
                Map.entry("deviceBrandModel", "ThinkPad X1 Carbon"),
                Map.entry("reportedIssues", List.of(Map.of("category", "POWER_BATTERY", "symptom", "Battery drains quickly"))),
                Map.entry("area", "Indiranagar"),
                Map.entry("city", "Bengaluru"),
                Map.entry("postalCode", "560038"),
                Map.entry("addressLine", "14 Main Road"),
                Map.entry("visitStart", pastOrOriginalSlot.toString())
        ));
        MvcResult bookRes = mockMvc.perform(multipart("/api/public/requests")
                        .file(new MockMultipartFile("booking", "booking.json", "application/json", bookingJson.getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("photos_0", "battery.png", "image/png", samplePng))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(bookRes.getResponse().getContentAsString());
        String jobNumber = created.get("jobNumber").asString();
        String trackingCode = created.get("trackingCode").asString();

        // Fill capacity on fullSlot (2 active technicians => 2 bookings saturate fullSlot)
        createSimpleBooking(otherToken, "Ritu Verma", "9876500222", fullSlot);
        String thirdToken = registerCustomerAndGetToken("Kiran Rao", "9876500333", "kiran03@example.test");
        createSimpleBooking(thirdToken, "Kiran Rao", "9876500333", fullSlot);

        // 1. Immediately BEFORE visitStart (visitStart - 1s): NOT expired
        clock.setInstant(pastOrOriginalSlot.minusSeconds(1));
        mockMvc.perform(get("/api/customer/bookings/" + jobNumber)
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(userRepository.findByEmailIgnoreCase("ananya03@example.test").orElseThrow())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expired").value(false))
                .andExpect(jsonPath("$.canReschedule").value(false));
        mockMvc.perform(get("/api/job-cards/available")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.jobNumber == '" + jobNumber + "')]").isNotEmpty());

        // 2. EXACTLY AT visitStart: NOT expired (visitStart < now is false)
        clock.setInstant(pastOrOriginalSlot);
        mockMvc.perform(get("/api/public/track/" + jobNumber)
                        .header("X-Tracking-Code", trackingCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expired").value(false))
                .andExpect(jsonPath("$.canReschedule").value(false));

        // 3. JUST AFTER visitStart (visitStart + 1s): expired = true, removed from tech queue, visible in Admin expired filter
        clock.setInstant(pastOrOriginalSlot.plusSeconds(1));
        User ownerUser = userRepository.findByEmailIgnoreCase("ananya03@example.test").orElseThrow();
        User otherUser = userRepository.findByEmailIgnoreCase("ritu03@example.test").orElseThrow();
        mockMvc.perform(get("/api/customer/bookings/" + jobNumber)
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(ownerUser)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expired").value(true))
                .andExpect(jsonPath("$.canReschedule").value(true));
        mockMvc.perform(get("/api/public/track/" + jobNumber)
                        .header("X-Tracking-Code", trackingCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expired").value(true));
        mockMvc.perform(get("/api/job-cards/available")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.jobNumber == '" + jobNumber + "')]").isEmpty());
        mockMvc.perform(get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(adminUser)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiredOpenJobs").value(1));
        mockMvc.perform(get("/api/job-cards").param("expired", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(adminUser)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].jobNumber").value(jobNumber))
                .andExpect(jsonPath("$.items[0].expired").value(true));

        // 4. Rejections: another customer cannot reschedule, moving into fullSlot rejected 409
        JobCard expiredCard = jobCardRepository.findByJobNumber(jobNumber).orElseThrow();
        mockMvc.perform(patch("/api/customer/bookings/" + jobNumber + "/reschedule")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(otherUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("visitStart", futureSlot.toString(), "version", expiredCard.getVersion()))))
                .andExpect(status().isNotFound());
        mockMvc.perform(patch("/api/customer/bookings/" + jobNumber + "/reschedule")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(ownerUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("visitStart", fullSlot.toString(), "version", expiredCard.getVersion()))))
                .andExpect(status().isConflict());

        // 5. Concurrent reschedule vs technician accept race -> consistent locked outcome without corruption
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        long currentVer = expiredCard.getVersion();
        Callable<Integer> rescheduleCall = () -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(patch("/api/customer/bookings/" + jobNumber + "/reschedule")
                            .header(HttpHeaders.AUTHORIZATION, bearerFor(ownerUser))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("visitStart", futureSlot.toString(), "version", currentVer))))
                    .andReturn().getResponse().getStatus();
        };
        Callable<Integer> acceptCall = () -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/job-cards/" + expiredCard.getId() + "/accept")
                            .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("version", currentVer))))
                    .andReturn().getResponse().getStatus();
        };
        Future<Integer> rFuture = pool.submit(rescheduleCall);
        Future<Integer> aFuture = pool.submit(acceptCall);
        ready.await();
        go.countDown();
        int rStatus = rFuture.get();
        int aStatus = aFuture.get();
        pool.shutdown();

        // Owner reschedule wins or accept throws 409 because expired / version changed -> owner reschedule must not leave partial state
        assertThat(rStatus).isEqualTo(200);
        assertThat(aStatus).isEqualTo(409);

        // Verify rescheduled record kept jobNumber, photo, history of both windows, and re-entered open queue
        MvcResult afterResched = mockMvc.perform(get("/api/customer/bookings/" + jobNumber)
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(ownerUser)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobNumber").value(jobNumber))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.expired").value(false))
                .andExpect(jsonPath("$.canCancel").value(true))
                .andExpect(jsonPath("$.issues[0].photoIds.length()").value(1))
                .andExpect(jsonPath("$.timeline[?(@.note =~ /.*rescheduled by customer to.*/)]").isNotEmpty())
                .andReturn();
        assertThat(afterResched.getResponse().getContentAsString()).contains("LAPTOP", "ThinkPad X1 Carbon");

        // Reappears in technician available queue after customer reschedule
        mockMvc.perform(get("/api/job-cards/available")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.jobNumber == '" + jobNumber + "')]").isNotEmpty());

        // Reject rescheduling a non-expired OPEN booking (now moved to futureSlot) -> 409
        long movedVer = jobCardRepository.findByJobNumber(jobNumber).orElseThrow().getVersion();
        mockMvc.perform(patch("/api/customer/bookings/" + jobNumber + "/reschedule")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(ownerUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("visitStart", futureSlot.plus(2, ChronoUnit.HOURS).toString(), "version", movedVer))))
                .andExpect(status().isConflict());

        // Technician accepts rescheduled job -> trying to reschedule an ACCEPTED job is rejected 409
        MvcResult acceptedRes = mockMvc.perform(post("/api/job-cards/" + expiredCard.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", movedVer))))
                .andExpect(status().isOk())
                .andReturn();
        long acceptedVer = objectMapper.readTree(acceptedRes.getResponse().getContentAsString()).get("version").asLong();
        mockMvc.perform(patch("/api/customer/bookings/" + jobNumber + "/reschedule")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(ownerUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("visitStart", futureSlot.plus(2, ChronoUnit.HOURS).toString(), "version", acceptedVer))))
                .andExpect(status().isConflict());

        // Reject rescheduling a CANCELLED booking -> 409
        createSimpleBooking(
                jwtService.generateToken(new TechVisitUserPrincipal(otherUser)),
                "Ritu Verma",
                "9876500222",
                pastOrOriginalSlot.plus(4, ChronoUnit.HOURS)
        );
        List<JobCard> allCards = jobCardRepository.findAll();
        JobCard cancelCard = allCards.stream()
                .filter(j -> j.getStatus().name().equals("OPEN") && j.getVisitStart().equals(pastOrOriginalSlot.plus(4, ChronoUnit.HOURS)))
                .findFirst()
                .orElseThrow();
        mockMvc.perform(post("/api/customer/bookings/" + cancelCard.getJobNumber() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(otherUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"No longer needed\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/customer/bookings/" + cancelCard.getJobNumber() + "/reschedule")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(otherUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("visitStart", futureSlot.toString()))))
                .andExpect(status().isConflict());
    }

    @Test
    void problem04_enforces60MinuteDepartureThresholdOnInitialVisitAndRevisit() throws Exception {
        LocalDate day1 = LocalDate.now(IST).plusDays(2);
        LocalDate day2 = LocalDate.now(IST).plusDays(3);
        Instant visitStart = ZonedDateTime.of(day1, LocalTime.of(14, 0), IST).toInstant(); // 2:00 PM IST
        Instant revisitStart = ZonedDateTime.of(day2, LocalTime.of(10, 0), IST).toInstant(); // 10:00 AM IST

        String customerToken = registerCustomerAndGetToken("Priya Menon", "9876500444", "priya04@example.test");
        JsonNode created = createSimpleBooking(customerToken, "Priya Menon", "9876500444", visitStart);
        String jobNumber = created.get("jobNumber").asString();
        JobCard job = jobCardRepository.findByJobNumber(jobNumber).orElseThrow();

        long ver = objectMapper.readTree(mockMvc.perform(post("/api/job-cards/" + job.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", job.getVersion()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canStartTravel").value(false))
                .andExpect(jsonPath("$.earliestDepartureTime").value(visitStart.minus(60, ChronoUnit.MINUTES).toString()))
                .andReturn().getResponse().getContentAsString()).get("version").asLong();

        // 1. At 12:59 PM (61 minutes before 2:00 PM) -> rejected 409 with earliest permitted time in message
        clock.setInstant(visitStart.minus(61, ChronoUnit.MINUTES));
        mockMvc.perform(get("/api/job-cards/" + job.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canStartTravel").value(false));
        mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_THE_WAY", "version", ver))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("1:00 PM")));

        // 2. Exactly at 1:00 PM (60 minutes before 2:00 PM) -> allowed 200 OK
        clock.setInstant(visitStart.minus(60, ChronoUnit.MINUTES));
        mockMvc.perform(get("/api/job-cards/" + job.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canStartTravel").value(true));
        ver = objectMapper.readTree(mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_THE_WAY", "version", ver))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_THE_WAY"))
                .andReturn().getResponse().getContentAsString()).get("version").asLong();

        // Advance ON_SITE -> approve quote -> schedule revisit for day2 10:00 AM
        ver = objectMapper.readTree(mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_SITE", "version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        String quoteOtp = trackingCodeCipher.decrypt(jobCardRepository.findById(job.getId()).orElseThrow().getQuoteOtpEncrypted());
        ver = objectMapper.readTree(mockMvc.perform(post("/api/job-cards/" + job.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Needs spare part order",
                                "estimatedCost", new BigDecimal("1200.00"),
                                "decision", "APPROVED",
                                "approvalOtp", quoteOtp,
                                "version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        ver = objectMapper.readTree(mockMvc.perform(post("/api/job-cards/" + job.getId() + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", revisitStart.toString(),
                                "note", "Return with part",
                                "version", ver))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.canStartTravel").value(false))
                .andExpect(jsonPath("$.earliestDepartureTime").value(revisitStart.minus(60, ChronoUnit.MINUTES).toString()))
                .andReturn().getResponse().getContentAsString()).get("version").asLong();

        // 3. On revisit: 65 minutes before revisitStart -> rejected 409; at 60 minutes early -> allowed 200 OK
        clock.setInstant(revisitStart.minus(65, ChronoUnit.MINUTES));
        mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_THE_WAY", "version", ver))))
                .andExpect(status().isConflict());

        clock.setInstant(revisitStart.minus(60, ChronoUnit.MINUTES));
        mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(tech1User))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_THE_WAY", "version", ver))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_THE_WAY"));
    }

    @Test
    void problem05_restoresSessionRotatesRefreshTokensEnforcesCsrfHandlesLogoutAndDeactivation()
            throws Exception {
        // 1. Login issues HttpOnly refresh cookie + XSRF-TOKEN cookie and allows GET /api/auth/me
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tech1@techvisit.test",
                                "password", "tech1234"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andReturn();
        String initialAccessToken = objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asString();
        Cookie refreshCookie1 = loginRes.getResponse().getCookie("tv_refresh_token");
        Cookie xsrfCookie1 = loginRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(refreshCookie1).isNotNull();
        assertThat(refreshCookie1.isHttpOnly()).isTrue();
        assertThat(refreshCookie1.getPath()).isEqualTo("/api/auth");
        assertThat(xsrfCookie1).isNotNull();
        assertThat(xsrfCookie1.getMaxAge()).isGreaterThan(0);

        // Ordinary authenticated requests carrying XSRF-TOKEN cookie must NEVER delete or expire XSRF-TOKEN
        MvcResult meRes = mockMvc.perform(get("/api/auth/me")
                        .cookie(xsrfCookie1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + initialAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("tech1@techvisit.test"))
                .andExpect(jsonPath("$.fullName").value("Rohan Verma"))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andReturn();
        assertThat(meRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(header -> header.contains("XSRF-TOKEN=") && header.contains("Max-Age=0"));

        MvcResult jobsRes = mockMvc.perform(get("/api/job-cards")
                        .cookie(xsrfCookie1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + initialAccessToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(jobsRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(header -> header.contains("XSRF-TOKEN=") && header.contains("Max-Age=0"));

        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());

        // GET /api/auth/csrf issues XSRF-TOKEN cookie when absent
        MvcResult csrfRes = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie fetchedXsrf = csrfRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(fetchedXsrf).isNotNull();
        assertThat(fetchedXsrf.getValue()).isNotBlank();
        assertThat(fetchedXsrf.getMaxAge()).isGreaterThan(0);

        // 2. Refresh & Logout WITHOUT X-XSRF-TOKEN header when refresh cookie is sent are blocked by CSRF (403)
        mockMvc.perform(post("/api/auth/refresh").cookie(refreshCookie1))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/logout").cookie(refreshCookie1))
                .andExpect(status().isForbidden());

        // 3. Five consecutive refreshes with XSRF-TOKEN retained across authenticated GET requests all succeed
        Cookie currentRefresh = refreshCookie1;
        Cookie currentXsrf = xsrfCookie1;
        Cookie firstRotatedOutRefresh = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            MvcResult consecutiveRefresh = mockMvc.perform(post("/api/auth/refresh")
                            .cookie(currentRefresh, currentXsrf)
                            .header("X-XSRF-TOKEN", currentXsrf.getValue()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value("tech1@techvisit.test"))
                    .andExpect(jsonPath("$.token").isNotEmpty())
                    .andReturn();
            if (attempt == 1) {
                firstRotatedOutRefresh = currentRefresh;
            }
            String rotatedJwt = objectMapper.readTree(consecutiveRefresh.getResponse().getContentAsString())
                    .get("token")
                    .asString();
            Cookie nextRefresh = consecutiveRefresh.getResponse().getCookie("tv_refresh_token");
            Cookie retainedXsrf = consecutiveRefresh.getResponse().getCookie("XSRF-TOKEN");
            assertThat(nextRefresh).isNotNull();
            assertThat(nextRefresh.getValue()).isNotEqualTo(currentRefresh.getValue());
            assertThat(retainedXsrf).isNotNull();
            assertThat(retainedXsrf.getValue()).isEqualTo(currentXsrf.getValue());

            MvcResult postRefreshMe = mockMvc.perform(get("/api/auth/me")
                            .cookie(retainedXsrf)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + rotatedJwt))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(postRefreshMe.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                    .noneMatch(header -> header.contains("XSRF-TOKEN=") && header.contains("Max-Age=0"));

            currentRefresh = nextRefresh;
            currentXsrf = retainedXsrf;
        }
        Cookie refreshCookie2 = currentRefresh;

        // 4. Reusing rotated refreshCookie1 fails (401) AND revokes the session family (refreshCookie2 also fails!)
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(firstRotatedOutRefresh, currentXsrf)
                        .header("X-XSRF-TOKEN", currentXsrf.getValue()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(refreshCookie2, currentXsrf)
                        .header("X-XSRF-TOKEN", currentXsrf.getValue()))
                .andExpect(status().isUnauthorized());

        // 5. Logout after authenticated requests invalidates session server-side and clears both cookies (Max-Age=0)
        MvcResult secondLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tech1@techvisit.test",
                                "password", "tech1234"))))
                .andExpect(status().isOk())
                .andReturn();
        String secondAccessJwt = objectMapper.readTree(secondLogin.getResponse().getContentAsString())
                .get("token")
                .asString();
        Cookie activeRefresh = secondLogin.getResponse().getCookie("tv_refresh_token");
        Cookie activeXsrf = secondLogin.getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(get("/api/auth/me")
                        .cookie(activeXsrf)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + secondAccessJwt))
                .andExpect(status().isOk());

        MvcResult logoutRes = mockMvc.perform(post("/api/auth/logout")
                        .cookie(activeRefresh, activeXsrf)
                        .header("X-XSRF-TOKEN", activeXsrf.getValue()))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie clearedRefresh = logoutRes.getResponse().getCookie("tv_refresh_token");
        Cookie clearedXsrf = logoutRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(clearedRefresh).isNotNull();
        assertThat(clearedRefresh.getMaxAge()).isZero();
        assertThat(clearedXsrf).isNotNull();
        assertThat(clearedXsrf.getMaxAge()).isZero();

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(activeRefresh, activeXsrf)
                        .header("X-XSRF-TOKEN", activeXsrf.getValue()))
                .andExpect(status().isUnauthorized());

        // 6. Expired refresh session (past configured 7 days) is rejected (401)
        MvcResult thirdLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tech1@techvisit.test",
                                "password", "tech1234"))))
                .andExpect(status().isOk())
                .andReturn();
        Cookie willExpireRefresh = thirdLogin.getResponse().getCookie("tv_refresh_token");
        Cookie willExpireXsrf = thirdLogin.getResponse().getCookie("XSRF-TOKEN");

        clock.setInstant(Instant.now(clock).plus(8, ChronoUnit.DAYS));
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(willExpireRefresh, willExpireXsrf)
                        .header("X-XSRF-TOKEN", willExpireXsrf.getValue()))
                .andExpect(status().isUnauthorized());

        // 7. Deactivated account cannot renew refresh session (401)
        clock.reset();
        MvcResult fourthLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tech1@techvisit.test",
                                "password", "tech1234"))))
                .andExpect(status().isOk())
                .andReturn();
        Cookie techRefresh = fourthLogin.getResponse().getCookie("tv_refresh_token");
        Cookie techXsrf = fourthLogin.getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(patch("/api/users/technicians/" + tech1User.getId() + "/active")
                        .header(HttpHeaders.AUTHORIZATION, bearerFor(adminUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(techRefresh, techXsrf)
                        .header("X-XSRF-TOKEN", techXsrf.getValue()))
                .andExpect(status().isUnauthorized());
    }

    private JsonNode createSimpleBooking(String token, String name, String phone, Instant visitStart)
            throws Exception {
        MvcResult res = mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", name),
                                Map.entry("phone", phone),
                                Map.entry("deviceType", DeviceType.MOBILE.name()),
                                Map.entry("deviceBrandModel", "OnePlus 13"),
                                Map.entry("reportedIssues", List.of(Map.of(
                                        "category", IssueCategory.DISPLAY_SCREEN.name(),
                                        "symptom", "Display flickering"))),
                                Map.entry("area", "Indiranagar"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560038"),
                                Map.entry("addressLine", "10 Main St"),
                                Map.entry("visitStart", visitStart.toString())
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String registerCustomerAndGetToken(String fullName, String phone, String email) throws Exception {
        MvcResult otpRes = mockMvc.perform(post("/api/auth/register/email-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "fullName", fullName))))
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
                                "otpToken", otpToken))))
                .andExpect(status().isCreated());
        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "custPass123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("token").asString();
    }

    private User createUser(
            String fullName,
            String email,
            String rawPassword,
            Role role,
            boolean active,
            String specialty
    ) {
        return transactionTemplate.execute(status -> {
            User user = new User();
            user.setFullName(fullName);
            user.setEmail(email);
            user.setPassword(passwordEncoder.encode(rawPassword));
            user.setRole(role);
            user.setActive(active);
            user.setSpecialty(specialty);
            user.setCreatedAt(Instant.now(clock));
            return userRepository.saveAndFlush(user);
        });
    }

    private String bearerFor(User user) {
        return "Bearer " + jwtService.generateToken(new TechVisitUserPrincipal(user));
    }

    private byte[] tinyPngBytes() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 8; x++) {
            for (int y = 0; y < 8; y++) {
                img.setRGB(x, y, Color.BLUE.getRGB());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
