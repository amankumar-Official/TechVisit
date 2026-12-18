package com.techvisit.util;

import com.techvisit.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Generates and validates 2-hour visit windows in the configured shop time zone.
 */
public final class ShopWindowUtils {

    private static final int[] WINDOW_START_HOURS = {10, 12, 14, 16};
    public static final int WINDOW_DURATION_HOURS = 2;

    private ShopWindowUtils() {
    }

    public record SlotWindow(Instant visitStart, Instant visitEnd, ZoneId timeZone) {
    }

    public static List<SlotWindow> availableWindowsForDate(LocalDate date, ZoneId shopZone, Clock clock) {
        if (date == null) {
            throw new BadRequestException("Date is required.", Map.of("date", "Date is required."));
        }
        Instant now = Instant.now(clock);
        List<SlotWindow> slots = new ArrayList<>(WINDOW_START_HOURS.length);
        for (int hour : WINDOW_START_HOURS) {
            ZonedDateTime zStart = ZonedDateTime.of(date, LocalTime.of(hour, 0), shopZone);
            Instant start = zStart.toInstant();
            if (start.isAfter(now)) {
                Instant end = zStart.plusHours(WINDOW_DURATION_HOURS).toInstant();
                slots.add(new SlotWindow(start, end, shopZone));
            }
        }
        return slots;
    }

    public static SlotWindow validateFutureShopWindow(Instant visitStart, ZoneId shopZone, Clock clock) {
        if (visitStart == null) {
            throw new BadRequestException(
                    "Visit window start time is required.",
                    Map.of("visitStart", "Select a valid 2-hour visit window.")
            );
        }
        Instant now = Instant.now(clock);
        if (!visitStart.isAfter(now)) {
            throw new BadRequestException(
                    "Selected visit window must be in the future.",
                    Map.of("visitStart", "Select a future 2-hour visit window.")
            );
        }
        ZonedDateTime localStart = visitStart.atZone(shopZone);
        if (localStart.getMinute() != 0 || localStart.getSecond() != 0 || localStart.getNano() != 0) {
            throw new BadRequestException(
                    "Visit window must start on an exact shop slot hour (10:00, 12:00, 14:00, or 16:00).",
                    Map.of("visitStart", "Select one of the shop windows: 10:00, 12:00, 14:00, or 16:00.")
            );
        }
        int hour = localStart.getHour();
        boolean validHour = false;
        for (int allowed : WINDOW_START_HOURS) {
            if (allowed == hour) {
                validHour = true;
                break;
            }
        }
        if (!validHour) {
            throw new BadRequestException(
                    "Visit window must be one of 10:00-12:00, 12:00-14:00, 14:00-16:00, or 16:00-18:00 in " + shopZone + ".",
                    Map.of("visitStart", "Select one of the shop windows: 10:00-12:00, 12:00-14:00, 14:00-16:00, or 16:00-18:00.")
            );
        }
        Instant visitEnd = localStart.plusHours(WINDOW_DURATION_HOURS).toInstant();
        return new SlotWindow(visitStart, visitEnd, shopZone);
    }
}
