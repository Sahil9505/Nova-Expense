package com.nova.finance.recurring;

import com.nova.common.exception.BadRequestException;
import com.nova.common.exception.ResourceNotFoundException;
import com.nova.finance.account.Account;
import com.nova.finance.account.AccountRepository;
import com.nova.finance.category.Category;
import com.nova.finance.category.CategoryRepository;
import com.nova.finance.recurring.web.dto.CreateRecurringRequest;
import com.nova.finance.recurring.web.dto.RecurringResponse;
import com.nova.finance.transaction.Transaction;
import com.nova.finance.transaction.TransactionRepository;
import com.nova.finance.transaction.TransactionService;
import com.nova.finance.transaction.web.dto.CreateTransactionRequest;
import com.nova.finance.transaction.web.dto.TransactionResponse;
import com.nova.user.User;
import com.nova.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class RecurringService {

    private final RecurringTransactionRepository recurringRepository;
    private final RecurringOccurrenceRepository occurrenceRepository;
    private final AccountRepository accountRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final TransactionService transactionService;
    private final TransactionRepository transactionRepository;
    private final Clock clock;

    public RecurringService(
            RecurringTransactionRepository recurringRepository,
            RecurringOccurrenceRepository occurrenceRepository,
            AccountRepository accountRepository,
            CategoryRepository categoryRepository,
            UserRepository userRepository,
            TransactionService transactionService,
            TransactionRepository transactionRepository,
            Clock clock) {
        this.recurringRepository = recurringRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.accountRepository = accountRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.transactionService = transactionService;
        this.transactionRepository = transactionRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<RecurringResponse> list(UUID userId) {
        return recurringRepository.findByUserIdAndActiveTrueOrderByNextDueDateAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RecurringResponse> upcoming(UUID userId) {
        LocalDate horizon = LocalDate.now(clock).plusDays(30);
        return recurringRepository
                .findByUserIdAndActiveTrueAndNextDueDateLessThanEqualOrderByNextDueDateAsc(userId, horizon)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public RecurringResponse create(UUID userId, CreateRecurringRequest request) {
        if (request.type() == Transaction.Type.TRANSFER) {
            throw new BadRequestException("Recurring rules support INCOME or EXPENSE only.");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId.toString()));
        Account account = accountRepository.findByIdAndUserId(request.accountId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Account", request.accountId().toString()));
        Category category = categoryRepository.findByIdAndUserId(request.categoryId(), userId)
                .orElseThrow(() -> new ResourceNotFoundException("Category", request.categoryId().toString()));

        if ((request.type() == Transaction.Type.INCOME && category.getType() != Category.Type.INCOME)
                || (request.type() == Transaction.Type.EXPENSE && category.getType() != Category.Type.EXPENSE)) {
            throw new BadRequestException("Category type does not match recurring transaction type.");
        }

        RecurringTransaction entity = new RecurringTransaction();
        entity.setUser(user);
        entity.setAccount(account);
        entity.setCategory(category);
        entity.setType(request.type());
        entity.setAmount(request.amount());
        entity.setCurrency(request.currency() != null && !request.currency().isBlank()
                ? request.currency().trim().toUpperCase()
                : account.getCurrency());
        entity.setMerchant(request.merchant() != null && !request.merchant().isBlank()
                ? request.merchant().trim()
                : null);
        entity.setNote(request.note() != null && !request.note().isBlank()
                ? request.note().trim()
                : null);
        entity.setFrequency(request.frequency());
        entity.setNextDueDate(request.nextDueDate());
        entity.setActive(true);

        return toResponse(recurringRepository.save(entity));
    }

    /**
     * Confirms the current occurrence, posts a real transaction (updating account balance),
     * records the occurrence idempotently so it can never be posted twice, and advances nextDueDate.
     */
    @Transactional
    public RecurringResponse confirm(UUID userId, UUID id) {
        RecurringTransaction entity = loadOwned(id, userId);
        LocalDate dueDate = entity.getNextDueDate();
        if (occurrenceRepository.existsByRecurringIdAndDueDate(entity.getId(), dueDate)) {
            throw new BadRequestException("This occurrence has already been processed.");
        }

        CreateTransactionRequest txReq = new CreateTransactionRequest(
                entity.getAmount(),
                entity.getType(),
                entity.getAccount().getId(),
                null,
                entity.getCategory().getId(),
                entity.getMerchant(),
                entity.getNote(),
                entity.getCurrency(),
                null,
                dueDate.atStartOfDay().atOffset(ZoneOffset.UTC)
        );
        TransactionResponse createdTx = transactionService.create(userId, txReq);
        Transaction txRef = transactionRepository.getReferenceById(createdTx.id());

        RecurringOccurrence occurrence = new RecurringOccurrence();
        occurrence.setRecurring(entity);
        occurrence.setDueDate(dueDate);
        occurrence.setStatus(RecurringOccurrence.Status.CONFIRMED);
        occurrence.setTransaction(txRef);
        occurrence.setActedAt(OffsetDateTime.now(clock));
        occurrenceRepository.save(occurrence);

        entity.setNextDueDate(entity.advanceDueDate(dueDate));
        return toResponse(recurringRepository.save(entity));
    }

    /**
     * Skips the current occurrence without posting a transaction and advances nextDueDate.
     */
    @Transactional
    public RecurringResponse skip(UUID userId, UUID id) {
        RecurringTransaction entity = loadOwned(id, userId);
        LocalDate dueDate = entity.getNextDueDate();
        if (occurrenceRepository.existsByRecurringIdAndDueDate(entity.getId(), dueDate)) {
            throw new BadRequestException("This occurrence has already been processed.");
        }

        RecurringOccurrence occurrence = new RecurringOccurrence();
        occurrence.setRecurring(entity);
        occurrence.setDueDate(dueDate);
        occurrence.setStatus(RecurringOccurrence.Status.SKIPPED);
        occurrence.setActedAt(OffsetDateTime.now(clock));
        occurrenceRepository.save(occurrence);

        entity.setNextDueDate(entity.advanceDueDate(dueDate));
        return toResponse(recurringRepository.save(entity));
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        RecurringTransaction entity = loadOwned(id, userId);
        entity.setActive(false);
        recurringRepository.save(entity);
    }

    private RecurringTransaction loadOwned(UUID id, UUID userId) {
        return recurringRepository.findByIdAndUserId(id, userId)
                .filter(RecurringTransaction::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("RecurringTransaction", id.toString()));
    }

    private RecurringResponse toResponse(RecurringTransaction r) {
        return new RecurringResponse(
                r.getId(),
                r.getAccount().getId(),
                r.getAccount().getName(),
                r.getCategory().getId(),
                r.getCategory().getName(),
                r.getCategory().getColor(),
                r.getType(),
                r.getAmount(),
                r.getCurrency(),
                r.getMerchant(),
                r.getNote(),
                r.getFrequency(),
                r.getNextDueDate(),
                r.isActive()
        );
    }
}
