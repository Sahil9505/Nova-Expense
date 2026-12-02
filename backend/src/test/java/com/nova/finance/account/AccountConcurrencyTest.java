package com.nova.finance.account;

import com.nova.common.exception.GlobalExceptionHandler;
import com.nova.finance.category.Category;
import com.nova.finance.category.CategoryRepository;
import com.nova.finance.transaction.Transaction;
import com.nova.finance.transaction.TransactionRepository;
import com.nova.finance.transaction.TransactionService;
import com.nova.finance.transaction.web.dto.CreateTransactionRequest;
import com.nova.user.AccountStatus;
import com.nova.user.Role;
import com.nova.user.User;
import com.nova.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves account balance protection against concurrent writers. These are real
 * multi-threaded database tests, not compilation-only checks:
 *
 * <ul>
 *   <li>two transactions that read the same version cannot both commit;</li>
 *   <li>concurrent transaction creation never loses a balance update and never
 *       creates a transaction row for a failed (rolled-back) attempt;</li>
 *   <li>concurrent transfers keep the combined balance of both accounts intact.</li>
 * </ul>
 */
@SpringBootTest
class AccountConcurrencyTest {

    private static final int THREADS = 6;
    private static final BigDecimal STARTING_BALANCE = new BigDecimal("1000.0000");
    private static final BigDecimal AMOUNT = new BigDecimal("10.0000");

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Test
    void staleBalanceUpdateIsRejectedByTheVersionColumn() throws Exception {
        User user = createUser();
        Account account = createAccount(user, "Checking");

        CyclicBarrier bothHaveRead = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    TransactionTemplate template = new TransactionTemplate(transactionManager);
                    try {
                        template.executeWithoutResult(status -> {
                            Account current = accountRepository.findById(account.getId()).orElseThrow();
                            await(bothHaveRead);
                            current.setBalance(current.getBalance().add(BigDecimal.ONE));
                        });
                        return true;
                    } catch (Exception exception) {
                        if (hasOptimisticLockCause(exception)) {
                            return false;
                        }
                        throw exception;
                    }
                }));
            }

            int successes = 0;
            for (Future<Boolean> future : futures) {
                successes += future.get(20, TimeUnit.SECONDS) ? 1 : 0;
            }

            assertThat(successes)
                    .as("exactly one concurrent writer must win; the stale writer must fail")
                    .isEqualTo(1);
            Account reloaded = accountRepository.findById(account.getId()).orElseThrow();
            assertThat(reloaded.getBalance()).isEqualByComparingTo("1001.0000");
            assertThat(reloaded.getVersion()).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentExpenseCreationNeverLosesBalanceUpdates() throws Exception {
        User user = createUser();
        Account account = createAccount(user, "Checking");
        Category food = createExpenseCategory(user);

        List<Outcome> outcomes = runConcurrently(THREADS, () -> {
            transactionService.create(user.getId(), new CreateTransactionRequest(
                    AMOUNT,
                    Transaction.Type.EXPENSE,
                    account.getId(),
                    null,
                    food.getId(),
                    null,
                    null,
                    null,
                    null,
                    null));
            return Outcome.SUCCESS;
        });

        long successes = outcomes.stream().filter(outcome -> outcome == Outcome.SUCCESS).count();
        long conflicts = outcomes.stream().filter(outcome -> outcome == Outcome.CONFLICT).count();
        assertThat(successes + conflicts).isEqualTo(THREADS);

        Account reloaded = accountRepository.findById(account.getId()).orElseThrow();
        BigDecimal expected = STARTING_BALANCE.subtract(AMOUNT.multiply(BigDecimal.valueOf(successes)));
        assertThat(reloaded.getBalance())
                .as("balance must equal the starting balance minus exactly the successful expenses")
                .isEqualByComparingTo(expected);
        assertThat(reloaded.getVersion()).isEqualTo(successes);
        assertThat(transactionRepository.findByUserIdOrderByOccurredAtDesc(user.getId()))
                .as("a rolled-back attempt must not leave a transaction row")
                .hasSize((int) successes);
    }

    @Test
    void concurrentTransfersKeepBothAccountsConsistent() throws Exception {
        User user = createUser();
        Account source = createAccount(user, "Source");
        Account destination = createAccount(user, "Destination", BigDecimal.ZERO);

        List<Outcome> outcomes = runConcurrently(THREADS, () -> {
            transactionService.create(user.getId(), new CreateTransactionRequest(
                    AMOUNT,
                    Transaction.Type.TRANSFER,
                    source.getId(),
                    destination.getId(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null));
            return Outcome.SUCCESS;
        });

        long successes = outcomes.stream().filter(outcome -> outcome == Outcome.SUCCESS).count();
        Account reloadedSource = accountRepository.findById(source.getId()).orElseThrow();
        Account reloadedDestination = accountRepository.findById(destination.getId()).orElseThrow();

        assertThat(reloadedSource.getBalance())
                .isEqualByComparingTo(STARTING_BALANCE.subtract(AMOUNT.multiply(BigDecimal.valueOf(successes))));
        assertThat(reloadedDestination.getBalance())
                .isEqualByComparingTo(AMOUNT.multiply(BigDecimal.valueOf(successes)));
        assertThat(reloadedSource.getBalance().add(reloadedDestination.getBalance()))
                .as("a transfer must never create or destroy money")
                .isEqualByComparingTo(STARTING_BALANCE);
    }

    @Test
    void optimisticConflictReturnsTheStableApiError() {
        var response = globalExceptionHandler.handleOptimisticLock(
                new org.springframework.orm.ObjectOptimisticLockingFailureException(Account.class, UUID.randomUUID()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().data().code()).isEqualTo("CONCURRENCY_CONFLICT");
    }

    private List<Outcome> runConcurrently(int threads, Callable<Outcome> action) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return action.call();
                    } catch (Exception exception) {
                        if (hasOptimisticLockCause(exception)) {
                            return Outcome.CONFLICT;
                        }
                        throw exception;
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            executor.shutdownNow();
        }
    }

    private boolean hasOptimisticLockCause(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof OptimisticLockingFailureException) {
                return true;
            }
        }
        return false;
    }

    private void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException("Concurrent test threads did not reach the barrier", exception);
        }
    }

    private User createUser() {
        return userRepository.saveAndFlush(new User(
                "concurrency-" + UUID.randomUUID() + "@nova.test",
                "Concurrency Test",
                "not-a-real-hash",
                Role.USER,
                AccountStatus.ACTIVE,
                "USD"));
    }

    private Account createAccount(User user, String name) {
        return createAccount(user, name, STARTING_BALANCE);
    }

    private Account createAccount(User user, String name, BigDecimal balance) {
        Account account = new Account(user, name, Account.Type.CHECKING, "USD", balance);
        return accountRepository.saveAndFlush(account);
    }

    private Category createExpenseCategory(User user) {
        return categoryRepository.saveAndFlush(
                new Category(user, "Food-" + UUID.randomUUID(), Category.Type.EXPENSE));
    }

    private enum Outcome {
        SUCCESS,
        CONFLICT
    }
}
