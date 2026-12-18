package com.techvisit.dto.admin;

import java.math.BigDecimal;

public record DashboardSummaryResponse(
        long pendingJobs,
        long inProgressJobs,
        long repairedToday,
        long lowStockPartsCount,
        BigDecimal totalRevenue,
        long unresolvedJobs,
        long expiredOpenJobs
) {
}
