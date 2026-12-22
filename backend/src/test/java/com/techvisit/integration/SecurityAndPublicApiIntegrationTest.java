package com.techvisit.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techvisit.bootstrap.BootstrapAdminRunner;
import com.techvisit.config.TechVisitProperties;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.entity.User;
import com.techvisit.enums.ActorType;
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
import com.techvisit.support.AbstractMySqlIntegrationTest;
import com.techvisit.support.MutableTestClock;
import com.techvisit.support.RecordingTestJavaMailSender;
import com.techvisit.util.TrackingCodeUtils;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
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
class SecurityAndPublicApiIntegrationTest extends AbstractMySqlIntegrationTest {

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
    private RecordingTestJavaMailSender recordingMailSender;

    @Autowired
    private TechVisitProperties properties;

    @Autowired
    private MutableTestClock clock;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User admin;
    private User tech1;
    private User tech2;

    @BeforeEach
    void setUp() {
        clock.reset();
        rateLimitingFilter.reset();
        transactionTemplate.executeWithoutResult(status -> {
            reviews.deleteAllInBatch();
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
            sparePartRepository.deleteAllInBatch();
            customerRepository.deleteAllInBatch();
            refreshTokenSessionRepository.deleteAllInBatch();
            userRepository.deleteAllInBatch();
        });
        admin = createUser("Asha Menon", "admin@techvisit.test", "admin1234", Role.ADMIN, true, null);
        tech1 = createUser("Rohan Verma", "tech1@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Laptops");
        tech2 = createUser("Meera Nair", "tech2@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Mobiles");
    }

    @AfterEach
    void resetLimiter() {
        clock.reset();
        reviews.deleteAllInBatch();
        rateLimitingFilter.reset();
    }

