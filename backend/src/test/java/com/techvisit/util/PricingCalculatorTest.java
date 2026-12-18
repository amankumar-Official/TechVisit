package com.techvisit.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.techvisit.entity.JobCardPart;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PricingCalculatorTest {

    @Test
    void matchesContractBillingExamplesWithHalfUpRounding() {
        JobCardPart part = new JobCardPart();
        part.setQuantityUsed(2);
        part.setUnitPriceAtUse(new BigDecimal("350.50"));

        PricingCalculator.Breakdown breakdown = PricingCalculator.calculate(
                List.of(part),
                new BigDecimal("299.00"),
                new BigDecimal("18.00"),
                new BigDecimal("250.00")
        );

        assertThat(breakdown.partsSubtotal()).isEqualByComparingTo("701.00");
        assertThat(breakdown.subtotal()).isEqualByComparingTo("1000.00");
        assertThat(breakdown.taxAmount()).isEqualByComparingTo("180.00");
        assertThat(breakdown.totalCost()).isEqualByComparingTo("1180.00");
        assertThat(breakdown.balanceDue()).isEqualByComparingTo("930.00");

        // Half-up edge check: 100.25 at 18% = 18.045 -> 18.05
        PricingCalculator.Breakdown halfUp = PricingCalculator.calculate(
                List.of(),
                new BigDecimal("100.25"),
                new BigDecimal("18.00"),
                new BigDecimal("200.00")
        );
        assertThat(halfUp.taxAmount()).isEqualByComparingTo("18.05");
        assertThat(halfUp.totalCost()).isEqualByComparingTo("118.30");
        // Negative balanceDue represents customer credit and is never clamped to zero
        assertThat(halfUp.balanceDue()).isEqualByComparingTo("-81.70");
    }
}
