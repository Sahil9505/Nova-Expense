package com.nova.finance.transaction.web.dto;

import com.nova.finance.transaction.Transaction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ImportTransactionsRequest(
        @NotNull UUID accountId,
        @NotEmpty @Valid List<ImportRow> items
) {
    public record ImportRow(
            @NotNull Transaction.Type type,
            @NotNull @DecimalMin("0.01") BigDecimal amount,
            @NotNull UUID categoryId,
            @Size(max = 255) String merchant,
            @Size(max = 1000) String note,
            OffsetDateTime occurredAt
    ) {
    }
}