    @Test
    void enforcesJwtAuthenticationAuthorizationCorsErrorShapeAndRateLimiting() throws Exception {
        // CORS preflight
        mockMvc.perform(options("/api/job-cards/available")
                        .header(HttpHeaders.ORIGIN, "http://localhost:4200")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,X-Tracking-Code,Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4200"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, org.hamcrest.Matchers.containsString("Content-Disposition")));

        // Unauthenticated staff call -> 401 with standard ApiErrorResponse shape
        mockMvc.perform(get("/api/dashboard/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").isMap());

        // Malformed bearer token -> 401
        mockMvc.perform(get("/api/job-cards/available")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-valid-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Login succeeds for active technician
        String tech1Token = loginAndGetToken("tech1@techvisit.test", "tech1234");
        String adminToken = loginAndGetToken("admin@techvisit.test", "admin1234");

        // Role denial: technician hitting admin endpoint -> 403
        mockMvc.perform(get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.fieldErrors").isMap());

        // Role denial: admin hitting technician-only available queue -> 403
        mockMvc.perform(get("/api/job-cards/available")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Unauthenticated customer booking -> 401; wrong-role (TECHNICIAN) booking -> 403
        mockMvc.perform(post("/api/public/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Email OTP verification checks before customer registration
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "No OTP User",
                                "phone", "9876000010",
                                "email", "nootp@example.test",
                                "password", "custPass123"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.otpToken").isNotEmpty());

        Map<String, String> kavyaOtp = requestEmailOtp("kavya@example.test", "Kavya Rao");
        String wrongOtp = kavyaOtp.get("emailOtp").equals("000000") ? "999999" : "000000";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Kavya Rao",
                                "phone", "9876000011",
                                "email", "kavya@example.test",
                                "password", "custPass123",
                                "emailOtp", wrongOtp,
                                "otpToken", kavyaOtp.get("otpToken")
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.emailOtp").isNotEmpty());

        // OTP verification token must NEVER act as an API Bearer JWT
        mockMvc.perform(get("/api/customer/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + kavyaOtp.get("otpToken")))
                .andExpect(status().isUnauthorized());

        // Self-service customer registration -> 201 + token, and duplicate email/phone -> 409
        String registeredCustomerToken = registerCustomerAndGetToken(
                "Kavya Rao", "9876000011", "kavya@example.test", "custPass123"
        );
        mockMvc.perform(post("/api/auth/register/email-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "KAVYA@example.test",
                                "fullName", "Kavya Copy"
                        ))))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Kavya Copy",
                                "phone", "9876000022",
                                "email", "KAVYA@example.test",
                                "password", "custPass123"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Other User",
                                "phone", "+91 9876000011",
                                "email", "other.kavya@example.test",
                                "password", "custPass123"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        // Deactivate tech1 -> existing JWT immediately returns 401 and login fails with 401
        transactionTemplate.executeWithoutResult(status -> {
            User reloaded = userRepository.findById(tech1.getId()).orElseThrow();
            reloaded.setActive(false);
            userRepository.saveAndFlush(reloaded);
        });
        mockMvc.perform(get("/api/job-cards/available")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tech1@techvisit.test",
                                "password", "tech1234"
                        ))))
                .andExpect(status().isUnauthorized());

        // Malformed JSON -> 400 standardized error (authenticated customer)
        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + registeredCustomerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors").isMap());

        // Rate limit enforcement -> 429
        int previousLimit = properties.getRateLimit().getAuthLoginPerMinute();
        properties.getRateLimit().setAuthLoginPerMinute(2);
        rateLimitingFilter.reset();
        try {
            for (int i = 0; i < 2; i++) {
                mockMvc.perform(post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(Map.of(
                                        "email", "admin@techvisit.test",
                                        "password", "wrongpass"
                                ))))
                        .andExpect(status().isUnauthorized());
            }
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "email", "admin@techvisit.test",
                                    "password", "wrongpass"
                            ))))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().string("Retry-After", "60"))
                    .andExpect(jsonPath("$.status").value(429));
        } finally {
            properties.getRateLimit().setAuthLoginPerMinute(previousLimit);
            rateLimitingFilter.reset();
        }
    }

    @Test
    void bootstrapAdminRunnerCreatesAdminOnlyWhenConfiguredAndAbsent() {
        TechVisitProperties props = new TechVisitProperties();
        props.getBootstrap().getAdmin().setFullName("First Admin");
        props.getBootstrap().getAdmin().setEmail("bootstrap@techvisit.test");
        props.getBootstrap().getAdmin().setPassword("StrongPass123!");

        BootstrapAdminRunner runner = new BootstrapAdminRunner(props, userRepository, passwordEncoder, clock);
        runner.run(new DefaultApplicationArguments());
        runner.run(new DefaultApplicationArguments()); // idempotent

        assertThat(userRepository.findByEmailIgnoreCase("bootstrap@techvisit.test"))
                .isPresent()
                .get()
                .satisfies(u -> {
                    assertThat(u.getRole()).isEqualTo(Role.ADMIN);
                    assertThat(passwordEncoder.matches("StrongPass123!", u.getPassword())).isTrue();
                });
    }

    @Test
    void supportsPublicBookingPhoneReuseSimultaneousIntakeValidationAndTrackingPrivacy() throws Exception {
        LocalDate tomorrow = LocalDate.now(IST).plusDays(1);
        MvcResult slotsResult = mockMvc.perform(get("/api/public/slots").param("date", tomorrow.toString()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode slotsJson = objectMapper.readTree(slotsResult.getResponse().getContentAsString());
        assertThat(slotsJson).hasSize(4);
        Instant slot14 = Instant.parse(slotsJson.get(2).get("visitStart").asString());
        Instant slot16 = Instant.parse(slotsJson.get(3).get("visitStart").asString());

        String ananyaToken = registerCustomerAndGetToken(
                "Ananya Sharma", "09876543210", "ananya@example.test", "ananyaPass123"
        );

        // Verify profile pre-fill & rejecting mismatched phone spoofing on authenticated customer booking
        mockMvc.perform(get("/api/customer/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Ananya Sharma"))
                .andExpect(jsonPath("$.phone").value("+919876543210"))
                .andExpect(jsonPath("$.email").value("ananya@example.test"));

        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildBookingPayload(
                                "Ananya", "9111199999", "Indiranagar", slot14,
                                "Laptop battery drains immediately", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.phone").isNotEmpty());

        // Reject invalid slot hour (e.g., +30 mins) -> 400
        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildBookingPayload(
                                "Ananya", "9876543210", "Indiranagar", slot14.plus(30, ChronoUnit.MINUTES),
                                "Laptop battery drains immediately", "Flat 204 private gate"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.visitStart").isNotEmpty());

        // Reject phone number leaked inside shared symptom -> 400
        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildBookingPayload(
                                "Ananya", "9876543210", "Indiranagar", slot14,
                                "Call me on 9876543210 when arriving", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // Valid multi-issue booking (3 issues)
        Map<String, Object> threeIssuePayload = Map.ofEntries(
                Map.entry("name", "Ananya Sharma"),
                Map.entry("phone", "09876543210"),
                Map.entry("email", "ananya@example.test"),
                Map.entry("deviceType", "LAPTOP"),
                Map.entry("deviceBrandModel", "Lenovo ThinkPad X1"),
                Map.entry("reportedIssues", List.of(
                        Map.of("category", "POWER_BATTERY", "symptom", "Runs only on charger", "privateDetails", "Battery slightly swollen"),
                        Map.of("category", "THERMAL_COOLING", "symptom", "Overheats during calls"),
                        Map.of("category", "KEYBOARD_INPUT", "symptom", "Two keys unresponsive", "privateDetails", "Water splash last month")
                )),
                Map.entry("area", "Indiranagar"),
                Map.entry("city", "Bengaluru"),
                Map.entry("postalCode", "560038"),
                Map.entry("addressLine", "14, 12th Main Road"),
                Map.entry("visitInstructions", "Call intercom 204"),
                Map.entry("visitStart", slot14.toString())
        );

        MvcResult bookingRes = mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(threeIssuePayload)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn();
        JsonNode created = objectMapper.readTree(bookingRes.getResponse().getContentAsString());
        String jobNumber1 = created.get("jobNumber").asString();
        String trackingCode1 = created.get("trackingCode").asString();
        assertThat(jobNumber1).matches("TV-\\d{4}-0001");
        assertThat(trackingCode1).hasSizeGreaterThanOrEqualTo(20);

        // Second booking with +91 formatted same phone & different contact name reuses customer without changing saved name
        mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildBookingPayload(
                                "Ritu Sharma", "+91 98765-43210", "Indiranagar", slot16,
                                "Screen flickers at low brightness", "Secret gate code 99"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.jobNumber").value(jobNumber1.substring(0, 8) + "0002"));

        assertThat(customerRepository.count()).isEqualTo(1L);
        Customer savedCustomer = customerRepository.findByPhone("+919876543210").orElseThrow();
        assertThat(savedCustomer.getName()).isEqualTo("Ananya Sharma");

        // Provision 3 additional active technicians so slot14 supports 1 + 4 concurrent bookings while testing TV-YYYY-NNNN race safety
        createUser("Kiran Das", "tech3@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Tablets");
        createUser("Neha Gupta", "tech4@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Printers");
        createUser("Arjun Rao", "tech5@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Laptops");

        // Second customer registers and submits 4 concurrent requests; also verify cross-customer isolation
        String concurrentCustomerToken = registerCustomerAndGetToken(
                "Vikram Patel", "9123456789", "vikram@example.test", "vikramPass123"
        );
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tasks.add(() -> {
                ready.countDown();
                go.await();
                MvcResult res = mockMvc.perform(post("/api/customer/bookings")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentCustomerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(buildBookingPayload(
                                        "Concurrent User " + idx, "9123456789", "HSR Layout", slot14,
                                        "Charging jack loose attempt " + idx, null))))
                        .andReturn();
                return res.getResponse().getStatus();
            });
        }
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        ready.await();
        go.countDown();
        for (Future<Integer> f : futures) {
            assertThat(f.get()).isEqualTo(201);
        }
        pool.shutdown();

        assertThat(customerRepository.findByPhone("+919123456789")).isPresent();
        assertThat(customerRepository.count()).isEqualTo(2L);
        Set<String> jobNumbers = jobCardRepository.findAll().stream().map(JobCard::getJobNumber).collect(Collectors.toSet());
        assertThat(jobNumbers).hasSize(6);

        // Add an internalOnly history note to job 1 and verify public tracking omits private & internal data
        JobCard job1 = jobCardRepository.findByJobNumber(jobNumber1).orElseThrow();
        transactionTemplate.executeWithoutResult(status -> {
            JobStatusHistory internal = new JobStatusHistory();
            internal.setJobCard(job1);
            internal.setEventType(JobEventType.STATUS_CHANGED);
            internal.setStatus(JobStatus.OPEN);
            internal.setNote("INTERNAL_SECRET_DISPATCH_NOTE");
            internal.setInternalOnly(true);
            internal.setActorType(ActorType.ADMIN);
            internal.setUpdatedBy(admin);
            internal.setChangedAt(Instant.now(clock));
            historyRepository.save(internal);
        });

        // Verify authenticated customer endpoints (list own requests + trackingCode visible to owner + isolation from other customers)
        MvcResult myBookingsRes = mockMvc.perform(get("/api/customer/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn();
        assertThat(myBookingsRes.getResponse().getContentAsString()).doesNotContain("INTERNAL_SECRET_DISPATCH_NOTE");

        mockMvc.perform(get("/api/customer/bookings/" + jobNumber1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobNumber").value(jobNumber1))
                .andExpect(jsonPath("$.trackingCode").value(trackingCode1));

        // Premature customer payment before repair completion -> 409; cross-customer pay -> 404
        mockMvc.perform(post("/api/customer/bookings/" + jobNumber1 + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"UPI\",\"paymentReference\":\"UPI-EARLY\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/customer/bookings/" + jobNumber1 + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentCustomerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"UPI\"}"))
                .andExpect(status().isNotFound());

        // Vikram cannot view or cancel Ananya's job via /api/customer/bookings -> 404
        mockMvc.perform(get("/api/customer/bookings/" + jobNumber1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentCustomerToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/customer/bookings/" + jobNumber1 + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentCustomerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Attempted unauthorized cancel"))))
                .andExpect(status().isNotFound());

        MvcResult trackRes = mockMvc.perform(get("/api/public/track/" + jobNumber1)
                        .header("X-Tracking-Code", trackingCode1))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.canCancel").value(true))
                .andExpect(jsonPath("$.issues.length()").value(3))
                .andExpect(jsonPath("$.timeline.length()").value(1))
                .andExpect(jsonPath("$.trackingCode").isEmpty())
                .andReturn();
        String trackBody = trackRes.getResponse().getContentAsString();
        assertThat(trackBody).doesNotContain("Ananya Sharma", "9876543210", "14, 12th Main Road",
                "560038", "Call intercom 204", "Battery slightly swollen", "INTERNAL_SECRET_DISPATCH_NOTE",
                trackingCode1);

        // Unknown job and bad tracking code return identical 404 structure & message
        MvcResult badCodeRes = mockMvc.perform(get("/api/public/track/" + jobNumber1)
                        .header("X-Tracking-Code", "WRONG-CODE"))
                .andExpect(status().isNotFound())
                .andReturn();
        MvcResult unknownJobRes = mockMvc.perform(get("/api/public/track/TV-2099-9999")
                        .header("X-Tracking-Code", trackingCode1))
                .andExpect(status().isNotFound())
                .andReturn();
        JsonNode badJson = objectMapper.readTree(badCodeRes.getResponse().getContentAsString());
        JsonNode unknownJson = objectMapper.readTree(unknownJobRes.getResponse().getContentAsString());
        assertThat(badJson.get("message").asString()).isEqualTo(unknownJson.get("message").asString());

        // Available queue excludes private fields and expired jobs
        // Create one expired OPEN job directly
        createExpiredOpenJob("TV-2026-9001", savedCustomer);

        String tech1Token = loginAndGetToken("tech1@techvisit.test", "tech1234");
        MvcResult availRes = mockMvc.perform(get("/api/job-cards/available")
                        .param("area", "Indiranagar")
                        .param("deviceType", "LAPTOP")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andReturn();
        String availBody = availRes.getResponse().getContentAsString();
        assertThat(availBody).doesNotContain("Ananya", "Ritu", "9876543210", "14, 12th Main Road",
                "560038", "Call intercom 204", "Battery slightly swollen", "Secret gate code 99", "TV-2026-9001");

        // Tech1 accepts job1 -> gets private details; tech2 gets 403 on job1 detail
        String tech2Token = loginAndGetToken("tech2@techvisit.test", "tech1234");
        MvcResult acceptedRes = mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", job1.getVersion()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contactName").value("Ananya Sharma"))
                .andExpect(jsonPath("$.customerPhone").value("+919876543210"))
                .andExpect(jsonPath("$.addressLine").value("14, 12th Main Road"))
                .andReturn();
        long acceptedVersion = objectMapper.readTree(acceptedRes.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(get("/api/job-cards/" + job1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token))
                .andExpect(status().isForbidden());

        // Tech1 releases job1 -> loses private access immediately (403)
        mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/release")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Vehicle issue", "version", acceptedVersion))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"));

        mockMvc.perform(get("/api/job-cards/" + job1.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isForbidden());

        // Guest cancel requires reason (400 when blank) and succeeds when valid while OPEN
        mockMvc.perform(post("/api/public/track/" + jobNumber1 + "/cancel")
                        .header("X-Tracking-Code", trackingCode1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", ""))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/public/track/" + jobNumber1 + "/cancel")
                        .header("X-Tracking-Code", trackingCode1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Issue resolved after reboot"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Tech2 accepts job2, starts travel (ON_THE_WAY), then guest cancel fails with 409
        JobCard job2 = jobCardRepository.findByJobNumber(jobNumber1.substring(0, 8) + "0002").orElseThrow();
        MvcResult accept2 = mockMvc.perform(post("/api/job-cards/" + job2.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", job2.getVersion()))))
                .andExpect(status().isOk())
                .andReturn();
        long ver2 = objectMapper.readTree(accept2.getResponse().getContentAsString()).get("version").asLong();

        clock.setInstant(job2.getVisitStart().minus(30, ChronoUnit.MINUTES));
        tech2Token = loginAndGetToken("tech2@techvisit.test", "tech1234");
        ananyaToken = loginAndGetToken("ananya@example.test", "ananyaPass123");

        mockMvc.perform(patch("/api/job-cards/" + job2.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_THE_WAY", "version", ver2))))
                .andExpect(status().isOk());

        // Customer cancel via /api/customer/bookings/{jobNumber}/cancel once travel started fails with 409
        mockMvc.perform(post("/api/customer/bookings/" + job2.getJobNumber() + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ananyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Too late to cancel"))))
                .andExpect(status().isConflict());

        // After admin closes/cancels or tech closes job2 as UNRESOLVED, tech2 loses private fields immediately
        MvcResult closedJob2 = mockMvc.perform(post("/api/job-cards/" + job2.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Customer unavailable at residence.",
                                "version", ver2 + 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRESOLVED"))
                .andExpect(jsonPath("$.contactName").isEmpty())
                .andExpect(jsonPath("$.customerPhone").isEmpty())
                .andExpect(jsonPath("$.addressLine").isEmpty())
                .andReturn();
        assertThat(closedJob2.getResponse().getContentAsString()).doesNotContain("9876543210", "Secret gate code 99");

        // Walk-in admin phone intake creates Customer without account; unconfirmed registration cannot claim or view/cancel it
        clock.reset();
        String freshOtherCustomerToken = loginAndGetToken("vikram@example.test", "vikramPass123");
        String adminTokenForWalkIn = loginAndGetToken("admin@techvisit.test", "admin1234");
        MvcResult walkInCreated = mockMvc.perform(post("/api/job-cards")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminTokenForWalkIn)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "WalkIn Suresh"),
                                Map.entry("phone", "9800011223"),
                                Map.entry("deviceType", "MOBILE"),
                                Map.entry("deviceBrandModel", "Samsung Galaxy S24"),
                                Map.entry("reportedIssues", List.of(Map.of("category", "DISPLAY_SCREEN", "symptom", "Screen cracked"))),
                                Map.entry("area", "Koramangala"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560034"),
                                Map.entry("addressLine", "5th Block"),
                                Map.entry("visitStart", slot16.toString())
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode walkInJson = objectMapper.readTree(walkInCreated.getResponse().getContentAsString());
        String walkInJobNumber = walkInJson.get("jobNumber").asString();
        String walkInTrackingCode = walkInJson.get("trackingCode").asString();

        // Unconfirmed registration without verification proof (or with wrong proof) is rejected with 409
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Stranger Claiming Phone",
                                "phone", "9800011223",
                                "email", "stranger@example.test",
                                "password", "strangerPass123"
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Stranger Bad Code",
                                "phone", "9800011223",
                                "email", "stranger2@example.test",
                                "password", "strangerPass123",
                                "verificationJobNumber", walkInJobNumber,
                                "verificationTrackingCode", "WRONG-TRACKING-CODE"
                        ))))
                .andExpect(status().isConflict());

        // Unconfirmed account cannot authenticate, and another customer account cannot view or cancel the walk-in visit
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "stranger@example.test",
                                "password", "strangerPass123"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/customer/bookings/" + walkInJobNumber)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + freshOtherCustomerToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/customer/bookings/" + walkInJobNumber + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + freshOtherCustomerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Unauthorized cancel"))))
                .andExpect(status().isNotFound());

        // Verified customer providing matching Tracking Code alone (without job number) links and manages their walk-in booking
        Map<String, String> walkInEmailOtp = requestEmailOtp("suresh.walkin@example.test", "Suresh Nair");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Suresh Nair",
                                "phone", "9800011223",
                                "email", "suresh.walkin@example.test",
                                "password", "sureshPass123",
                                "emailOtp", walkInEmailOtp.get("emailOtp"),
                                "otpToken", walkInEmailOtp.get("otpToken"),
                                "verificationTrackingCode", walkInTrackingCode
                        ))))
                .andExpect(status().isCreated());
        String walkInLinkedToken = loginAndGetToken("suresh.walkin@example.test", "sureshPass123");

        MvcResult linkedBookings = mockMvc.perform(get("/api/customer/bookings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + walkInLinkedToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].deviceBrandModel").value("Samsung Galaxy S24"))
                .andReturn();
        String linkedJobNumber = objectMapper.readTree(linkedBookings.getResponse().getContentAsString())
                .get(0).get("jobNumber").asString();

        // Signed-in verified customer can cancel their own OPEN visit directly
        mockMvc.perform(post("/api/customer/bookings/" + linkedJobNumber + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + walkInLinkedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Rescheduling next week"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @org.junit.jupiter.api.io.TempDir
    static java.nio.file.Path photoDir;

    @org.springframework.test.context.DynamicPropertySource
    static void photoConfiguration(org.springframework.test.context.DynamicPropertyRegistry properties) {
        properties.add("techvisit.photo-directory", () -> photoDir.toString());
    }

    @Autowired
    private com.techvisit.repository.RepairReviewRepository reviews;
    @Autowired
    private com.techvisit.security.JwtService jwt;

    private String bearer(User user) {
        return "Bearer " + jwt.generateToken(new com.techvisit.security.TechVisitUserPrincipal(user));
    }

    private Map<String, Object> twoProblems() {
        var body = new java.util.HashMap<>(buildBookingPayload("Sam", "9000001001", "Indiranagar",
                LocalDate.now(IST).plusDays(1).atTime(14, 0).atZone(IST).toInstant(), "Display", null));
        body.put("reportedIssues", List.of(
                Map.of("category", "DISPLAY_SCREEN", "symptom", "Screen is cracked"),
                Map.of("category", "POWER_BATTERY", "symptom", "Charging light stays red")));
        return body;
    }

    private String customer() throws Exception {
        return "Bearer " + registerCustomerAndGetToken("Sam", "9000001001", "sam@example.test", "test-user-001");
    }

    private MockMultipartFile image(String key) throws Exception {
        var source = new java.awt.image.BufferedImage(32, 24, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(source, "png", bytes);
        return new MockMultipartFile(key, "photo.png", "image/png", bytes.toByteArray());
    }

    @Test
    void validatesPerIssuePhotosAndCleansUpFailedBookings() throws Exception {
        String owner = customer();
        var part = new MockMultipartFile("booking","request.json","application/json",objectMapper.writeValueAsBytes(twoProblems()));
        long before = jobCardRepository.count();
        try (var files = java.nio.file.Files.list(photoDir)) {
            long count = files.count();
            for (var invalid : List.of(
                    new MockMultipartFile("photos_1", "invalid.jpg", "image/jpeg", new byte[]{1, 2}),
                    new MockMultipartFile("photos_1", "large.jpg", "image/jpeg", new byte[5242881]),
                    image("photos_2"))) {
                mockMvc.perform(multipart("/api/public/requests").file(part).file(image("photos_0")).file(invalid)
                        .header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isBadRequest());
            }
            var png = image("photos_1");
            mockMvc.perform(multipart("/api/public/requests").file(part).file(png).file(png).file(png).file(png)
                    .header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isBadRequest());
            var emptyIssue = twoProblems();
            emptyIssue.put("reportedIssues", java.util.Collections.singletonList(null));
            mockMvc.perform(multipart("/api/public/requests")
                    .file(new MockMultipartFile("booking", "request.json", "application/json",
                            objectMapper.writeValueAsBytes(emptyIssue)))
                    .file(image("photos_0")).header(HttpHeaders.AUTHORIZATION, owner))
                    .andExpect(status().isBadRequest());
            var wrong = new java.util.HashMap<>(twoProblems());
            wrong.put("phone", "9000001078");
            mockMvc.perform(multipart("/api/public/requests")
                    .file(new MockMultipartFile("booking", "request.json", "application/json", objectMapper.writeValueAsBytes(wrong)))
                    .file(png).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isBadRequest());
            try (var after = java.nio.file.Files.list(photoDir)) {
                assertThat(after.count()).isEqualTo(count);
            }
        }
        assertThat(jobCardRepository.count()).isEqualTo(before);
    }

    @Test
    void keepsPhotosOnTheRightProblemAndRestrictsThemAfterAcceptance() throws Exception {
        String owner = customer();
        var booking = new MockMultipartFile("booking","request.json","application/json",objectMapper.writeValueAsBytes(twoProblems()));
        var response = mockMvc.perform(multipart("/api/public/requests").file(booking).file(image("photos_1"))
                        .file(image("photos_1")).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isCreated()).andReturn();
        var created = objectMapper.readTree(response.getResponse().getContentAsString());
        String number = created.get("jobNumber").asString();
        var job = jobCardRepository.findByJobNumber(number).orElseThrow();
        assertThat(job.getReportedIssues().getFirst().photoIds()).isEmpty();
        var issue = job.getReportedIssues().getLast();
        assertThat(issue.photoIds()).hasSize(2);
        assertThat(issue.withOutcome(IssueOutcome.FIXED, "Done").photoIds()).isEqualTo(issue.photoIds());
        String id = issue.photoIds().getFirst();
        String photo = "/api/repair-photos/" + number + "/" + id;
        mockMvc.perform(get("/api/public/track/" + number).header("X-Tracking-Code", created.get("trackingCode").asString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issues[1].photoIds").isEmpty());
        mockMvc.perform(get("/api/job-cards/available").header(HttpHeaders.AUTHORIZATION, bearer(tech2)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].issues[1].photoIds[0]").value(id));
        for (String caller : List.of(owner, bearer(tech1), bearer(tech2), bearer(admin))) {
            mockMvc.perform(get(photo).param("thumbnail","true").header(HttpHeaders.AUTHORIZATION, caller))
                    .andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/jpeg"));
        }
        mockMvc.perform(get(photo)).andExpect(status().isUnauthorized());
        String other = "Bearer " + registerCustomerAndGetToken("Jo", "9000001098", "jo@example.test", "test-user-002");
        mockMvc.perform(get(photo).header(HttpHeaders.AUTHORIZATION, other)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/job-cards/" + job.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tech1)).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version",job.getVersion()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issues[1].photoIds[0]").value(id));
        mockMvc.perform(get(photo).header(HttpHeaders.AUTHORIZATION, bearer(tech1))).andExpect(status().isOk());
        mockMvc.perform(get(photo).header(HttpHeaders.AUTHORIZATION, bearer(tech2))).andExpect(status().isNotFound());
    }

    @Test
    void reviewsAreAlwaysPublicEditableAndVisibleInTechnicianProfile() throws Exception {
        String owner = customer();
        String other = "Bearer " + registerCustomerAndGetToken("Jo", "9000001098", "jo@example.test", "test-user-002");
        var booking = mockMvc.perform(post("/api/public/requests").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(twoProblems())))
                .andExpect(status().isCreated()).andReturn();
        String number = objectMapper.readTree(booking.getResponse().getContentAsString()).get("jobNumber").asString();
        String url = "/api/customer/bookings/" + number + "/review";
        String first = "{\"rating\":5,\"comment\":\"Very helpful\",\"shareComment\":true}";
        mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                .content(first)).andExpect(status().isBadRequest());
        transactionTemplate.executeWithoutResult(tx -> {
            var job = jobCardRepository.findByJobNumber(number).orElseThrow();
            job.setTechnician(tech1);
            job.setStatus(JobStatus.COMPLETED);
            job.setCompletedAt(clock.instant());
            jobCardRepository.saveAndFlush(job);
        });
        mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, other).contentType(MediaType.APPLICATION_JSON)
                .content(first)).andExpect(status().isNotFound());
        for (int invalid : List.of(0, 6)) {
            mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"rating\":" + invalid + "}")).andExpect(status().isBadRequest());
        }
        mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                .content(first)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
        mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                .content(first)).andExpect(status().isConflict());
        mockMvc.perform(get("/api/public/reviews")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].comment").value("Very helpful"))
                .andExpect(jsonPath("$[0].customerName").value("Sam"))
                .andExpect(jsonPath("$[0].jobNumber").doesNotExist());

        // Even if client attempts shareComment=false, written customer feedback stays public
        mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":4,\"comment\":\"Helpful\",\"shareComment\":false,\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shareComment").value(true))
                .andExpect(jsonPath("$.hidden").value(false));
        assertThat(reviews.count()).isOne();
        mockMvc.perform(get("/api/customer/bookings").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$[0].technician.rating.average").value(4.0))
                .andExpect(jsonPath("$[0].technician.rating.count").value(1))
                .andExpect(jsonPath("$[0].review.comment").value("Helpful"));
        mockMvc.perform(get("/api/public/reviews"))
                .andExpect(jsonPath("$[0].comment").value("Helpful"))
                .andExpect(jsonPath("$[0].helpfulCount").value(0))
                .andExpect(jsonPath("$[0].notHelpfulCount").value(0));

        // Admin views individual technician profile and sees that technician's public reviews; non-admin denied
        mockMvc.perform(get("/api/users/technicians/" + tech1.getId() + "/profile")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tech1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users/technicians/" + admin.getId() + "/profile")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/users/technicians/" + tech1.getId() + "/profile")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value(tech1.getFullName()))
                .andExpect(jsonPath("$.email").value(tech1.getEmail()))
                .andExpect(jsonPath("$.completedJobsCount").value(1))
                .andExpect(jsonPath("$.rating.average").value(4.0))
                .andExpect(jsonPath("$.rating.count").value(1))
                .andExpect(jsonPath("$.reviews[0].customerName").value("Sam"))
                .andExpect(jsonPath("$.reviews[0].comment").value("Helpful"))
                .andExpect(jsonPath("$.recentJobs[0].jobNumber").value(number));

        Long reviewId = reviews.findAll().getFirst().getId();
        String voteUrl = "/api/reviews/" + reviewId + "/vote";
        // Anonymous guests cannot read /api/reviews or like/dislike reviews
        mockMvc.perform(get("/api/reviews")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(voteUrl)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"helpful\":true}"))
                .andExpect(status().isUnauthorized());

        // Signed-in users can vote Helpful / Not Helpful, switch vote, or toggle off (1 vote per user)
        mockMvc.perform(post(voteUrl).header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"helpful\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.helpfulCount").value(1))
                .andExpect(jsonPath("$.notHelpfulCount").value(0))
                .andExpect(jsonPath("$.myVote").value("HELPFUL"));
        mockMvc.perform(post(voteUrl).header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"helpful\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.helpfulCount").value(0))
                .andExpect(jsonPath("$.notHelpfulCount").value(1))
                .andExpect(jsonPath("$.myVote").value("NOT_HELPFUL"));
        mockMvc.perform(post(voteUrl).header(HttpHeaders.AUTHORIZATION, other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"helpful\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.helpfulCount").value(1))
                .andExpect(jsonPath("$.notHelpfulCount").value(1))
                .andExpect(jsonPath("$.myVote").value("HELPFUL"));
        mockMvc.perform(post(voteUrl).header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"helpful\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.helpfulCount").value(1))
                .andExpect(jsonPath("$.notHelpfulCount").value(0))
                .andExpect(jsonPath("$.myVote").value((Object) null));
        mockMvc.perform(get("/api/reviews").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].helpfulCount").value(1))
                .andExpect(jsonPath("$[0].myVote").value("HELPFUL"));
        mockMvc.perform(get("/api/public/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].helpfulCount").value(1))
                .andExpect(jsonPath("$[0].myVote").value((Object) null));

        // Authenticated voting must NOT bump the review owner's edit optimistic-lock version
        mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":5,\"comment\":\"Still public\",\"shareComment\":true,\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        mockMvc.perform(get("/api/public/reviews"))
                .andExpect(jsonPath("$[0].comment").value("Still public"));
    }

    @Test
    void exposesOwnerTrackingCodeDetailedCalculationAndPaymentSettlement() throws Exception {
        String owner = customer();
        var bookingRes = mockMvc.perform(post("/api/public/requests")
                        .header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(twoProblems())))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(bookingRes.getResponse().getContentAsString());
        String number = created.get("jobNumber").asString();
        String initialCode = created.get("trackingCode").asString();

        var job = jobCardRepository.findByJobNumber(number).orElseThrow();

        // Owner sees initial tracking code; after admin rotation owner sees new code
        mockMvc.perform(get("/api/customer/bookings/" + number).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingCode").value(initialCode));

        MvcResult rotated = mockMvc.perform(post("/api/job-cards/" + job.getId() + "/tracking-code")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andReturn();
        String newCode = objectMapper.readTree(rotated.getResponse().getContentAsString()).get("trackingCode").asString();

        mockMvc.perform(get("/api/customer/bookings/" + number).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingCode").value(newCode));

        // Add part, approve quote, set labor & close completed job (total = 1180.00, due = 1180.00)
        var part = new com.techvisit.entity.SparePart();
        part.setPartName("OLED Panel");
        part.setSku("DISP-001");
        part.setUnitPrice(new java.math.BigDecimal("350.50"));
        part.setStockQuantity(5);
        part.setLowStockThreshold(1);
        final var savedPart = sparePartRepository.saveAndFlush(part);

        String techToken = bearer(tech1);
        var ver = jobCardRepository.findByJobNumber(number).orElseThrow().getVersion();
        ver = objectMapper.readTree(mockMvc.perform(post("/api/job-cards/" + job.getId() + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, techToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        clock.setInstant(job.getVisitStart().minus(30, ChronoUnit.MINUTES));
        techToken = bearer(tech1);
        owner = transactionTemplate.execute(s ->
                bearer(jobCardRepository.findDetailByJobNumber(number).orElseThrow().getCustomer().getUser()));
        ver = objectMapper.readTree(mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_THE_WAY", "version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        ver = objectMapper.readTree(mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "ON_SITE", "version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        String customerOtp = objectMapper.readTree(mockMvc.perform(get("/api/customer/bookings/" + number)
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteApprovalOtp").isString())
                .andReturn().getResponse().getContentAsString()).get("quoteApprovalOtp").asString();
        ver = objectMapper.readTree(mockMvc.perform(post("/api/job-cards/" + job.getId() + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Screen & battery", "estimatedCost", 2000,
                                "decision", "APPROVED", "approvalOtp", customerOtp, "version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        ver = objectMapper.readTree(mockMvc.perform(post("/api/job-cards/" + job.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, techToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", savedPart.getId(), "quantityUsed", 2))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        ver = objectMapper.readTree(mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "IN_REPAIR", "laborCharge", new java.math.BigDecimal("299.00"), "version", ver))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();

        for (ReportedIssue iss : jobCardRepository.findByJobNumber(number).orElseThrow().getReportedIssues()) {
            ver = objectMapper.readTree(mockMvc.perform(patch("/api/job-cards/" + job.getId() + "/issues/" + iss.issueId())
                            .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "outcome", "FIXED", "resolution", "Repaired cleanly", "version", ver))))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asLong();
        }
        String completionOtp = objectMapper.readTree(mockMvc.perform(get("/api/customer/bookings/" + number)
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteApprovalOtp").isString())
                .andReturn().getResponse().getContentAsString()).get("quoteApprovalOtp").asString();
        assertThat(completionOtp).isNotEqualTo(customerOtp);

        mockMvc.perform(post("/api/job-cards/" + job.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("summary", "Missing OTP", "version", ver))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.completionOtp").isNotEmpty());

        mockMvc.perform(post("/api/job-cards/" + job.getId() + "/close")
                        .header(HttpHeaders.AUTHORIZATION, techToken).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "All fixed",
                                "completionOtp", completionOtp,
                                "version", ver))))
                .andExpect(status().isOk());

        // Customer sees full itemized parts, subtotal, taxPercent, totalCost, balanceDue, and no active OTP after closure
        mockMvc.perform(get("/api/customer/bookings/" + number).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteApprovalOtp").doesNotExist())
                .andExpect(jsonPath("$.parts[0].partName").value("OLED Panel"))
                .andExpect(jsonPath("$.parts[0].lineTotal").value(701.00))
                .andExpect(jsonPath("$.subtotal").value(1000.00))
                .andExpect(jsonPath("$.taxPercent").value(18.00))
                .andExpect(jsonPath("$.taxAmount").value(180.00))
                .andExpect(jsonPath("$.totalCost").value(1180.00))
                .andExpect(jsonPath("$.balanceDue").value(1180.00));

        // Customer pays via UPI -> balanceDue settles to 0.00, timeline records payment, second pay rejected 409
        mockMvc.perform(post("/api/customer/bookings/" + number + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"UPI\",\"paymentReference\":\"UPI-123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.advancePaid").value(1180.00))
                .andExpect(jsonPath("$.balanceDue").value(0.00))
                .andExpect(jsonPath("$.timeline[?(@.note =~ /.*UPI.*UPI-123456.*/)]").isNotEmpty());

        mockMvc.perform(post("/api/customer/bookings/" + number + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethod\":\"CARD\"}"))
                .andExpect(status().isConflict());
    }

    private Map<String, Object> buildBookingPayload(
            String name,
            String phone,
            String area,
            Instant visitStart,
            String symptom,
            String privateDetails
    ) {
        Map<String, Object> issue = privateDetails == null
                ? Map.of("category", "OTHER", "symptom", symptom)
                : Map.of("category", "OTHER", "symptom", symptom, "privateDetails", privateDetails);
        return Map.ofEntries(
                Map.entry("name", name),
                Map.entry("phone", phone),
                Map.entry("deviceType", "LAPTOP"),
                Map.entry("deviceBrandModel", "Dell XPS 13"),
                Map.entry("reportedIssues", List.of(issue)),
                Map.entry("area", area),
                Map.entry("city", "Bengaluru"),
                Map.entry("postalCode", "560038"),
                Map.entry("addressLine", "14, 12th Main Road"),
                Map.entry("visitStart", visitStart.toString())
        );
    }

    private void createExpiredOpenJob(String jobNumber, Customer customer) {
        transactionTemplate.executeWithoutResult(status -> {
            Instant pastStart = ZonedDateTime.of(LocalDate.now(IST).minusDays(1), LocalTime.of(10, 0), IST).toInstant();
            JobCard job = new JobCard();
            job.setJobNumber(jobNumber);
            job.setCustomer(customer);
            job.setContactName("Expired Test");
            job.setDeviceType(DeviceType.LAPTOP);
            job.setDeviceBrandModel("Expired Laptop");
            job.setReportedIssues(List.of(new ReportedIssue(
                    UUID.randomUUID().toString(), IssueCategory.OTHER, "Expired open issue", null, IssueOutcome.PENDING, null)));
            job.setArea("Indiranagar");
            job.setCity("Bengaluru");
            job.setPostalCode("560038");
            job.setAddressLine("Old Street");
            job.setVisitStart(pastStart);
            job.setVisitEnd(pastStart.plus(2, ChronoUnit.HOURS));
            job.setStatus(JobStatus.OPEN);
            job.setTrackingCodeHash(TrackingCodeUtils.sha256Hex("EXPIRED-DEMO-CODE"));
            job.setCreatedAt(pastStart.minus(1, ChronoUnit.DAYS));
            job.setUpdatedAt(pastStart.minus(1, ChronoUnit.DAYS));
            jobCardRepository.saveAndFlush(job);
        });
    }

    private User createUser(String fullName, String email, String rawPassword, Role role, boolean active, String specialty) {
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

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asString();
    }

    private Map<String, String> requestEmailOtp(String email, String fullName) throws Exception {
        MvcResult otpRes = mockMvc.perform(post("/api/auth/register/email-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "fullName", fullName
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otpToken").isString())
                .andExpect(jsonPath("$.emailOtp").doesNotExist())
                .andReturn();
        String otpToken = objectMapper.readTree(otpRes.getResponse().getContentAsString()).get("otpToken").asString();
        String emailOtp = recordingMailSender.getLastOtpFor(email);
        assertThat(emailOtp).matches("\\d{6}");
        return Map.of("emailOtp", emailOtp, "otpToken", otpToken);
    }

    private String registerCustomerAndGetToken(String fullName, String phone, String email, String password)
            throws Exception {
        Map<String, String> otp = requestEmailOtp(email, fullName);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", fullName,
                                "phone", phone,
                                "email", email,
                                "password", password,
                                "emailOtp", otp.get("emailOtp"),
                                "otpToken", otp.get("otpToken")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.token").doesNotExist());
        return loginAndGetToken(email, password);
    }
}
