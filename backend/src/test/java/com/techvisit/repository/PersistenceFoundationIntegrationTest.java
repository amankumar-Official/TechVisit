package com.techvisit.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techvisit.entity.Customer;
import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import com.techvisit.entity.JobStatusHistory;
import com.techvisit.entity.ReportedIssue;
import com.techvisit.entity.SparePart;
import com.techvisit.entity.User;
import com.techvisit.enums.ActorType;
import com.techvisit.enums.DeviceType;
import com.techvisit.enums.IssueCategory;
import com.techvisit.enums.IssueOutcome;
import com.techvisit.enums.JobEventType;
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
import com.techvisit.support.AbstractMySqlIntegrationTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class PersistenceFoundationIntegrationTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private JobCardRepository jobCardRepository;

    @Autowired
    private JobStatusHistoryRepository historyRepository;

    @Autowired
    private SparePartRepository sparePartRepository;

    @Autowired
    private JobCardPartRepository jobCardPartRepository;

    @Autowired
    private RefreshTokenSessionRepository refreshTokenSessionRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    @BeforeEach
    void cleanDatabase() {
        transactionTemplate.executeWithoutResult(status -> {
            jobCardPartRepository.deleteAllInBatch();
            historyRepository.deleteAllInBatch();
            jobCardRepository.deleteAllInBatch();
            sparePartRepository.deleteAllInBatch();
            customerRepository.deleteAllInBatch();
            refreshTokenSessionRepository.deleteAllInBatch();
            userRepository.deleteAllInBatch();
        });
    }

    @Test
    void persistsAndUpdatesMultipleReportedIssuesAndLineItemsAcrossTransactions() {
        Instant baseNow = Instant.parse("2026-12-14T08:00:00Z");
        String issue1Id = UUID.randomUUID().toString();
        String issue2Id = UUID.randomUUID().toString();
        String issue3Id = UUID.randomUUID().toString();
        String requestKey = UUID.randomUUID().toString();

        Long jobId = transactionTemplate.execute(status -> {
            User tech = new User();
            tech.setFullName("Rohan Verma");
            tech.setEmail("rohan@techvisit.local");
            tech.setPassword("$2a$10$dummybcryptvalueforpersistencetest000000000000000000");
            tech.setRole(Role.TECHNICIAN);
            tech.setSpecialty("Laptops & Thermal Repair");
            tech.setCreatedAt(baseNow);
            tech = userRepository.save(tech);

            Customer customer = new Customer();
            customer.setName("Ananya Sharma");
            customer.setPhone("+919876543210");
            customer.setEmail("ananya@example.com");
            customer.setCreatedAt(baseNow);
            customer = customerRepository.save(customer);

            SparePart thermalPaste = new SparePart();
            thermalPaste.setPartName("High-Conductivity Thermal Paste");
            thermalPaste.setSku("TP-COOL-01");
            thermalPaste.setUnitPrice(new BigDecimal("350.50"));
            thermalPaste.setStockQuantity(10);
            thermalPaste.setLowStockThreshold(5);
            thermalPaste = sparePartRepository.save(thermalPaste);

            JobCard job = new JobCard();
            job.setJobNumber("TV-2026-0001");
            job.setCustomer(customer);
            job.setContactName("Ananya Sharma");
            job.setTechnician(tech);
            job.setDeviceType(DeviceType.LAPTOP);
            job.setDeviceBrandModel("Lenovo ThinkPad X1");
            job.setSerialOrImei("SN-X1-9988");
            job.setReportedIssues(List.of(
                    new ReportedIssue(
                            issue1Id,
                            IssueCategory.POWER_BATTERY,
                            "Runs only on charger; battery dies immediately when unplugged",
                            "Charger port feels slightly warm",
                            IssueOutcome.PENDING,
                            null
                    ),
                    new ReportedIssue(
                            issue2Id,
                            IssueCategory.THERMAL_COOLING,
                            "Laptop overheats within 15 minutes of video calls",
                            null,
                            IssueOutcome.PENDING,
                            null
                    ),
                    new ReportedIssue(
                            issue3Id,
                            IssueCategory.KEYBOARD_INPUT,
                            "E and R keys do not respond consistently",
                            "Spilled a few drops of water last month",
                            IssueOutcome.PENDING,
                            null
                    )
            ));
            job.setArea("Indiranagar");
            job.setCity("Bengaluru");
            job.setPostalCode("560038");
            job.setAddressLine("14, 12th Main Road, HAL 2nd Stage");
            job.setVisitInstructions("Call on intercom 204");
            job.setVisitStart(baseNow.plus(2, ChronoUnit.HOURS));
            job.setVisitEnd(baseNow.plus(4, ChronoUnit.HOURS));
            job.setStatus(JobStatus.IN_REPAIR);
            job.setAcceptedAt(baseNow.plus(10, ChronoUnit.MINUTES));
            job.setFirstDepartedAt(baseNow.plus(90, ChronoUnit.MINUTES));
            job.setDiagnosis("Dry thermal paste, degraded battery cell, faulty keyboard ribbon matrix");
            job.setEstimatedCost(new BigDecimal("2500.00"));
            job.setEstimateApprovedAt(baseNow.plus(125, ChronoUnit.MINUTES));
            job.setEstimateDecision(QuoteDecision.APPROVED);
            job.setLaborCharge(new BigDecimal("299.00"));
            job.setTaxPercent(new BigDecimal("18.00"));
            job.setAdvancePaid(new BigDecimal("250.00"));
            job.setTotalCost(new BigDecimal("1180.00"));
            job.setTrackingCodeHash("a".repeat(64));
            job.setCreatedAt(baseNow);
            job.setUpdatedAt(baseNow.plus(130, ChronoUnit.MINUTES));
            job = jobCardRepository.save(job);

            JobStatusHistory publicEvent = new JobStatusHistory();
            publicEvent.setJobCard(job);
            publicEvent.setEventType(JobEventType.CREATED);
            publicEvent.setStatus(JobStatus.OPEN);
            publicEvent.setNote("Booking received for Indiranagar.");
            publicEvent.setInternalOnly(false);
            publicEvent.setActorType(ActorType.CUSTOMER);
            publicEvent.setUpdatedBy(null);
            publicEvent.setChangedAt(baseNow);
            historyRepository.save(publicEvent);

            JobStatusHistory internalNote = new JobStatusHistory();
            internalNote.setJobCard(job);
            internalNote.setEventType(JobEventType.STATUS_CHANGED);
            internalNote.setStatus(JobStatus.IN_REPAIR);
            internalNote.setNote("Keyboard replacement membrane needs warehouse order.");
            internalNote.setInternalOnly(true);
            internalNote.setActorType(ActorType.TECHNICIAN);
            internalNote.setUpdatedBy(tech);
            internalNote.setChangedAt(baseNow.plus(130, ChronoUnit.MINUTES));
            historyRepository.save(internalNote);

            JobCardPart partLine = new JobCardPart();
            partLine.setJobCard(job);
            partLine.setSparePart(thermalPaste);
            partLine.setQuantityUsed(2);
            partLine.setUnitPriceAtUse(thermalPaste.getUnitPrice());
            partLine.setPartNameAtUse(thermalPaste.getPartName());
            partLine.setSkuAtUse(thermalPaste.getSku());
            partLine.setAddedAt(baseNow.plus(135, ChronoUnit.MINUTES));
            partLine.setRequestKey(requestKey);
            jobCardPartRepository.save(partLine);

            return job.getId();
        });

        assertThat(jobId).isNotNull();

        // Reload in a separate transaction and verify all 3 JSON issues, amounts, timestamps, and history filtering
        Long versionAfterCreate = transactionTemplate.execute(status -> {
            JobCard loaded = jobCardRepository.findDetailByJobNumber("TV-2026-0001").orElseThrow();
            assertThat(loaded.getCustomer().getPhone()).isEqualTo("+919876543210");
            assertThat(loaded.getTechnician().getFullName()).isEqualTo("Rohan Verma");
            assertThat(loaded.getReportedIssues()).hasSize(3);
            assertThat(loaded.getReportedIssues().get(0).issueId()).isEqualTo(issue1Id);
            assertThat(loaded.getReportedIssues().get(0).privateDetails()).isEqualTo("Charger port feels slightly warm");
            assertThat(loaded.getReportedIssues().get(1).category()).isEqualTo(IssueCategory.THERMAL_COOLING);
            assertThat(loaded.getReportedIssues().get(2).outcome()).isEqualTo(IssueOutcome.PENDING);
            assertThat(loaded.getTotalCost()).isEqualByComparingTo(new BigDecimal("1180.00"));
            assertThat(loaded.getCreatedAt()).isEqualTo(baseNow);

            List<JobStatusHistory> allHistory = historyRepository.findByJobCardIdOrderByChangedAtAscIdAsc(loaded.getId());
            List<JobStatusHistory> publicHistory = historyRepository
                    .findByJobCardIdAndInternalOnlyFalseOrderByChangedAtAscIdAsc(loaded.getId());
            assertThat(allHistory).hasSize(2);
            assertThat(publicHistory).hasSize(1);
            assertThat(publicHistory.get(0).getNote()).isEqualTo("Booking received for Indiranagar.");

            List<JobCardPart> parts = jobCardPartRepository.findByJobCardIdOrderByAddedAtAscIdAsc(loaded.getId());
            assertThat(parts).hasSize(1);
            assertThat(parts.get(0).getQuantityUsed()).isEqualTo(2);
            assertThat(parts.get(0).getUnitPriceAtUse()).isEqualByComparingTo(new BigDecimal("350.50"));
            assertThat(jobCardPartRepository.findByJobCardIdAndRequestKey(loaded.getId(), requestKey)).isPresent();

            return loaded.getVersion();
        });

        // Verify duplicate (job_card_id, request_key) is rejected by uk_job_card_parts_req_key
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            JobCard job = jobCardRepository.findById(jobId).orElseThrow();
            SparePart part = sparePartRepository.findBySkuIgnoreCase("TP-COOL-01").orElseThrow();
            JobCardPart duplicateLine = new JobCardPart();
            duplicateLine.setJobCard(job);
            duplicateLine.setSparePart(part);
            duplicateLine.setQuantityUsed(1);
            duplicateLine.setUnitPriceAtUse(part.getUnitPrice());
            duplicateLine.setPartNameAtUse(part.getPartName());
            duplicateLine.setSkuAtUse(part.getSku());
            duplicateLine.setAddedAt(baseNow.plus(140, ChronoUnit.MINUTES));
            duplicateLine.setRequestKey(requestKey);
            jobCardPartRepository.saveAndFlush(duplicateLine);
        })).isInstanceOf(DataIntegrityViolationException.class);

        // Update reportedIssues by replacing the mapped list (2 FIXED, 1 UNRESOLVED) and verify persistence
        transactionTemplate.executeWithoutResult(status -> {
            JobCard loaded = jobCardRepository.findById(jobId).orElseThrow();
            List<ReportedIssue> updated = List.of(
                    loaded.getReportedIssues().get(0).withOutcome(IssueOutcome.FIXED, "Replaced worn power rail connector."),
                    loaded.getReportedIssues().get(1).withOutcome(IssueOutcome.FIXED, "Cleaned heatsink fan and applied paste."),
                    loaded.getReportedIssues().get(2).withOutcome(
                            IssueOutcome.UNRESOLVED,
                            "Requires OEM keyboard deck replacement; quoted follow-up visit.")
            );
            loaded.setReportedIssues(updated);
            loaded.setStatus(JobStatus.UNRESOLVED);
            loaded.setCompletedAt(baseNow.plus(3, ChronoUnit.HOURS));
            loaded.setClosingSummary("Power and thermal issues fixed; keyboard deck replacement pending.");
            loaded.setUpdatedAt(baseNow.plus(3, ChronoUnit.HOURS));
            jobCardRepository.saveAndFlush(loaded);
        });

        transactionTemplate.executeWithoutResult(status -> {
            JobCard reloaded = jobCardRepository.findById(jobId).orElseThrow();
            assertThat(reloaded.getVersion()).isGreaterThan(versionAfterCreate);
            assertThat(reloaded.getStatus()).isEqualTo(JobStatus.UNRESOLVED);
            assertThat(reloaded.getReportedIssues())
                    .extracting(ReportedIssue::outcome)
                    .containsExactly(IssueOutcome.FIXED, IssueOutcome.FIXED, IssueOutcome.UNRESOLVED);
            assertThat(reloaded.getReportedIssues().get(2).resolution())
                    .contains("OEM keyboard deck replacement");
            assertThat(reloaded.getReportedIssues().get(0).symptom())
                    .isEqualTo("Runs only on charger; battery dies immediately when unplugged");
        });
    }

    @Test
    void enforcesQueueQueriesOverlapChecksConstraintsAndOptimisticLocking() {
        Instant baseNow = Instant.parse("2026-12-15T04:00:00Z");

        Long techId = transactionTemplate.execute(status -> {
            User tech = new User();
            tech.setFullName("Meera Nair");
            tech.setEmail("meera@techvisit.local");
            tech.setPassword("$2a$10$dummybcryptvalueforpersistencetest000000000000000000");
            tech.setRole(Role.TECHNICIAN);
            tech.setCreatedAt(baseNow);
            userRepository.save(tech);

            Customer customer = new Customer();
            customer.setName("Vikram Rao");
            customer.setPhone("+919988776655");
            customer.setCreatedAt(baseNow);
            customerRepository.save(customer);

            // Assigned active visit: 04:30 to 06:30 UTC
            JobCard assigned = buildJobCard("TV-2026-0002", customer, tech, JobStatus.ACCEPTED,
                    DeviceType.MOBILE, "Koramangala", baseNow.plus(30, ChronoUnit.MINUTES), baseNow.plus(150, ChronoUnit.MINUTES), baseNow);
            jobCardRepository.save(assigned);

            // Open future job 1: 08:30 to 10:30 UTC (Koramangala, LAPTOP)
            JobCard openFuture = buildJobCard("TV-2026-0010", customer, null, JobStatus.OPEN,
                    DeviceType.LAPTOP, "Koramangala", baseNow.plus(270, ChronoUnit.MINUTES), baseNow.plus(390, ChronoUnit.MINUTES), baseNow);
            jobCardRepository.save(openFuture);

            // Open expired job: 01:00 to 03:00 UTC (before baseNow)
            JobCard openExpired = buildJobCard("TV-2026-0003", customer, null, JobStatus.OPEN,
                    DeviceType.LAPTOP, "Koramangala", baseNow.minus(3, ChronoUnit.HOURS), baseNow.minus(1, ChronoUnit.HOURS), baseNow);
            jobCardRepository.save(openExpired);

            SparePart lowPart = new SparePart();
            lowPart.setPartName("USB-C Port Module");
            lowPart.setSku("PORT-USBC-1");
            lowPart.setUnitPrice(new BigDecimal("450.00"));
            lowPart.setStockQuantity(3);
            lowPart.setLowStockThreshold(5);
            sparePartRepository.save(lowPart);

            return tech.getId();
        });

        transactionTemplate.executeWithoutResult(status -> {
            assertThat(jobCardRepository.findMaxValidJobNumberByPrefix("TV-2026-%", 12)).contains("TV-2026-0010");
            assertThat(sparePartRepository.countLowStockParts()).isEqualTo(1L);

            Page<JobCard> available = jobCardRepository.findAvailableOpenJobs(
                    JobStatus.OPEN,
                    baseNow,
                    "koramangala",
                    DeviceType.LAPTOP,
                    PageRequest.of(0, 20)
            );
            assertThat(available.getTotalElements()).isEqualTo(1);
            assertThat(available.getContent().get(0).getJobNumber()).isEqualTo("TV-2026-0010");

            Set<JobStatus> activeStatuses = Set.of(
                    JobStatus.ACCEPTED, JobStatus.ON_THE_WAY, JobStatus.ON_SITE,
                    JobStatus.IN_REPAIR, JobStatus.WAITING_FOR_PARTS);

            // Overlapping slot (05:30 to 07:30) conflicts with 04:30 to 06:30
            assertThat(jobCardRepository.existsOverlappingActiveVisit(
                    techId, activeStatuses,
                    baseNow.plus(90, ChronoUnit.MINUTES), baseNow.plus(210, ChronoUnit.MINUTES), null))
                    .isTrue();

            // Back-to-back slot (06:30 to 08:30) is allowed
            assertThat(jobCardRepository.existsOverlappingActiveVisit(
                    techId, activeStatuses,
                    baseNow.plus(150, ChronoUnit.MINUTES), baseNow.plus(270, ChronoUnit.MINUTES), null))
                    .isFalse();
        });

        // Verify unique constraint on duplicate phone
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            Customer duplicate = new Customer();
            duplicate.setName("Duplicate Phone");
            duplicate.setPhone("+919988776655");
            duplicate.setCreatedAt(baseNow);
            customerRepository.saveAndFlush(duplicate);
        })).isInstanceOf(DataIntegrityViolationException.class);

        // Verify SQL CHECK constraint rejects negative stock quantity
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            entityManager.createNativeQuery(
                    "INSERT INTO spare_parts (part_name, sku, unit_price, stock_quantity, low_stock_threshold, version) "
                            + "VALUES ('Bad Stock', 'BAD-STK-1', 100.00, -1, 5, 0)")
                    .executeUpdate();
        })).isInstanceOf(Exception.class);

        // Verify SQL CHECK constraint rejects invalid tax_percent > 100
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            Customer c = customerRepository.findByPhone("+919988776655").orElseThrow();
            entityManager.createNativeQuery(
                    "INSERT INTO job_cards (job_number, customer_id, contact_name, device_type, device_brand_model, "
                            + "reported_issues, area, city, postal_code, address_line, visit_start, visit_end, "
                            + "status, labor_charge, tax_percent, advance_paid, total_cost, tracking_code_hash, "
                            + "created_at, updated_at, version) "
                            + "VALUES ('TV-2026-9999', :cid, 'Test', 'LAPTOP', 'Test Model', '[]', 'Area', 'City', "
                            + "'560001', 'Addr', NOW(6), DATE_ADD(NOW(6), INTERVAL 2 HOUR), 'OPEN', 0.00, 120.00, "
                            + "0.00, 0.00, 'hash', NOW(6), NOW(6), 0)")
                    .setParameter("cid", c.getId())
                    .executeUpdate();
        })).isInstanceOf(Exception.class);

        // Verify optimistic locking @Version conflict on SparePart
        SparePart firstReader = sparePartRepository.findBySkuIgnoreCase("PORT-USBC-1").orElseThrow();
        SparePart secondReader = sparePartRepository.findBySkuIgnoreCase("PORT-USBC-1").orElseThrow();

        transactionTemplate.executeWithoutResult(status -> {
            firstReader.setStockQuantity(2);
            sparePartRepository.saveAndFlush(firstReader);
        });

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            secondReader.setStockQuantity(1);
            sparePartRepository.saveAndFlush(secondReader);
        })).isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    private JobCard buildJobCard(
            String jobNumber,
            Customer customer,
            User tech,
            JobStatus status,
            DeviceType deviceType,
            String area,
            Instant visitStart,
            Instant visitEnd,
            Instant createdAt
    ) {
        JobCard job = new JobCard();
        job.setJobNumber(jobNumber);
        job.setCustomer(customer);
        job.setContactName(customer.getName());
        job.setTechnician(tech);
        job.setDeviceType(deviceType);
        job.setDeviceBrandModel("Pixel 8 Pro");
        job.setReportedIssues(List.of(new ReportedIssue(
                UUID.randomUUID().toString(),
                IssueCategory.PORTS_CONNECTIVITY,
                "Loose USB-C charging port",
                null,
                IssueOutcome.PENDING,
                null
        )));
        job.setArea(area);
        job.setCity("Bengaluru");
        job.setPostalCode("560034");
        job.setAddressLine("80 Feet Road");
        job.setVisitStart(visitStart);
        job.setVisitEnd(visitEnd);
        job.setStatus(status);
        job.setTrackingCodeHash("b".repeat(64));
        job.setCreatedAt(createdAt);
        job.setUpdatedAt(createdAt);
        return job;
    }
}
