package com.nova.finance.recurring;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.UUID;

public interface RecurringOccurrenceRepository extends JpaRepository<RecurringOccurrence, UUID> {

    boolean existsByRecurringIdAndDueDate(UUID recurringId, LocalDate dueDate);
}
