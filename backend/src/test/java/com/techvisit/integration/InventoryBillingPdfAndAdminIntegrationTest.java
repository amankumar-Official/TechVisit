package com.techvisit.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.admin.DashboardSummaryResponse;
import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.entity.SparePart;
import com.techvisit.entity.User;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobStatus;
import com.techvisit.enums.QuoteDecision;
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
import com.techvisit.service.DashboardService;
import com.techvisit.support.AbstractMySqlIntegrationTest;
import com.techvisit.support.MutableTestClock;
import com.techvisit.util.TrackingCodeUtils;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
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
class InventoryBillingPdfAndAdminIntegrationTest extends AbstractMySqlIntegrationTest {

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
    private TechVisitProperties properties;

    @Autowired
    private MutableTestClock clock;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User tech1;
    private User tech2;
    private String adminToken;
    private String tech1Token;
    private String tech2Token;

    @BeforeEach
    void setUp() throws Exception {
        clock.reset();
        rateLimitingFilter.reset();
        transactionTemplate.executeWithoutResult(status -> {
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
            sparePartRepository.deleteAllInBatch();
            customerRepository.deleteAllInBatch();
            refreshTokenSessionRepository.deleteAllInBatch();
            userRepository.deleteAllInBatch();
        });
        createUser("Asha Menon", "admin@techvisit.test", "admin1234", Role.ADMIN, null);
        tech1 = createUser("Rohan Verma", "tech1@techvisit.test", "tech1234", Role.TECHNICIAN, "Laptops");
        tech2 = createUser("Meera Nair", "tech2@techvisit.test", "tech1234", Role.TECHNICIAN, "Mobiles");

        adminToken = login("admin@techvisit.test", "admin1234");
        tech1Token = login("tech1@techvisit.test", "tech1234");
        tech2Token = login("tech2@techvisit.test", "tech1234");
    }

    @AfterEach
    void resetLimiter() {
        clock.reset();
        rateLimitingFilter.reset();
    }

    @Test
    void enforcesSparePartsOptimisticLockingIdempotencyRollbackAndLastItemContention() throws Exception {
        // Admin creates spare part; stale version PUT returns 409
        MvcResult createPartRes = mockMvc.perform(post("/api/spare-parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "partName", "Thermal Compound",
                                "sku", "tp-cool-01",
                                "unitPrice", new BigDecimal("350.50"),
                                "stockQuantity", 5,
                                "lowStockThreshold", 5))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("TP-COOL-01"))
                .andReturn();
        JsonNode createdPart = objectMapper.readTree(createPartRes.getResponse().getContentAsString());
        long partId = createdPart.get("id").asLong();
        long v0 = createdPart.get("version").asLong();

