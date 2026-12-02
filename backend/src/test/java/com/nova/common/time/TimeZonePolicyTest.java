package com.nova.common.time;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TimeZonePolicyTest {

    @Test
    void absentTimezoneFallsBackToUtc() {
        assertThat(TimeZonePolicy.resolve(null)).isEqualTo(ZoneOffset.UTC);
        assertThat(TimeZonePolicy.resolve("   ")).isEqualTo(ZoneOffset.UTC);
    }

    @Test
    void acceptsRealIanaZones() {
        assertThat(TimeZonePolicy.resolve("UTC").getId()).isEqualTo("UTC");
        assertThat(TimeZonePolicy.resolve("Asia/Kolkata")).isEqualTo(ZoneId.of("Asia/Kolkata"));
        assertThat(TimeZonePolicy.resolve("America/New_York")).isEqualTo(ZoneId.of("America/New_York"));
    }

    @Test
    void rejectsUnknownIdentifiers() {
        assertThatThrownBy(() -> TimeZonePolicy.resolve("Mars/Olympus_Mons"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("IANA");
    }

    @Test
    void rejectsFixedOffsetsBecauseTheyAreNotIanaRegions() {
        assertThatThrownBy(() -> TimeZonePolicy.resolve("+05:30"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalisesStoredValuesAndTreatsBlankAsAbsent() {
        assertThat(TimeZonePolicy.normalize(null)).isNull();
        assertThat(TimeZonePolicy.normalize("")).isNull();
        assertThat(TimeZonePolicy.normalize("  ")).isNull();
        assertThat(TimeZonePolicy.normalize(" Asia/Kolkata ")).isEqualTo("Asia/Kolkata");
    }
}
