package com.nova.common.time;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Provides the single application {@link Clock}. All date/time-sensitive domain
 * code depends on this bean rather than calling {@code now()} statically, so tests
 * can substitute a fixed or controllable clock without changing production code.
 *
 * <p>The production clock uses the JVM's system default zone. This preserves the
 * behaviour of Nova's existing {@code LocalDate.now()} / {@code YearMonth.now()}
 * calls; financial code that needs UTC explicitly projects from the clock's
 * {@link java.time.Instant} (see {@link FinancialDates}).</p>
 */
@Configuration
public class ClockConfig {

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
