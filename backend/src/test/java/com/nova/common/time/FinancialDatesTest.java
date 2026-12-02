package com.nova.common.time;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialDatesTest {

    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Test
    void monthEndClampsToTheTargetMonth() {
        assertThat(FinancialDates.monthlyOccurrence(LocalDate.of(2026, 1, 31), 1))
                .isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(FinancialDates.monthlyOccurrence(LocalDate.of(2024, 1, 31), 1))
                .isEqualTo(LocalDate.of(2024, 2, 29));
        assertThat(FinancialDates.monthlyOccurrence(LocalDate.of(2026, 3, 31), 1))
                .isEqualTo(LocalDate.of(2026, 4, 30));
        assertThat(FinancialDates.monthlyOccurrence(LocalDate.of(2026, 5, 31), 1))
                .isEqualTo(LocalDate.of(2026, 6, 30));
    }

    @Test
    void subsequentMonthsRetainTheOriginalRequestedDay() {
        LocalDate anchor = LocalDate.of(2026, 1, 31);

        assertThat(FinancialDates.monthlyOccurrence(anchor, 1)).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(FinancialDates.monthlyOccurrence(anchor, 2)).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(FinancialDates.monthlyOccurrence(anchor, 3)).isEqualTo(LocalDate.of(2026, 4, 30));
        assertThat(FinancialDates.monthlyOccurrence(anchor, 4)).isEqualTo(LocalDate.of(2026, 5, 31));
    }

    @Test
    void leapDayReturnsToFebruary29InTheNextLeapYear() {
        LocalDate anchor = LocalDate.of(2024, 2, 29);

        assertThat(FinancialDates.monthlyOccurrence(anchor, 12)).isEqualTo(LocalDate.of(2025, 2, 28));
        assertThat(FinancialDates.monthlyOccurrence(anchor, 24)).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(FinancialDates.monthlyOccurrence(anchor, 36)).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(FinancialDates.monthlyOccurrence(anchor, 48)).isEqualTo(LocalDate.of(2028, 2, 29));
    }

    @Test
    void dayOfMonthClampedHandlesFebruaryAndThirtyDayMonths() {
        assertThat(FinancialDates.dayOfMonthClamped(YearMonth.of(2026, 2), 31))
                .isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(FinancialDates.dayOfMonthClamped(YearMonth.of(2024, 2), 31))
                .isEqualTo(LocalDate.of(2024, 2, 29));
        assertThat(FinancialDates.dayOfMonthClamped(YearMonth.of(2026, 4), 31))
                .isEqualTo(LocalDate.of(2026, 4, 30));
    }

    @Test
    void utcAndKolkataLocalDatesRoundTripWithoutShifting() {
        LocalDate date = LocalDate.of(2026, 7, 1);

        OffsetDateTime utc = FinancialDates.startOfDayInZone(date, ZoneOffset.UTC);
        assertThat(utc).isEqualTo(LocalDate.of(2026, 7, 1).atStartOfDay().atOffset(ZoneOffset.UTC));
        assertThat(FinancialDates.localDateAt(utc.toInstant(), ZoneOffset.UTC)).isEqualTo(date);

        OffsetDateTime kolkata = FinancialDates.startOfDayInZone(date, KOLKATA);
        assertThat(kolkata.getOffset().getId()).isEqualTo("+05:30");
        assertThat(kolkata.toInstant()).isEqualTo(Instant.parse("2026-06-30T18:30:00Z"));
        assertThat(FinancialDates.localDateAt(kolkata.toInstant(), KOLKATA)).isEqualTo(date);
    }

    @Test
    void newYorkDatesSurviveBothDaylightSavingTransitions() {
        LocalDate springForward = LocalDate.of(2026, 3, 8);
        LocalDate fallBack = LocalDate.of(2026, 11, 1);

        OffsetDateTime springStart = FinancialDates.startOfDayInZone(springForward, NEW_YORK);
        assertThat(springStart.getOffset().getId()).isEqualTo("-05:00");
        assertThat(FinancialDates.localDateAt(springStart.toInstant(), NEW_YORK)).isEqualTo(springForward);

        OffsetDateTime fallStart = FinancialDates.startOfDayInZone(fallBack, NEW_YORK);
        assertThat(fallStart.getOffset().getId()).isEqualTo("-04:00");
        assertThat(FinancialDates.localDateAt(fallStart.toInstant(), NEW_YORK)).isEqualTo(fallBack);
    }

    @Test
    void rejectsInvalidArguments() {
        assertThatThrownBy(() -> FinancialDates.monthlyOccurrence(null, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialDates.monthlyOccurrence(LocalDate.of(2026, 1, 1), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialDates.dayOfMonthClamped(YearMonth.of(2026, 1), 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinancialDates.dayOfMonthClamped(YearMonth.of(2026, 1), 32))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
