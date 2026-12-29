package com.nova.finance.recurring;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecurringTransactionRepository extends JpaRepository<RecurringTransaction, UUID> {

    List<RecurringTransaction> findByUserIdAndActiveTrueOrderByNextDueDateAsc(UUID userId);

    List<RecurringTransaction> findByUserIdAndActiveTrueAndNextDueDateLessThanEqualOrderByNextDueDateAsc(
            UUID userId, LocalDate until);

    Optional<RecurringTransaction> findByIdAndUserId(UUID id, UUID userId);

    long countByCategoryIdAndActiveTrue(UUID categoryId);

    void deleteByCategoryIdAndActiveFalse(UUID categoryId);
}
