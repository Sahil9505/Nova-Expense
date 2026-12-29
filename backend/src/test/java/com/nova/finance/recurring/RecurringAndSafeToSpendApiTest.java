package com.nova.finance.recurring;

import com.nova.finance.AbstractFinanceApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RecurringAndSafeToSpendApiTest extends AbstractFinanceApiTest {

    private final String password = "sup3rSecret!";

    @Test
    void recurringConfirmSkipAndOwnership() throws Exception {
        String token = register(email(), password).get("accessToken");
        String otherToken = register(email(), password).get("accessToken");

        MvcResult accRes = mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Checking", "type", "CHECKING", "currency", "USD", "balance", 1000))))
                .andExpect(status().isOk())
                .andReturn();
        String accountId = parse(accRes).get("id").asText();

        MvcResult catRes = mockMvc.perform(post("/api/categories")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Rent", "type", "EXPENSE", "color", "#00B386"))))
                .andExpect(status().isOk())
                .andReturn();
        String categoryId = parse(catRes).get("id").asText();

        String dueDate = LocalDate.now().toString();
        MvcResult recRes = mockMvc.perform(post("/api/recurring")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "accountId", accountId,
                                "categoryId", categoryId,
                                "type", "EXPENSE",
                                "amount", 250,
                                "merchant", "Landlord",
                                "frequency", "MONTHLY",
                                "nextDueDate", dueDate))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.merchant").value("Landlord"))
                .andReturn();
        String recurringId = parse(recRes).get("id").asText();

        // Safe-to-spend includes the upcoming 250 bill
        mockMvc.perform(get("/api/dashboard/safe-to-spend")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spendableBalance").value(1000))
                .andExpect(jsonPath("$.data.upcomingBills").value(250))
                .andExpect(jsonPath("$.data.safeToSpendTotal").value(750));

        // Ownership check: other user cannot confirm
        mockMvc.perform(post("/api/recurring/" + recurringId + "/confirm")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        // Confirm posts transaction, updates balance to 750, and advances nextDueDate
        String nextMonthDate = LocalDate.now().plusMonths(1).toString();
        mockMvc.perform(post("/api/recurring/" + recurringId + "/confirm")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextDueDate").value(nextMonthDate));

        mockMvc.perform(get("/api/accounts/" + accountId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(750));

        // Skip advances nextDueDate again without changing balance
        String twoMonthsDate = LocalDate.now().plusMonths(2).toString();
        mockMvc.perform(post("/api/recurring/" + recurringId + "/skip")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextDueDate").value(twoMonthsDate));

        mockMvc.perform(get("/api/accounts/" + accountId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(750));

        // Batch CSV import
        mockMvc.perform(post("/api/transactions/import")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "accountId", accountId,
                                "items", List.of(
                                        Map.of("type", "EXPENSE", "amount", 50, "categoryId", categoryId, "merchant", "Coffee")
                                )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.importedCount").value(1));

        mockMvc.perform(get("/api/accounts/" + accountId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(700));

        // Delete recurring rule
        mockMvc.perform(delete("/api/recurring/" + recurringId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void safeToSpendIncludesOverdueAndWeeklyOccurrencesUpToMonthEnd() throws Exception {
        String token = register(email(), password).get("accessToken");

        MvcResult accRes = mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Checking", "type", "CHECKING", "currency", "USD", "balance", 1000))))
                .andExpect(status().isOk())
                .andReturn();
        String accountId = parse(accRes).get("id").asText();

        MvcResult catRes = mockMvc.perform(post("/api/categories")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Groceries", "type", "EXPENSE", "color", "#00B386"))))
                .andExpect(status().isOk())
                .andReturn();
        String categoryId = parse(catRes).get("id").asText();

        LocalDate firstOfMonth = LocalDate.now().withDayOfMonth(1);
        LocalDate monthEnd = firstOfMonth.withDayOfMonth(firstOfMonth.lengthOfMonth());
        int expectedOccurrences = 0;
        for (LocalDate d = firstOfMonth; !d.isAfter(monthEnd); d = d.plusWeeks(1)) {
            expectedOccurrences++;
        }

        mockMvc.perform(post("/api/recurring")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "accountId", accountId,
                                "categoryId", categoryId,
                                "type", "EXPENSE",
                                "amount", 100,
                                "merchant", "Weekly Market",
                                "frequency", "WEEKLY",
                                "nextDueDate", firstOfMonth.toString()))))
                .andExpect(status().isOk());

        int expectedBills = expectedOccurrences * 100;
        int expectedSafe = Math.max(0, 1000 - expectedBills);

        mockMvc.perform(get("/api/dashboard/safe-to-spend")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.upcomingBills").value(expectedBills))
                .andExpect(jsonPath("$.data.safeToSpendTotal").value(expectedSafe));
    }

    @Test
    void deleteCategoryRejectsCategoryUsedByRecurringRule() throws Exception {
        String token = register(email(), password).get("accessToken");

        MvcResult accRes = mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Checking", "type", "CHECKING", "currency", "USD", "balance", 500))))
                .andExpect(status().isOk())
                .andReturn();
        String accountId = parse(accRes).get("id").asText();

        MvcResult catRes = mockMvc.perform(post("/api/categories")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Streaming", "type", "EXPENSE", "color", "#00B386"))))
                .andExpect(status().isOk())
                .andReturn();
        String categoryId = parse(catRes).get("id").asText();

        mockMvc.perform(post("/api/recurring")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "accountId", accountId,
                                "categoryId", categoryId,
                                "type", "EXPENSE",
                                "amount", 15,
                                "merchant", "Music",
                                "frequency", "MONTHLY",
                                "nextDueDate", LocalDate.now().toString()))))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/categories/" + categoryId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void deleteCategorySucceedsAfterDeletingRecurringRule() throws Exception {
        String token = register(email(), password).get("accessToken");

        MvcResult accRes = mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Checking", "type", "CHECKING", "currency", "USD", "balance", 500))))
                .andExpect(status().isOk())
                .andReturn();
        String accountId = parse(accRes).get("id").asText();

        MvcResult catRes = mockMvc.perform(post("/api/categories")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "TempSub", "type", "EXPENSE", "color", "#00B386"))))
                .andExpect(status().isOk())
                .andReturn();
        String categoryId = parse(catRes).get("id").asText();

        MvcResult recRes = mockMvc.perform(post("/api/recurring")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "accountId", accountId,
                                "categoryId", categoryId,
                                "type", "EXPENSE",
                                "amount", 15,
                                "merchant", "Temp",
                                "frequency", "MONTHLY",
                                "nextDueDate", LocalDate.now().toString()))))
                .andExpect(status().isOk())
                .andReturn();
        String recurringId = parse(recRes).get("id").asText();

        mockMvc.perform(delete("/api/recurring/" + recurringId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/categories/" + categoryId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }
}
