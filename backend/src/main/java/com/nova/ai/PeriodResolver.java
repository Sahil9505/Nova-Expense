package com.nova.ai;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Component;

/**
 * Resolves the "this month" / "last month" / "this year" style references the
 * copilot understands into UTC half-open windows ({@code [from, to)}), matching
 * the convention used everywhere else in Nova so day-boundary transactions are
 * never double-counted. This is the only place the AI layer reasons about dates;
 * it never recomputes financial aggregates.
 */
@Component
public class PeriodResolver {

    private static final ZoneOffset UTC = ZoneOffset.UTC;

    private final Clock clock;

    public PeriodResolver(Clock clock) {
        this.clock = clock;
    }

    /** Current calendar month, from the 1st at 00:00 UTC to the 1st of next month. */
    public Window currentMonth() {
        LocalDate start = todayUtc().withDayOfMonth(1);
        return new Window(start.atStartOfDay().atOffset(UTC),
                start.plusMonths(1).atStartOfDay().atOffset(UTC));
    }

    /** The month immediately before {@link #currentMonth()}. */
    public Window previousMonth() {
        LocalDate start = todayUtc().withDayOfMonth(1).minusMonths(1);
        return new Window(start.atStartOfDay().atOffset(UTC),
                start.plusMonths(1).atStartOfDay().atOffset(UTC));
    }

    /** Calendar year to date, from January 1st. */
    public Window yearToDate() {
        LocalDate today = todayUtc();
        LocalDate start = today.withDayOfYear(1);
        return new Window(start.atStartOfDay().atOffset(UTC),
                today.plus(1, ChronoUnit.DAYS).atStartOfDay().atOffset(UTC));
    }

    private LocalDate todayUtc() {
        return LocalDate.ofInstant(clock.instant(), UTC);
    }

    public record Window(OffsetDateTime from, OffsetDateTime to) {
        public String label() {
            return from.toLocalDate().withDayOfMonth(1) + " .. " + to.toLocalDate();
        }
    }
}
