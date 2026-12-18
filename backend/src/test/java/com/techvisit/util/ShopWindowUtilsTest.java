package com.techvisit.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.techvisit.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ShopWindowUtilsTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Test
    void returnsOnlyFutureShopWindowsInConfiguredZone() {
        // 2026-12-15 11:30 IST == 06:00 UTC -> 10:00 slot passed, 12:00/14:00/16:00 remain
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-15T06:00:00Z"), ZoneOffset.UTC);
        var slots = ShopWindowUtils.availableWindowsForDate(LocalDate.of(2026, 12, 15), IST, fixedClock);

        assertThat(slots).hasSize(3);
        assertThat(slots.get(0).visitStart()).isEqualTo(Instant.parse("2026-12-15T06:30:00Z"));
        assertThat(slots.get(0).visitEnd()).isEqualTo(Instant.parse("2026-12-15T08:30:00Z"));
        assertThat(slots.get(2).visitStart()).isEqualTo(Instant.parse("2026-12-15T10:30:00Z"));
    }

    @Test
    void rejectsNonSlotHoursAndPastWindows() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-15T06:00:00Z"), ZoneOffset.UTC);

        // Past 10:00 IST (04:30 UTC)
        assertThatThrownBy(() -> ShopWindowUtils.validateFutureShopWindow(
                Instant.parse("2026-12-15T04:30:00Z"), IST, fixedClock))
                .isInstanceOf(BadRequestException.class);

        // Invalid hour 11:00 IST (05:30 UTC) / 13:00 IST (07:30 UTC)
        assertThatThrownBy(() -> ShopWindowUtils.validateFutureShopWindow(
                Instant.parse("2026-12-15T07:30:00Z"), IST, fixedClock))
                .isInstanceOf(BadRequestException.class);
    }
}
