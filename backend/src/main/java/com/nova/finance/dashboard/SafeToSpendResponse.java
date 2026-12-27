package com.nova.finance.dashboard;

import java.math.BigDecimal;

/**
 * Safe-to-spend calculation:
 * (balance of spendable accounts - upcoming bills this month - planned monthly goal contributions)
 * divided by the number of days remaining until month end.
 */
public record SafeToSpendResponse(
        BigDecimal spendableBalance,
        BigDecimal upcomingBills,
        BigDecimal plannedGoalContributions,
        BigDecimal safeToSpendTotal,
        BigDecimal dailySafeToSpend,
        int daysRemainingInMonth,
        String currency
) {
}
