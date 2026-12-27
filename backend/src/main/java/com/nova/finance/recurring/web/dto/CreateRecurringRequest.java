package com.nova.finance.recurring.web.dto;

import com.nova.finance.recurring.RecurringTransaction;
import com.nova.finance.transaction.Transaction;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record CreateRecurringRequest(
        @NotNull UUID accountId,
        @NotNull UUID categoryId,
        @NotNull Transaction.Type type,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @Size(max = 8) String currency,
        @Size(max = 255) String merchant,
        @Size(max = 1000) String note,
        @NotNull RecurringTransaction.Frequency frequency,
        @NotNull LocalDate nextDueDate
) {
}
