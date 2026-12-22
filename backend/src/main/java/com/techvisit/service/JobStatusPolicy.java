package com.techvisit.service;

import com.techvisit.enums.JobStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

public final class JobStatusPolicy {

    public static final Set<JobStatus> ACTIVE_ASSIGNED_STATUSES = EnumSet.of(
            JobStatus.ACCEPTED,
            JobStatus.ON_THE_WAY,
            JobStatus.ON_SITE,
            JobStatus.IN_REPAIR,
            JobStatus.WAITING_FOR_PARTS
    );

    public static final Set<JobStatus> CONCURRENT_IN_FIELD_STATUSES = EnumSet.of(
            JobStatus.ON_THE_WAY,
            JobStatus.ON_SITE,
            JobStatus.IN_REPAIR
    );

    public static final Set<JobStatus> INVOICEABLE_CLOSED_STATUSES = EnumSet.of(
            JobStatus.COMPLETED,
            JobStatus.UNRESOLVED
    );

    public static final Set<JobStatus> CAPACITY_RESERVING_STATUSES = EnumSet.of(
            JobStatus.OPEN,
            JobStatus.ACCEPTED,
            JobStatus.ON_THE_WAY,
            JobStatus.ON_SITE,
            JobStatus.IN_REPAIR,
            JobStatus.WAITING_FOR_PARTS
    );

    private JobStatusPolicy() {
    }

    public static boolean isActiveAssigned(JobStatus status) {
        return status != null && ACTIVE_ASSIGNED_STATUSES.contains(status);
    }

    public static boolean isInvoiceableClosed(JobStatus status) {
        return status != null && INVOICEABLE_CLOSED_STATUSES.contains(status);
    }

    public static boolean canCancelBeforeDeparture(JobStatus status, Instant firstDepartedAt) {
        return status == JobStatus.OPEN
                || (status == JobStatus.ACCEPTED && firstDepartedAt == null);
    }

    public static boolean isExpired(JobStatus status, boolean hasTechnician, Instant visitStart, Instant now) {
        return status == JobStatus.OPEN
                && !hasTechnician
                && visitStart != null
                && visitStart.isBefore(now);
    }

    public static Instant computeEarliestDepartureTime(Instant visitStart, long earlyStartMinutes) {
        if (visitStart == null) {
            return null;
        }
        return visitStart.minus(Duration.ofMinutes(Math.max(0, earlyStartMinutes)));
    }

    public static boolean canStartTravelAt(
            JobStatus status,
            Instant visitStart,
            long earlyStartMinutes,
            Instant now
    ) {
        if (status != JobStatus.ACCEPTED || visitStart == null || now == null) {
            return false;
        }
        Instant earliest = computeEarliestDepartureTime(visitStart, earlyStartMinutes);
        return earliest == null || !now.isBefore(earliest);
    }

    public static boolean canPatchStatus(JobStatus current, JobStatus target) {
        if (current == null || target == null) {
            return false;
        }
        return switch (current) {
            case ACCEPTED -> target == JobStatus.ON_THE_WAY;
            case ON_THE_WAY -> target == JobStatus.ON_SITE;
            case IN_REPAIR -> target == JobStatus.IN_REPAIR || target == JobStatus.WAITING_FOR_PARTS;
            default -> false;
        };
    }
}
