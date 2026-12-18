package com.techvisit.util;

import com.techvisit.entity.JobCard;
import com.techvisit.entity.JobCardPart;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;

/**
 * Canonical billing computation matching Section 6.3 of the system contract.
 */
public final class PricingCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private PricingCalculator() {
    }

    public record Breakdown(
            BigDecimal partsSubtotal,
            BigDecimal laborCharge,
            BigDecimal subtotal,
            BigDecimal taxAmount,
            BigDecimal totalCost,
            BigDecimal advancePaid,
            BigDecimal balanceDue
    ) {
    }

    public static Breakdown calculate(
            Collection<JobCardPart> parts,
            BigDecimal laborCharge,
            BigDecimal taxPercent,
            BigDecimal advancePaid
    ) {
        BigDecimal partsSum = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (parts != null) {
            for (JobCardPart part : parts) {
                BigDecimal qty = BigDecimal.valueOf(part.getQuantityUsed());
                BigDecimal line = part.getUnitPriceAtUse().multiply(qty).setScale(2, RoundingMode.HALF_UP);
                partsSum = partsSum.add(line);
            }
        }

        BigDecimal labor = scale2(laborCharge);
        BigDecimal subtotal = partsSum.add(labor).setScale(2, RoundingMode.HALF_UP);
        BigDecimal taxPct = taxPercent == null ? BigDecimal.ZERO : taxPercent;
        BigDecimal taxAmount = subtotal.multiply(taxPct)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal totalCost = subtotal.add(taxAmount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal advance = scale2(advancePaid);
        BigDecimal balanceDue = totalCost.subtract(advance).setScale(2, RoundingMode.HALF_UP);

        return new Breakdown(partsSum, labor, subtotal, taxAmount, totalCost, advance, balanceDue);
    }

    public static Breakdown calculateForJob(JobCard job, Collection<JobCardPart> parts) {
        boolean authorized = job.getEstimateApprovedAt() != null;
        return calculate(
                authorized ? parts : List.of(),
                authorized ? job.getLaborCharge() : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                job.getTaxPercent(),
                job.getAdvancePaid()
        );
    }

    public static BigDecimal scale2(BigDecimal value) {
        return value == null
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }
}
