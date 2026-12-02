package com.nova.common.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * Pure, reusable financial-date rules for Nova. This is the small foundation the
 * later recurrence engine will build on; it deliberately does not schedule or
 * persist anything.
 *
 * <p><b>Month-end anchoring.</b> A recurrence stores the original requested day
 * (for example the 31st). Each occurrence is computed from that anchor — never from
 * the previously clamped occurrence — so January 31 becomes February 28/29, then
 * returns to March 31. This avoids the classic date-drift bug.</p>
 *
 * <p><b>Date-only vs. timestamps.</b> Financial dates are {@link LocalDate} values.
 * They are projected to an instant only at the user's zone boundary. A date never
 * shifts merely because it was converted through UTC.</p>
 */
public final class FinancialDates {

    private FinancialDates() {
    }

    /**
     * The occurrence {@code monthsElapsed} months after {@code anchor}, preserving
     * the anchor's requested day-of-month where the target month allows it and
     * clamping to the target month's last day otherwise.
     *
     * @throws IllegalArgumentException when {@code monthsElapsed} is negative
     */
    public static LocalDate monthlyOccurrence(LocalDate anchor, long monthsElapsed) {
        if (anchor == null) {
            throw new IllegalArgumentException("Anchor date is required.");
        }
        if (monthsElapsed < 0) {
            throw new IllegalArgumentException("Months elapsed cannot be negative.");
        }
        return anchor.plusMonths(monthsElapsed);
    }

    /**
     * Resolves a requested day-of-month in a specific month, clamping to the month's
     * last day. The caller keeps the original requested day for future occurrences.
     */
    public static LocalDate dayOfMonthClamped(YearMonth month, int requestedDay) {
        if (month == null) {
            throw new IllegalArgumentException("Month is required.");
        }
        if (requestedDay < 1 || requestedDay > 31) {
            throw new IllegalArgumentException("Day of month must be between 1 and 31.");
        }
        return month.atDay(Math.min(requestedDay, month.lengthOfMonth()));
    }

    /** The last calendar day of the date's month. */
    public static LocalDate endOfMonth(LocalDate date) {
        return date.withDayOfMonth(date.lengthOfMonth());
    }

    /** Start of a local financial date in the user's zone, carrying that zone's offset. */
    public static OffsetDateTime startOfDayInZone(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toOffsetDateTime();
    }

    /** The instant at which a local financial date begins in the user's zone. */
    public static Instant startOfDayInstant(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toInstant();
    }

    /** The local financial date an instant falls on in the user's zone. */
    public static LocalDate localDateAt(Instant instant, ZoneId zone) {
        return instant.atZone(zone).toLocalDate();
    }
}
