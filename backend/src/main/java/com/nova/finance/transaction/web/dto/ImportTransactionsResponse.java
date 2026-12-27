package com.nova.finance.transaction.web.dto;

import java.util.List;

public record ImportTransactionsResponse(
        int importedCount,
        List<TransactionResponse> transactions
) {
}
