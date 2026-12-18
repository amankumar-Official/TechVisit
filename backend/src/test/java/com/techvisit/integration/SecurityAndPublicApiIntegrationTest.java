package com.techvisit.integration;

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
import com.techvisit.repository.SparePartRepository;
import com.techvisit.repository.UserRepository;
import com.techvisit.security.RateLimitingFilter;
import com.techvisit.support.AbstractMySqlIntegrationTest;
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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RateLimitingFilter rateLimitingFilter;

    @Autowired
    private TechVisitProperties properties;

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User admin;
    private User tech1;
    private User tech2;

    @BeforeEach
    void setUp() {
        rateLimitingFilter.reset();
        transactionTemplate.executeWithoutResult(status -> {
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
            sparePartRepository.deleteAllInBatch();
            customerRepository.deleteAllInBatch();
            userRepository.deleteAllInBatch();
        });
        admin = createUser("Asha Menon", "admin@techvisit.test", "admin1234", Role.ADMIN, true, null);
        tech1 = createUser("Rohan Verma", "tech1@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Laptops");
        tech2 = createUser("Meera Nair", "tech2@techvisit.test", "tech1234", Role.TECHNICIAN, true, "Mobiles");
    }

    @AfterEach
    void resetLimiter() {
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

        // Self-service customer registration -> 201 + token, and duplicate email/phone -> 409
        String registeredCustomerToken = registerCustomerAndGetToken(
                "Kavya Rao", "9876000011", "kavya@example.test", "custPass123"
        );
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

        // Verify authenticated customer endpoints (list own requests + isolation from other customers)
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
                .andExpect(jsonPath("$.jobNumber").value(jobNumber1));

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
                .andReturn();
        String trackBody = trackRes.getResponse().getContentAsString();
        assertThat(trackBody).doesNotContain("Ananya Sharma", "9876543210", "14, 12th Main Road",
                "560038", "Call intercom 204", "Battery slightly swollen", "INTERNAL_SECRET_DISPATCH_NOTE");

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
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentCustomerToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/customer/bookings/" + walkInJobNumber + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + concurrentCustomerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Unauthorized cancel"))))
                .andExpect(status().isNotFound());

        // Verified customer providing matching Job Number + Tracking Code links and manages their walk-in booking
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Suresh Nair",
                                "phone", "9800011223",
                                "email", "suresh.walkin@example.test",
                                "password", "sureshPass123",
                                "verificationJobNumber", walkInJobNumber,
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

    private String registerCustomerAndGetToken(String fullName, String phone, String email, String password)
            throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", fullName,
                                "phone", phone,
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.token").doesNotExist());
        return loginAndGetToken(email, password);
    }
}
