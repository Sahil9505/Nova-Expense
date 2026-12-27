package com.nova.finance.recurring.web;

import com.nova.auth.security.NovaUserPrincipal;
import com.nova.common.api.ApiResponse;
import com.nova.finance.recurring.RecurringService;
import com.nova.finance.recurring.web.dto.CreateRecurringRequest;
import com.nova.finance.recurring.web.dto.RecurringResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/recurring")
@SecurityRequirement(name = "bearerAuth")
public class RecurringController {

    private final RecurringService recurringService;

    public RecurringController(RecurringService recurringService) {
        this.recurringService = recurringService;
    }

    @GetMapping
    public ApiResponse<List<RecurringResponse>> list(@AuthenticationPrincipal NovaUserPrincipal principal) {
        return ApiResponse.ok(recurringService.list(principal.getUserId()));
    }

    @GetMapping("/upcoming")
    public ApiResponse<List<RecurringResponse>> upcoming(@AuthenticationPrincipal NovaUserPrincipal principal) {
        return ApiResponse.ok(recurringService.upcoming(principal.getUserId()));
    }

    @PostMapping
    public ApiResponse<RecurringResponse> create(
            @AuthenticationPrincipal NovaUserPrincipal principal,
            @Valid @RequestBody CreateRecurringRequest request) {
        return ApiResponse.ok("Recurring transaction saved.", recurringService.create(principal.getUserId(), request));
    }

    @PostMapping("/{id}/confirm")
    public ApiResponse<RecurringResponse> confirm(
            @AuthenticationPrincipal NovaUserPrincipal principal,
            @PathVariable UUID id) {
        return ApiResponse.ok("Recurring transaction posted.", recurringService.confirm(principal.getUserId(), id));
    }

    @PostMapping("/{id}/skip")
    public ApiResponse<RecurringResponse> skip(
            @AuthenticationPrincipal NovaUserPrincipal principal,
            @PathVariable UUID id) {
        return ApiResponse.ok("Occurrence skipped.", recurringService.skip(principal.getUserId(), id));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal NovaUserPrincipal principal,
            @PathVariable UUID id) {
        recurringService.delete(principal.getUserId(), id);
        return ApiResponse.ok("Recurring transaction removed.");
    }
}
