package com.nova.finance.recurring.web.dto;

import com.nova.finance.recurring.RecurringTransaction;
import com.nova.finance.transaction.Transaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record RecurringResponse(
        UUID id,
        UUID accountId,
        String accountName,
        UUID categoryId,
        String categoryName,
        String categoryColor,
        Transaction.Type type,
        BigDecimal amount,
        String currency,
        String merchant,
        String note,
        RecurringTransaction.Frequency frequency,
        LocalDate nextDueDate,
        boolean active
) {
}
