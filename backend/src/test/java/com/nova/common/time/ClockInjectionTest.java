package com.nova.common.time;

import com.nova.ai.PeriodResolver;
import com.nova.finance.goal.Goal;
import com.nova.finance.goal.GoalService;
import com.nova.finance.goal.web.dto.CreateGoalRequest;
import com.nova.finance.goal.web.dto.GoalResponse;
import com.nova.user.AccountStatus;
import com.nova.user.Role;
import com.nova.user.User;
import com.nova.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the application Clock is injectable and that date-sensitive financial
 * services honour the injected clock rather than reading the wall clock directly.
 */
@SpringBootTest
@Import(ClockInjectionTest.FixedClockConfig.class)
class ClockInjectionTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-05-15T12:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        }
    }

    @Autowired
    private Clock clock;

    @Autowired
    private PeriodResolver periodResolver;

    @Autowired
    private GoalService goalService;

    @Autowired
    private UserRepository userRepository;

    @Test
    void clockBeanIsTheInjectedFixedClock() {
        assertThat(clock.instant()).isEqualTo(FIXED_INSTANT);
    }

    @Test
    void periodResolverUsesTheInjectedClock() {
        PeriodResolver.Window current = periodResolver.currentMonth();
        assertThat(current.from()).isEqualTo(OffsetDateTime.parse("2026-05-01T00:00:00Z"));
        assertThat(current.to()).isEqualTo(OffsetDateTime.parse("2026-06-01T00:00:00Z"));

        PeriodResolver.Window previous = periodResolver.previousMonth();
        assertThat(previous.from()).isEqualTo(OffsetDateTime.parse("2026-04-01T00:00:00Z"));

        PeriodResolver.Window yearToDate = periodResolver.yearToDate();
        assertThat(yearToDate.from()).isEqualTo(OffsetDateTime.parse("2026-01-01T00:00:00Z"));
        assertThat(yearToDate.to()).isEqualTo(OffsetDateTime.parse("2026-05-16T00:00:00Z"));
    }

    @Test
    void goalStatusUsesTheInjectedClock() {
        User user = userRepository.saveAndFlush(new User(
                "clock-" + UUID.randomUUID() + "@nova.test",
                "Clock Test",
                "not-a-real-hash",
                Role.USER,
                AccountStatus.ACTIVE,
                "USD"));

        GoalResponse goal = goalService.createGoal(user.getId(), new CreateGoalRequest(
                "Past vacation",
                Goal.Type.SAVINGS,
                new BigDecimal("1000.00"),
                LocalDate.of(2026, 1, 1),
                BigDecimal.ZERO,
                null));

        assertThat(goal.progress().status()).isEqualTo("OVERDUE");
    }
}
