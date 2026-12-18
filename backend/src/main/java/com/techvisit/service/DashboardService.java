package com.techvisit.service;

import com.techvisit.config.TechVisitProperties;
import com.techvisit.dto.admin.DashboardSummaryResponse;
import com.techvisit.enums.JobStatus;
import com.techvisit.repository.JobCardRepository;
import com.techvisit.repository.SparePartRepository;
import com.techvisit.util.PricingCalculator;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final JobCardRepository jobCardRepository;
    private final SparePartRepository sparePartRepository;
    private final TechVisitProperties properties;
    private final Clock clock;

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getSummary() {
        Instant now = Instant.now(clock);
        ZoneId shopZone = properties.getShop().getTimeZone();
        LocalDate today = now.atZone(shopZone).toLocalDate();
        Instant dayStartUtc = today.atStartOfDay(shopZone).toInstant();
        Instant nextDayStartUtc = today.plusDays(1).atStartOfDay(shopZone).toInstant();

        long pendingJobs = jobCardRepository.countByStatusAndVisitStartGreaterThanEqual(JobStatus.OPEN, now);
        long expiredOpenJobs = jobCardRepository.countByStatusAndVisitStartLessThan(JobStatus.OPEN, now);
        long inProgressJobs = jobCardRepository.countByStatusIn(JobStatusPolicy.ACTIVE_ASSIGNED_STATUSES);
        long repairedToday = jobCardRepository.countByStatusAndCompletedAtWindow(
                JobStatus.COMPLETED,
                dayStartUtc,
                nextDayStartUtc
        );
        long lowStockPartsCount = sparePartRepository.countLowStockParts();
        BigDecimal totalRevenue = PricingCalculator.scale2(
                jobCardRepository.sumClosedAuthorizedRevenue(JobStatusPolicy.INVOICEABLE_CLOSED_STATUSES)
        );
        long unresolvedJobs = jobCardRepository.countByStatus(JobStatus.UNRESOLVED);

        return new DashboardSummaryResponse(
                pendingJobs,
                inProgressJobs,
                repairedToday,
                lowStockPartsCount,
                totalRevenue,
                unresolvedJobs,
                expiredOpenJobs
        );
    }
}