        // Successful restock
        mockMvc.perform(put("/api/spare-parts/" + partId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "partName", "Thermal Compound",
                                "sku", "TP-COOL-01",
                                "unitPrice", new BigDecimal("350.50"),
                                "stockQuantity", 10,
                                "lowStockThreshold", 5,
                                "version", v0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(10));

        // Stale version update -> 409
        mockMvc.perform(put("/api/spare-parts/" + partId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "partName", "Thermal Compound",
                                "sku", "TP-COOL-01",
                                "unitPrice", new BigDecimal("350.50"),
                                "stockQuantity", 99,
                                "lowStockThreshold", 5,
                                "version", v0))))
                .andExpect(status().isConflict());

        // Single-unit part for last-item contention
        MvcResult singleUnitRes = mockMvc.perform(post("/api/spare-parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "partName", "Rare OEM Hinge",
                                "sku", "HNG-1",
                                "unitPrice", new BigDecimal("200.00"),
                                "stockQuantity", 1,
                                "lowStockThreshold", 2))))
                .andExpect(status().isCreated())
                .andReturn();
        long rarePartId = objectMapper.readTree(singleUnitRes.getResponse().getContentAsString()).get("id").asLong();

        // Create two IN_REPAIR jobs (one for tech1 with 250 advance, one for tech2)
        Instant slot14 = ZonedDateTime.of(LocalDate.now(IST).plusDays(1), LocalTime.of(14, 0), IST).toInstant();
        JobCard job1 = createInRepairJob("TV-2026-0101", tech1, slot14, new BigDecimal("1500.00"), new BigDecimal("250.00"));
        JobCard job2 = createInRepairJob("TV-2026-0102", tech2, slot14, new BigDecimal("1500.00"), BigDecimal.ZERO);

        // Missing or invalid Idempotency-Key -> 400
        mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.Idempotency-Key").isNotEmpty());

        // Idempotent part deduction (2 x 350.50 = 701.00)
        String reqKey = UUID.randomUUID().toString();
        mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", reqKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partsSubtotal").value(701.00));

        // Replay same key + same payload -> 200 without second deduction (stock stays 8)
        mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", reqKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parts.length()").value(1));
        assertThat(sparePartRepository.findById(partId).orElseThrow().getStockQuantity()).isEqualTo(8);

        // Replay same key + different payload -> 409
        mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", reqKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 3))))
                .andExpect(status().isConflict());

        // Exceed estimate cap (adding 3 more x 350.50 exceeds 1500.00) -> 409 AND rolls back stock!
        mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 3))))
                .andExpect(status().isConflict());
        assertThat(sparePartRepository.findById(partId).orElseThrow().getStockQuantity()).isEqualTo(8);

        // Insufficient stock -> 400
        mockMvc.perform(post("/api/job-cards/" + job2.getId() + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 50))))
                .andExpect(status().isBadRequest());
        assertThat(sparePartRepository.findById(partId).orElseThrow().getStockQuantity()).isEqualTo(8);

        // Last-item contention on rarePartId (stock = 1): tech1 on job1 vs tech2 on job2 concurrently
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<Integer> c1 = pool.submit(() -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/job-cards/" + job1.getId() + "/parts")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("sparePartId", rarePartId, "quantityUsed", 1))))
                    .andReturn().getResponse().getStatus();
        });
        Future<Integer> c2 = pool.submit(() -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/job-cards/" + job2.getId() + "/parts")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech2Token)
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("sparePartId", rarePartId, "quantityUsed", 1))))
                    .andReturn().getResponse().getStatus();
        });
        ready.await();
        go.countDown();
        assertThat(List.of(c1.get(), c2.get())).containsExactlyInAnyOrder(200, 400);
        pool.shutdown();
        assertThat(sparePartRepository.findById(rarePartId).orElseThrow().getStockQuantity()).isEqualTo(0);
    }

    @Test
    void verifiesAdminOperationsBillingInvoicePdfAndShopLocalDashboardBoundaries() throws Exception {
        LocalDate tomorrow = LocalDate.now(IST).plusDays(1);
        Instant slot14 = ZonedDateTime.of(tomorrow, LocalTime.of(14, 0), IST).toInstant();
        Instant slot16 = ZonedDateTime.of(tomorrow, LocalTime.of(16, 0), IST).toInstant();

        // 1. Admin creates spare part
        MvcResult spRes = mockMvc.perform(post("/api/spare-parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "partName", "Thermal Paste",
                                "sku", "TP-INV-1",
                                "unitPrice", new BigDecimal("350.50"),
                                "stockQuantity", 20,
                                "lowStockThreshold", 5))))
                .andExpect(status().isCreated())
                .andReturn();
        long partId = objectMapper.readTree(spRes.getResponse().getContentAsString()).get("id").asLong();

        // 2. Admin creates phone booking with serialOrImei and 250 advance
        MvcResult adminCreateRes = mockMvc.perform(post("/api/job-cards")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Priya Nair"),
                                Map.entry("phone", "9845012345"),
                                Map.entry("email", "priya@example.test"),
                                Map.entry("deviceType", "LAPTOP"),
                                Map.entry("deviceBrandModel", "HP Spectre x360"),
                                Map.entry("serialOrImei", "IMEI-5CD2418KLP"),
                                Map.entry("reportedIssues", List.of(Map.of(
                                        "category", "THERMAL_COOLING",
                                        "symptom", "Overheats during calls"))),
                                Map.entry("area", "HSR Layout"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560102"),
                                Map.entry("addressLine", "27 Main Road"),
                                Map.entry("visitStart", slot14.toString()),
                                Map.entry("advancePaid", new BigDecimal("250.00")),
                                Map.entry("taxPercent", new BigDecimal("18.00"))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        JsonNode created = objectMapper.readTree(adminCreateRes.getResponse().getContentAsString());
        long jobId = created.get("jobId").asLong();
        String jobNumber = created.get("jobNumber").asString();
        String initialCode = created.get("trackingCode").asString();

        // Customer lookup finds existing customer without phone in URL
        mockMvc.perform(post("/api/customers/lookup")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("phone", "+91 98450-12345"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.customer.phone").value("+919845012345"));

        mockMvc.perform(post("/api/customers/lookup")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("phone", "9000000000"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(false));

        // Admin reschedules OPEN job
        JobCard loadedOpen = jobCardRepository.findById(jobId).orElseThrow();
        MvcResult reschedRes = mockMvc.perform(patch("/api/job-cards/" + jobId + "/schedule")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot16.toString(),
                                "version", loadedOpen.getVersion()))))
                .andExpect(status().isOk())
                .andReturn();
        long ver = objectMapper.readTree(reschedRes.getResponse().getContentAsString()).get("version").asLong();

        // Admin rotates tracking code -> old fails 404, new succeeds 200
        MvcResult rotatedRes = mockMvc.perform(post("/api/job-cards/" + jobId + "/tracking-code")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        String newCode = objectMapper.readTree(rotatedRes.getResponse().getContentAsString()).get("trackingCode").asString();
        ver = jobCardRepository.findById(jobId).orElseThrow().getVersion();

        mockMvc.perform(get("/api/public/track/" + jobNumber).header("X-Tracking-Code", initialCode))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/public/track/" + jobNumber).header("X-Tracking-Code", newCode))
                .andExpect(status().isOk());

        // Invoice rejected before closure -> 409
        mockMvc.perform(get("/api/job-cards/" + jobId + "/invoice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Tech1 accepts -> admin cannot deactivate tech1 while active visit exists (409)
        MvcResult acceptRes = mockMvc.perform(post("/api/job-cards/" + jobId + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", ver))))
                .andExpect(status().isOk())
                .andReturn();
        ver = objectMapper.readTree(acceptRes.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(patch("/api/users/technicians/" + tech1.getId() + "/active")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("active", false))))
                .andExpect(status().isConflict());

        // Tech1 completes the repair with exact billing example: 2 * 350.50 + 299 = 1000, 18% tax = 180, total = 1180, advance = 250, due = 930
        advanceToDepartureWindow(slot16);
        ver = patchStatus(jobId, "ON_THE_WAY", ver, tech1Token);
        ver = patchStatus(jobId, "ON_SITE", ver, tech1Token);
        ver = approveQuote(jobId, "Dry thermal paste", new BigDecimal("1500.00"), ver, tech1Token);

        MvcResult partAdded = mockMvc.perform(post("/api/job-cards/" + jobId + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", partId, "quantityUsed", 2))))
                .andExpect(status().isOk())
                .andReturn();
        ver = objectMapper.readTree(partAdded.getResponse().getContentAsString()).get("version").asLong();

        MvcResult laborUpdated = mockMvc.perform(patch("/api/job-cards/" + jobId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "IN_REPAIR",
                                "laborCharge", new BigDecimal("299.00"),
                                "version", ver))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partsSubtotal").value(701.00))
                .andExpect(jsonPath("$.taxAmount").value(180.00))
                .andExpect(jsonPath("$.totalCost").value(1180.00))
                .andExpect(jsonPath("$.balanceDue").value(930.00))
                .andReturn();
        ver = objectMapper.readTree(laborUpdated.getResponse().getContentAsString()).get("version").asLong();

        String issueId = jobCardRepository.findById(jobId).orElseThrow().getReportedIssues().get(0).issueId();
        MvcResult issueRes = mockMvc.perform(patch("/api/job-cards/" + jobId + "/issues/" + issueId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "outcome", "FIXED",
                                "resolution", "Cleaned heatsink and applied paste",
                                "version", ver))))
                .andExpect(status().isOk())
                .andReturn();
        ver = objectMapper.readTree(issueRes.getResponse().getContentAsString()).get("version").asLong();

        JobCard readyForClose = jobCardRepository.findById(jobId).orElseThrow();
        String completionOtp = trackingCodeCipher.decrypt(readyForClose.getQuoteOtpEncrypted());
        mockMvc.perform(post("/api/job-cards/" + jobId + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Thermal repair verified.",
                                "completionOtp", completionOtp,
                                "version", ver))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Now tech1 has no active visits -> admin can deactivate tech1 and create new technician
        mockMvc.perform(patch("/api/users/technicians/" + tech1.getId() + "/active")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("active", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(post("/api/users/technicians")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Suresh Patel",
                                "email", "tech3@techvisit.test",
                                "password", "tech1234",
                                "specialty", "Tablets"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(get("/api/users/technicians")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        mockMvc.perform(get("/api/users/technicians/" + tech1.getId() + "/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(tech1.getId()))
                .andExpect(jsonPath("$.fullName").value(tech1.getFullName()))
                .andExpect(jsonPath("$.completedJobsCount").value(1))
                .andExpect(jsonPath("$.ratingBreakdown.length()").value(5))
                .andExpect(jsonPath("$.recentJobs[0].jobNumber").value(jobNumber));

        // Download and inspect OpenPDF invoice
        MvcResult pdfResult = mockMvc.perform(get("/api/job-cards/" + jobId + "/invoice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"invoice-" + jobNumber + ".pdf\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();

        byte[] pdfBytes = pdfResult.getResponse().getContentAsByteArray();
        try (PdfReader reader = new PdfReader(pdfBytes)) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("TechVisit Service Center", jobNumber, "Priya Nair", "+919845012345",
                    "HP Spectre x360", "IMEI-5CD2418KLP", "Thermal Paste", "TP-INV-1",
                    "INR 701.00", "INR 299.00", "INR 180.00", "INR 1180.00", "INR 250.00", "INR 930.00");
        }

        // Multi-page PDF verification with 30 line items
        JobCard multiPageJob = createCompletedJobWithManyParts("TV-2026-0888", tech2);
        MvcResult multiPdfRes = mockMvc.perform(get("/api/job-cards/" + multiPageJob.getId() + "/invoice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        try (PdfReader reader = new PdfReader(multiPdfRes.getResponse().getContentAsByteArray())) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(2);
        }

        // Dashboard HTTP summary check + shop-local Asia/Kolkata midnight boundary check
        mockMvc.perform(get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRevenue").isNumber());

        clock.reset();
        adminToken = login("admin@techvisit.test", "admin1234");
        tech2Token = login("tech2@techvisit.test", "tech1234");
        verifyLocalDateBoundaryMetrics();
    }

    @Test
    void retainsPriorApprovedQuoteAndChargesWhenRevisitRevisionIsDeclinedOnSite() throws Exception {
        LocalDate day1 = LocalDate.now(IST).plusDays(1);
        LocalDate day2 = LocalDate.now(IST).plusDays(2);
        Instant slot1 = ZonedDateTime.of(day1, LocalTime.of(10, 0), IST).toInstant();
        Instant slot2 = ZonedDateTime.of(day2, LocalTime.of(12, 0), IST).toInstant();

        // Create INR 1,000 battery with stock = 5
        MvcResult batteryRes = mockMvc.perform(post("/api/spare-parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "partName", "OEM Battery Pack",
                                "sku", "BAT-REV-1000",
                                "unitPrice", new BigDecimal("1000.00"),
                                "stockQuantity", 5,
                                "lowStockThreshold", 2))))
                .andExpect(status().isCreated())
                .andReturn();
        long batteryId = objectMapper.readTree(batteryRes.getResponse().getContentAsString()).get("id").asLong();

        // Intake via admin booking
        MvcResult createdRes = mockMvc.perform(post("/api/job-cards")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "Karan Verma"),
                                Map.entry("phone", "9876598765"),
                                Map.entry("deviceType", "LAPTOP"),
                                Map.entry("deviceBrandModel", "Asus ZenBook 14"),
                                Map.entry("reportedIssues", List.of(
                                        Map.of("category", "POWER_BATTERY", "symptom", "Battery drains quickly"),
                                        Map.of("category", "DISPLAY_SCREEN", "symptom", "Backlight flickers intermittently")
                                )),
                                Map.entry("area", "Indiranagar"),
                                Map.entry("city", "Bengaluru"),
                                Map.entry("postalCode", "560038"),
                                Map.entry("addressLine", "10 CMH Road"),
                                Map.entry("visitStart", slot1.toString()),
                                Map.entry("taxPercent", new BigDecimal("18.00"))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = objectMapper.readTree(createdRes.getResponse().getContentAsString());
        long jobId = created.get("jobId").asLong();
        String jobNumber = created.get("jobNumber").asString();
        String trackingCode = created.get("trackingCode").asString();

        // Accept -> ON_THE_WAY -> ON_SITE -> approve INR 2,000 cap -> IN_REPAIR
        long v = 0L;
        MvcResult acceptRes = mockMvc.perform(post("/api/job-cards/" + jobId + "/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("version", v))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode acceptedJson = objectMapper.readTree(acceptRes.getResponse().getContentAsString());
        v = acceptedJson.get("version").asLong();
        String issue1 = acceptedJson.get("issues").get(0).get("issueId").asString();

        advanceToDepartureWindow(slot1);
        v = patchStatus(jobId, "ON_THE_WAY", v, tech1Token);
        v = patchStatus(jobId, "ON_SITE", v, tech1Token);
        v = approveQuote(jobId, "Battery worn out; display inverter needs inspection", new BigDecimal("2000.00"), v, tech1Token);

        // Deduct 1 battery (INR 1,000) and record INR 300 labor -> 1,300 subtotal + 234 tax = 1,534 total
        MvcResult partAddedRes = mockMvc.perform(post("/api/job-cards/" + jobId + "/parts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sparePartId", batteryId, "quantityUsed", 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partsSubtotal").value(1000.00))
                .andReturn();
        v = objectMapper.readTree(partAddedRes.getResponse().getContentAsString()).get("version").asLong();

        MvcResult laborRes = mockMvc.perform(patch("/api/job-cards/" + jobId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "IN_REPAIR",
                                "laborCharge", new BigDecimal("300.00"),
                                "version", v))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCost").value(1534.00))
                .andReturn();
        v = objectMapper.readTree(laborRes.getResponse().getContentAsString()).get("version").asLong();

        // Mark first issue FIXED, pause IN_REPAIR -> WAITING_FOR_PARTS, reschedule, advance back to ON_SITE
        MvcResult fixedIssueRes = mockMvc.perform(patch("/api/job-cards/" + jobId + "/issues/" + issue1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "outcome", "FIXED",
                                "resolution", "Installed new OEM battery pack",
                                "version", v))))
                .andExpect(status().isOk())
                .andReturn();
        v = objectMapper.readTree(fixedIssueRes.getResponse().getContentAsString()).get("version").asLong();

        v = patchStatus(jobId, "WAITING_FOR_PARTS", v, tech1Token);

        MvcResult revisitRes = mockMvc.perform(post("/api/job-cards/" + jobId + "/revisit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitStart", slot2.toString(),
                                "note", "Returning with display assembly",
                                "version", v))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andReturn();
        v = objectMapper.readTree(revisitRes.getResponse().getContentAsString()).get("version").asLong();

        advanceToDepartureWindow(slot2);
        v = patchStatus(jobId, "ON_THE_WAY", v, tech1Token);
        v = patchStatus(jobId, "ON_SITE", v, tech1Token);

        // Customer declines higher INR 3,500 revision at ON_SITE -> must retain INR 2,000 approved cap & prior charges
        MvcResult declinedRevisionRes = mockMvc.perform(post("/api/job-cards/" + jobId + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", "Full LCD assembly replacement required",
                                "estimatedCost", new BigDecimal("3500.00"),
                                "decision", "DECLINED",
                                "version", v))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedCost").value(2000.00))
                .andExpect(jsonPath("$.estimateDecision").value("APPROVED"))
                .andExpect(jsonPath("$.laborCharge").value(300.00))
                .andExpect(jsonPath("$.totalCost").value(1534.00))
                .andReturn();
        v = objectMapper.readTree(declinedRevisionRes.getResponse().getContentAsString()).get("version").asLong();

        // Close directly from ON_SITE as UNRESOLVED -> all prior authorized work must remain intact
        mockMvc.perform(post("/api/job-cards/" + jobId + "/close")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "summary", "Battery replacement completed; display quote revision declined on site.",
                                "version", v))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRESOLVED"))
                .andExpect(jsonPath("$.estimatedCost").value(2000.00))
                .andExpect(jsonPath("$.laborCharge").value(300.00))
                .andExpect(jsonPath("$.partsSubtotal").value(1000.00))
                .andExpect(jsonPath("$.taxAmount").value(234.00))
                .andExpect(jsonPath("$.totalCost").value(1534.00));

        // Verify stock dropped exactly once (5 -> 4)
        assertThat(sparePartRepository.findById(batteryId).orElseThrow().getStockQuantity()).isEqualTo(4);

        // Verify public tracking, invoice PDF, and dashboard revenue all agree on 1,534.00
        mockMvc.perform(get("/api/public/track/" + jobNumber)
                        .header("X-Tracking-Code", trackingCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRESOLVED"))
                .andExpect(jsonPath("$.estimatedCost").value(2000.00))
                .andExpect(jsonPath("$.laborCharge").value(300.00))
                .andExpect(jsonPath("$.partsSubtotal").value(1000.00))
                .andExpect(jsonPath("$.taxAmount").value(234.00))
                .andExpect(jsonPath("$.totalCost").value(1534.00));

        MvcResult pdfRes = mockMvc.perform(get("/api/job-cards/" + jobId + "/invoice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        try (PdfReader reader = new PdfReader(pdfRes.getResponse().getContentAsByteArray())) {
            String pdfText = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(pdfText).contains("INR 1000.00", "INR 300.00", "INR 234.00", "INR 1534.00");
        }

        mockMvc.perform(get("/api/dashboard/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRevenue").value(1534.00))
                .andExpect(jsonPath("$.unresolvedJobs").value(1));
    }

    private void verifyLocalDateBoundaryMetrics() {
        transactionTemplate.executeWithoutResult(status -> {
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
        });
        Customer c = customerRepository.findAll().get(0);

        // 2026-12-15 23:59:00 IST == 2026-12-15T18:29:00Z
        // 2026-12-16 00:01:00 IST == 2026-12-15T18:31:00Z
        Instant istDec15Late = Instant.parse("2026-12-15T18:29:00Z");
        Instant istDec16Early = Instant.parse("2026-12-15T18:31:00Z");
        Instant refSlot = Instant.parse("2026-12-15T06:30:00Z");

        saveMetricJob("TV-2026-0701", c, tech2, JobStatus.COMPLETED, istDec15Late, new BigDecimal("500.00"), istDec15Late, refSlot);
        saveMetricJob("TV-2026-0702", c, tech2, JobStatus.COMPLETED, istDec16Early, new BigDecimal("750.00"), istDec16Early, refSlot);
        // Closed UNRESOLVED with NO quote approval -> must NOT count in totalRevenue
        saveMetricJob("TV-2026-0703", c, tech2, JobStatus.UNRESOLVED, istDec16Early, new BigDecimal("999.00"), null, refSlot);
        // Expired OPEN slot (visitStart < now)
        saveMetricJob("TV-2026-0704", c, null, JobStatus.OPEN, null, BigDecimal.ZERO, null, Instant.parse("2026-12-15T04:30:00Z"));
        // Pending future OPEN slot (visitStart > now)
        saveMetricJob("TV-2026-0705", c, null, JobStatus.OPEN, null, BigDecimal.ZERO, null, Instant.parse("2026-12-16T08:30:00Z"));

        DashboardService dec15Service = new DashboardService(
                jobCardRepository, sparePartRepository, properties,
                Clock.fixed(Instant.parse("2026-12-15T18:29:30Z"), ZoneOffset.UTC));
        DashboardSummaryResponse dec15Summary = dec15Service.getSummary();
        assertThat(dec15Summary.repairedToday()).isEqualTo(1L);
        assertThat(dec15Summary.unresolvedJobs()).isEqualTo(1L);
        assertThat(dec15Summary.expiredOpenJobs()).isEqualTo(1L);
        assertThat(dec15Summary.pendingJobs()).isEqualTo(1L);
        assertThat(dec15Summary.totalRevenue()).isEqualByComparingTo("1250.00");

        DashboardService dec16Service = new DashboardService(
                jobCardRepository, sparePartRepository, properties,
                Clock.fixed(Instant.parse("2026-12-15T18:35:00Z"), ZoneOffset.UTC));
        assertThat(dec16Service.getSummary().repairedToday()).isEqualTo(1L);
    }

    private void saveMetricJob(
            String jobNumber,
            Customer c,
            User tech,
            JobStatus status,
            Instant completedAt,
            BigDecimal totalCost,
            Instant approvedAt,
            Instant visitStart
    ) {
        transactionTemplate.executeWithoutResult(tx -> {
            JobCard j = new JobCard();
            j.setJobNumber(jobNumber);
            j.setCustomer(c);
            j.setContactName(c.getName());
            j.setTechnician(tech);
            j.setDeviceType(DeviceType.LAPTOP);
            j.setDeviceBrandModel("Metric Laptop");
            j.setReportedIssues(List.of(new ReportedIssue(
                    UUID.randomUUID().toString(), IssueCategory.OTHER, "Symptom", null, IssueOutcome.FIXED, "Fixed")));
            j.setArea("Indiranagar");
            j.setCity("Bengaluru");
            j.setPostalCode("560038");
            j.setAddressLine("Addr");
            j.setVisitStart(visitStart);
            j.setVisitEnd(visitStart.plus(2, ChronoUnit.HOURS));
            j.setStatus(status);
            j.setCompletedAt(completedAt);
            j.setEstimateApprovedAt(approvedAt);
            j.setEstimateDecision(approvedAt != null ? QuoteDecision.APPROVED : null);
            j.setTotalCost(totalCost);
            j.setTrackingCodeHash(TrackingCodeUtils.sha256Hex("METRIC-" + jobNumber));
            j.setCreatedAt(visitStart.minus(1, ChronoUnit.HOURS));
            j.setUpdatedAt(visitStart);
            jobCardRepository.saveAndFlush(j);
        });
    }

    private JobCard createCompletedJobWithManyParts(String jobNumber, User tech) {
        return transactionTemplate.execute(status -> {
            Customer c = customerRepository.findAll().get(0);
            SparePart sp = sparePartRepository.findAll().get(0);
            Instant now = Instant.now(clock);
            JobCard job = new JobCard();
            job.setJobNumber(jobNumber);
            job.setCustomer(c);
            job.setContactName(c.getName());
            job.setTechnician(tech);
            job.setDeviceType(DeviceType.LAPTOP);
            job.setDeviceBrandModel("Workstation Pro 16");
            List<ReportedIssue> issues = new ArrayList<>();
            for (int i = 1; i <= 10; i++) {
                issues.add(new ReportedIssue(
                        UUID.randomUUID().toString(), IssueCategory.OTHER, "Issue #" + i, null, IssueOutcome.FIXED, "Resolved #" + i));
            }
            job.setReportedIssues(issues);
            job.setArea("Indiranagar");
            job.setCity("Bengaluru");
            job.setPostalCode("560038");
            job.setAddressLine("100 Feet Road");
            job.setVisitStart(now.minus(4, ChronoUnit.HOURS));
            job.setVisitEnd(now.minus(2, ChronoUnit.HOURS));
            job.setStatus(JobStatus.COMPLETED);
            job.setAcceptedAt(now.minus(3, ChronoUnit.HOURS));
            job.setFirstDepartedAt(now.minus(3, ChronoUnit.HOURS));
            job.setCompletedAt(now);
            job.setEstimateApprovedAt(now.minus(2, ChronoUnit.HOURS));
            job.setEstimateDecision(QuoteDecision.APPROVED);
            job.setEstimatedCost(new BigDecimal("50000.00"));
            job.setTotalCost(new BigDecimal("10000.00"));
            job.setClosingSummary("Multi-page checklist completed.");
            job.setTrackingCodeHash(TrackingCodeUtils.sha256Hex("MULTI-" + jobNumber));
            job.setCreatedAt(now.minus(5, ChronoUnit.HOURS));
            job.setUpdatedAt(now);
            job = jobCardRepository.saveAndFlush(job);

            for (int i = 1; i <= 25; i++) {
                JobCardPart line = new JobCardPart();
                line.setJobCard(job);
                line.setSparePart(sp);
                line.setQuantityUsed(1);
                line.setUnitPriceAtUse(new BigDecimal("100.00"));
                line.setPartNameAtUse("Component Item #" + i);
                line.setSkuAtUse("SKU-MULTI-" + i);
                line.setAddedAt(now.minus(1, ChronoUnit.HOURS));
                line.setRequestKey(UUID.randomUUID().toString());
                jobCardPartRepository.save(line);
            }
            jobCardPartRepository.flush();
            return job;
        });
    }

    private JobCard createInRepairJob(
            String jobNumber,
            User tech,
            Instant visitStart,
            BigDecimal estimatedCost,
            BigDecimal advancePaid
    ) {
        return transactionTemplate.execute(status -> {
            Customer c = customerRepository.findByPhone("+919876500000").orElseGet(() -> {
                Customer created = new Customer();
                created.setName("Inventory Test Customer");
                created.setPhone("+919876500000");
                created.setCreatedAt(Instant.now(clock));
                return customerRepository.saveAndFlush(created);
            });
            Instant now = Instant.now(clock);
            JobCard job = new JobCard();
            job.setJobNumber(jobNumber);
            job.setCustomer(c);
            job.setContactName(c.getName());
            job.setTechnician(tech);
            job.setDeviceType(DeviceType.LAPTOP);
            job.setDeviceBrandModel("Dell Latitude 7430");
            job.setReportedIssues(List.of(new ReportedIssue(
                    UUID.randomUUID().toString(), IssueCategory.THERMAL_COOLING, "Overheats", null, IssueOutcome.PENDING, null)));
            job.setArea("Koramangala");
            job.setCity("Bengaluru");
            job.setPostalCode("560034");
            job.setAddressLine("80 Feet Rd");
            job.setVisitStart(visitStart);
            job.setVisitEnd(visitStart.plus(2, ChronoUnit.HOURS));
            job.setStatus(JobStatus.IN_REPAIR);
            job.setAcceptedAt(now.minus(20, ChronoUnit.MINUTES));
            job.setFirstDepartedAt(now.minus(15, ChronoUnit.MINUTES));
            job.setDiagnosis("Thermal service");
            job.setEstimatedCost(estimatedCost);
            job.setEstimateDecision(QuoteDecision.APPROVED);
            job.setEstimateApprovedAt(now.minus(5, ChronoUnit.MINUTES));
            job.setAdvancePaid(advancePaid);
            job.setTrackingCodeHash(TrackingCodeUtils.sha256Hex("CODE-" + jobNumber));
            job.setCreatedAt(now.minus(1, ChronoUnit.HOURS));
            job.setUpdatedAt(now);
            return jobCardRepository.saveAndFlush(job);
        });
    }

    private long patchStatus(Long jobId, String statusVal, long version, String token) throws Exception {
        MvcResult res = mockMvc.perform(patch("/api/job-cards/" + jobId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", statusVal, "version", version))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("version").asLong();
    }

    private long approveQuote(Long jobId, String diagnosis, BigDecimal estimatedCost, long version, String token) throws Exception {
        JobCard job = jobCardRepository.findById(jobId).orElseThrow();
        String otp = trackingCodeCipher.decrypt(job.getQuoteOtpEncrypted());
        MvcResult res = mockMvc.perform(post("/api/job-cards/" + jobId + "/quote")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "diagnosis", diagnosis,
                                "estimatedCost", estimatedCost,
                                "decision", "APPROVED",
                                "approvalOtp", otp,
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
    }

    private User createUser(String fullName, String email, String rawPassword, Role role, String specialty) {
        return transactionTemplate.execute(status -> {
            User user = new User();
            user.setFullName(fullName);
            user.setEmail(email);
            user.setPassword(passwordEncoder.encode(rawPassword));
            user.setRole(role);
            user.setActive(true);
            user.setSpecialty(specialty);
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
