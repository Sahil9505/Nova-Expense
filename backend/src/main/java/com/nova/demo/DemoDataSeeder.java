package com.nova.demo;

import com.nova.finance.account.Account;
import com.nova.finance.account.AccountService;
import com.nova.finance.account.web.dto.CreateAccountRequest;
import com.nova.finance.budget.Budget;
import com.nova.finance.budget.BudgetService;
import com.nova.finance.budget.web.dto.CreateBudgetRequest;
import com.nova.finance.category.Category;
import com.nova.finance.category.CategoryRepository;
import com.nova.finance.category.CategoryService;
import com.nova.finance.goal.Goal;
import com.nova.finance.goal.GoalRepository;
import com.nova.finance.goal.GoalService;
import com.nova.finance.goal.web.dto.AddGoalContributionRequest;
import com.nova.finance.goal.web.dto.CreateGoalRequest;
import com.nova.finance.goal.web.dto.GoalResponse;
import com.nova.finance.transaction.Transaction;
import com.nova.finance.transaction.TransactionRepository;
import com.nova.finance.transaction.TransactionService;
import com.nova.finance.transaction.web.dto.CreateTransactionRequest;
import com.nova.user.AccountStatus;
import com.nova.user.Role;
import com.nova.user.User;
import com.nova.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Local-development demo data seeder.
 *
 * <p>Creates three demo accounts with a known password and seeds a full rolling
 * 12 calendar months of realistic finance data for each: accounts, categories,
 * transactions, budgets, goals, and goal contributions. All writes go through the
 * regular domain services so balances, budget health, and goal progress behave
 * exactly as they do for user-entered data.</p>
 *
 * <p>Controlled by {@code nova.demo-data.enabled}, which defaults to {@code true}
 * only in the {@code local} profile. Seeding is idempotent: if a demo user already
 * has a complete 12-month history, it is left untouched.</p>
 */
@Component
@ConditionalOnProperty(name = "nova.demo-data.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    public static final String DEMO_PASSWORD = "NovaDemo@2026";
    private static final String CURRENCY = "USD";
    private static final String TIMEZONE = "Asia/Kolkata";
    private static final int MIN_TRANSACTIONS_FOR_COMPLETE_HISTORY = 100;

    private static final List<DemoPersona> PERSONAS = List.of(
            new DemoPersona("demo@nova.test", "Demo User", 6500, 3800, 14500, 250, 1750, 1.00, 101),
            new DemoPersona("maya@nova.test", "Maya Patel", 5000, 2600, 9000, 180, 1400, 0.80, 202),
            new DemoPersona("arjun@nova.test", "Arjun Mehta", 8200, 5200, 22000, 400, 2100, 1.22, 303)
    );

    private final UserRepository userRepository;
    private final CategoryService categoryService;
    private final CategoryRepository categoryRepository;
    private final AccountService accountService;
    private final TransactionService transactionService;
    private final TransactionRepository transactionRepository;
    private final BudgetService budgetService;
    private final GoalService goalService;
    private final GoalRepository goalRepository;
    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public DemoDataSeeder(
            UserRepository userRepository,
            CategoryService categoryService,
            CategoryRepository categoryRepository,
            AccountService accountService,
            TransactionService transactionService,
            TransactionRepository transactionRepository,
            BudgetService budgetService,
            GoalService goalService,
            GoalRepository goalRepository,
            JdbcTemplate jdbcTemplate,
            EntityManager entityManager,
            PasswordEncoder passwordEncoder,
            Clock clock) {
        this.userRepository = userRepository;
        this.categoryService = categoryService;
        this.categoryRepository = categoryRepository;
        this.accountService = accountService;
        this.transactionService = transactionService;
        this.transactionRepository = transactionRepository;
        this.budgetService = budgetService;
        this.goalService = goalService;
        this.goalRepository = goalRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.entityManager = entityManager;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        LocalDate today = LocalDate.now(clock);
        // Rolling 12 calendar months ending today (e.g. Jan 1 -> Dec 24 in December).
        LocalDate start = today.minusMonths(11).withDayOfMonth(1);

        for (DemoPersona persona : PERSONAS) {
            User user = ensureDemoUser(persona);
            if (hasCompleteHistory(user.getId(), start)) {
                continue;
            }

            resetFinanceData(user.getId());
            categoryService.seedDefaultsForUser(user.getId());
            Map<String, UUID> categories = loadCategoryIds(user.getId());
            SeedResult result = seedFinance(user, persona, categories, start, today);
            log.info("Seeded demo user {} with 12 months of data: {} transactions, {} accounts, {} budgets, {} goals.",
                    persona.email(), result.transactions(), result.accounts(), result.budgets(), result.goals());
        }
    }

    private User ensureDemoUser(DemoPersona persona) {
        User user = userRepository.findByEmail(persona.email()).orElseGet(() -> new User(
                persona.email(),
                persona.fullName(),
                passwordEncoder.encode(DEMO_PASSWORD),
                Role.USER,
                AccountStatus.ACTIVE,
                CURRENCY));
        user.setFullName(persona.fullName());
        user.setRole(Role.USER);
        user.setAccountStatus(AccountStatus.ACTIVE);
        user.setPreferredCurrency(CURRENCY);
        user.setTimezone(TIMEZONE);
        if (user.getPasswordHash() == null || !passwordEncoder.matches(DEMO_PASSWORD, user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(DEMO_PASSWORD));
        }
        return userRepository.save(user);
    }

    private boolean hasCompleteHistory(UUID userId, LocalDate expectedStart) {
        List<Transaction> transactions = transactionRepository.findByUserIdOrderByOccurredAtDesc(userId);
        if (transactions.size() < MIN_TRANSACTIONS_FOR_COMPLETE_HISTORY) {
            return false;
        }
        LocalDate earliest = transactions.get(transactions.size() - 1).getOccurredAt().toLocalDate();
        if (earliest.isAfter(expectedStart.plusDays(3))) {
            return false;
        }
        return !budgetService.listBudgets(userId, null).isEmpty()
                && !goalService.listGoals(userId, null).isEmpty();
    }

    private void resetFinanceData(UUID userId) {
        // Flush JPA work, then clear dependent tables in FK-safe order before reseeding.
        entityManager.flush();
        jdbcTemplate.update("DELETE FROM goal_contributions WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM goals WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM budgets WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM receipts WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM transactions WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM accounts WHERE user_id = ?", userId);
        jdbcTemplate.update("DELETE FROM categories WHERE user_id = ?", userId);
        entityManager.clear();
    }

    private Map<String, UUID> loadCategoryIds(UUID userId) {
        Map<String, UUID> categories = new LinkedHashMap<>();
        for (Category category : categoryRepository.findByUserIdOrderByTypeAscNameAsc(userId)) {
            categories.put(category.getType().name() + ":" + category.getName(), category.getId());
        }
        return categories;
    }

    private SeedResult seedFinance(
            User user,
            DemoPersona persona,
            Map<String, UUID> categories,
            LocalDate start,
            LocalDate today) {

        UUID userId = user.getId();
        UUID checkingId = accountService.createAccount(userId, new CreateAccountRequest(
                "Everyday Checking", Account.Type.CHECKING, CURRENCY, money(persona.startingChecking()),
                "Nova Bank", "#3B82F6", "landmark")).id();
        UUID savingsId = accountService.createAccount(userId, new CreateAccountRequest(
                "High-Yield Savings", Account.Type.SAVINGS, CURRENCY, money(persona.startingSavings()),
                "Nova Bank", "#10B981", "piggy-bank")).id();
        UUID creditCardId = accountService.createAccount(userId, new CreateAccountRequest(
                "Rewards Credit Card", Account.Type.CREDIT_CARD, CURRENCY, BigDecimal.ZERO,
                "Nova Bank", "#F59E0B", "credit-card")).id();
        UUID cashId = accountService.createAccount(userId, new CreateAccountRequest(
                "Cash Wallet", Account.Type.CASH, CURRENCY, money(persona.startingCash()),
                "Cash", "#64748B", "wallet")).id();

        int transactionCount = seedTransactions(userId, persona, categories,
                checkingId, savingsId, creditCardId, cashId, start, today);
        int budgetCount = seedBudgets(userId, persona, categories, today);
        int goalCount = seedGoals(userId, persona, start, today);

        return new SeedResult(4, transactionCount, budgetCount, goalCount);
    }

    // -----------------------------------------------------------------------
    // Transactions
    // -----------------------------------------------------------------------

    private int seedTransactions(
            UUID userId,
            DemoPersona persona,
            Map<String, UUID> categories,
            UUID checking,
            UUID savings,
            UUID card,
            UUID cash,
            LocalDate start,
            LocalDate today) {

        Random rng = new Random(persona.seed());
        double scale = persona.spendingScale();
        int count = 0;

        YearMonth cursor = YearMonth.from(start);
        YearMonth endMonth = YearMonth.from(today);

        while (!cursor.isAfter(endMonth)) {
            LocalDate monthStart = cursor.atDay(1);
            LocalDate monthEnd = cursor.atEndOfMonth();
            LocalDate windowStart = monthStart.isBefore(start) ? start : monthStart;
            LocalDate windowEnd = monthEnd.isAfter(today) ? today : monthEnd;

            if (!windowStart.isAfter(windowEnd)) {
                int month = cursor.getMonthValue();

                // Income: monthly salary, quarterly freelance, quarterly investment income.
                LocalDate salaryDate = day(cursor, 1, windowStart, windowEnd);
                if (salaryDate != null) {
                    count += addIncome(userId, checking, cat(categories, "Salary"),
                            money(persona.monthlySalary()), "Acme Corp", "Monthly salary", "income,salary", salaryDate, 9);
                }
                if (month % 3 == 0) {
                    LocalDate freelanceDate = day(cursor, 18, windowStart, windowEnd);
                    if (freelanceDate != null) {
                        count += addIncome(userId, checking, cat(categories, "Freelance"),
                                amount(rng, 350, 850, scale), "Design Studio", "Freelance project", "income,freelance", freelanceDate, 14);
                    }
                    LocalDate dividendDate = day(cursor, 20, windowStart, windowEnd);
                    if (dividendDate != null) {
                        count += addIncome(userId, savings, cat(categories, "Investment"),
                                amount(rng, 45, 130, scale), "Nova Brokerage", "Quarterly dividend", "income,investment", dividendDate, 10);
                    }
                }
                if (month == 6 || month == 12) {
                    LocalDate bonusDate = day(cursor, 15, windowStart, windowEnd);
                    if (bonusDate != null) {
                        count += addIncome(userId, checking, cat(categories, "Salary"),
                                money(persona.monthlySalary() * 0.25), "Acme Corp", "Performance bonus", "income,bonus", bonusDate, 9);
                    }
                }

                // Recurring bills.
                count += addExpenseIfPresent(userId, checking, cat(categories, "Bills"), windowStart, windowEnd,
                        day(cursor, 2, windowStart, windowEnd), money(persona.rent()), "Nova Property",
                        "Monthly rent", "housing,recurring", 8);
                double utilitySeason = (month <= 2 || month >= 11) ? 35 : (month >= 5 && month <= 8 ? 30 : 0);
                count += addExpenseIfPresent(userId, checking, cat(categories, "Bills"), windowStart, windowEnd,
                        day(cursor, 12, windowStart, windowEnd), money((95 + utilitySeason) * scale), "City Utilities",
                        "Electricity and water", "utilities,recurring", 10);
                count += addExpenseIfPresent(userId, checking, cat(categories, "Bills"), windowStart, windowEnd,
                        day(cursor, 10, windowStart, windowEnd), money(65 * scale), "FiberNet",
                        "Home internet", "utilities,recurring", 11);
                count += addExpenseIfPresent(userId, checking, cat(categories, "Bills"), windowStart, windowEnd,
                        day(cursor, 15, windowStart, windowEnd), money(45 * scale), "MobileOne",
                        "Phone plan", "utilities,recurring", 12);

                // Food: four grocery runs and three dining outings per month.
                count += addExpenseIfPresent(userId, rng.nextBoolean() ? checking : card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, 3, windowStart, windowEnd), amount(rng, 55, 120, scale),
                        groceryMerchant(rng), "Weekly groceries", "groceries", 18);
                count += addExpenseIfPresent(userId, card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, 10, windowStart, windowEnd), amount(rng, 50, 115, scale),
                        groceryMerchant(rng), "Weekly groceries", "groceries", 18);
                count += addExpenseIfPresent(userId, rng.nextBoolean() ? checking : card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, 17, windowStart, windowEnd), amount(rng, 50, 115, scale),
                        groceryMerchant(rng), "Weekly groceries", "groceries", 19);
                count += addExpenseIfPresent(userId, rng.nextBoolean() ? checking : card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, 24, windowStart, windowEnd), amount(rng, 50, 115, scale),
                        groceryMerchant(rng), "Weekly groceries", "groceries", 18);
                count += addExpenseIfPresent(userId, card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, rng, 6, 2, windowStart, windowEnd), amount(rng, 18, 48, scale),
                        diningMerchant(rng), "Dinner out", "dining", 20);
                count += addExpenseIfPresent(userId, card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, rng, 14, 2, windowStart, windowEnd), amount(rng, 12, 35, scale),
                        diningMerchant(rng), "Lunch out", "dining", 13);
                count += addExpenseIfPresent(userId, card, cat(categories, "Food"),
                        windowStart, windowEnd, day(cursor, rng, 22, 2, windowStart, windowEnd), amount(rng, 20, 55, scale),
                        diningMerchant(rng), "Weekend dining", "dining", 20);

                // Transport, shopping, entertainment, health, and misc.
                count += addExpenseIfPresent(userId, rng.nextBoolean() ? checking : card, cat(categories, "Transport"),
                        windowStart, windowEnd, day(cursor, rng, 4, 1, windowStart, windowEnd), amount(rng, 12, 40, scale),
                        "City Fuel", "Fuel", "transport", 9);
                count += addExpenseIfPresent(userId, card, cat(categories, "Transport"),
                        windowStart, windowEnd, day(cursor, rng, 11, 1, windowStart, windowEnd), amount(rng, 8, 24, scale),
                        "Metro Transit", "Transit pass", "transport", 8);
                count += addExpenseIfPresent(userId, rng.nextBoolean() ? checking : card, cat(categories, "Transport"),
                        windowStart, windowEnd, day(cursor, rng, 18, 1, windowStart, windowEnd), amount(rng, 10, 32, scale),
                        "QuickCab", "Ride share", "transport", 21);
                count += addExpenseIfPresent(userId, cash, cat(categories, "Transport"),
                        windowStart, windowEnd, day(cursor, rng, 25, 1, windowStart, windowEnd), amount(rng, 6, 18, scale),
                        "Parking Garage", "Parking", "transport", 12);

                double seasonalShopping = (month == 11 || month == 12) ? 1.35 : 1.0;
                count += addExpenseIfPresent(userId, card, cat(categories, "Shopping"),
                        windowStart, windowEnd, day(cursor, rng, 9, 2, windowStart, windowEnd),
                        amount(rng, 30, 140, scale * seasonalShopping), shoppingMerchant(rng),
                        "Clothing and home goods", "shopping", 17);
                count += addExpenseIfPresent(userId, card, cat(categories, "Shopping"),
                        windowStart, windowEnd, day(cursor, rng, 21, 2, windowStart, windowEnd),
                        amount(rng, 25, 110, scale * seasonalShopping), "Nova Marketplace",
                        "Household items", "shopping", 15);

                count += addExpenseIfPresent(userId, card, cat(categories, "Entertainment"),
                        windowStart, windowEnd, day(cursor, 3, windowStart, windowEnd), money(18 * scale),
                        "StreamBox", "Monthly streaming", "subscription,recurring", 7);
                count += addExpenseIfPresent(userId, card, cat(categories, "Entertainment"),
                        windowStart, windowEnd, day(cursor, rng, 19, 2, windowStart, windowEnd), amount(rng, 20, 75, scale),
                        "Cineplex / Concert", "Movies and events", "entertainment", 20);

                if (rng.nextDouble() < 0.75) {
                    count += addExpenseIfPresent(userId, checking, cat(categories, "Health"),
                            windowStart, windowEnd, day(cursor, rng, 16, 2, windowStart, windowEnd), amount(rng, 25, 110, scale),
                            "Nova Pharmacy / Clinic", "Health and pharmacy", "health", 11);
                }
                count += addExpenseIfPresent(userId, cash, cat(categories, "Other"),
                        windowStart, windowEnd, day(cursor, rng, 27, 2, windowStart, windowEnd), amount(rng, 10, 45, scale),
                        "Corner Store", "Miscellaneous", "misc", 16);

                if (month == 4 || month == 7 || month == 11) {
                    count += addExpenseIfPresent(userId, card, cat(categories, "Travel"),
                            windowStart, windowEnd, day(cursor, 12, windowStart, windowEnd), amount(rng, 320, 620, scale),
                            "SkyHigh Airlines", "Trip booking", "travel", 9);
                    count += addExpenseIfPresent(userId, card, cat(categories, "Travel"),
                            windowStart, windowEnd, day(cursor, 13, windowStart, windowEnd), amount(rng, 120, 260, scale),
                            "Harbor Hotel", "Hotel stay", "travel", 12);
                }
                if (month == 2 || month == 9) {
                    count += addExpenseIfPresent(userId, checking, cat(categories, "Education"),
                            windowStart, windowEnd, day(cursor, 7, windowStart, windowEnd), amount(rng, 60, 180, scale),
                            "Nova Learning", "Online course", "education", 10);
                }

                // Transfers: monthly savings contribution and credit-card payment.
                LocalDate savingsTransferDate = day(cursor, 5, windowStart, windowEnd);
                if (savingsTransferDate != null) {
                    count += addTransfer(userId, checking, savings,
                            amount(rng, 300, 520, scale), "Monthly savings transfer", "transfer,savings", savingsTransferDate, 9);
                }
                LocalDate cardPaymentDate = day(cursor, 25, windowStart, windowEnd);
                if (cardPaymentDate != null) {
                    count += addTransfer(userId, checking, card,
                            money(persona.monthlySalary() * 0.10), "Credit card payment", "transfer,card-payment", cardPaymentDate, 10);
                }
            }

            cursor = cursor.plusMonths(1);
        }

        return count;
    }

    private int addExpenseIfPresent(
            UUID userId,
            UUID accountId,
            UUID categoryId,
            LocalDate windowStart,
            LocalDate windowEnd,
            LocalDate date,
            BigDecimal amount,
            String merchant,
            String note,
            String tags,
            int hour) {
        if (date == null) {
            return 0;
        }
        transactionService.create(userId, new CreateTransactionRequest(
                amount, Transaction.Type.EXPENSE, accountId, null, categoryId,
                merchant, note, CURRENCY, tags, timestamp(date, hour, 15)));
        return 1;
    }

    private int addIncome(
            UUID userId,
            UUID accountId,
            UUID categoryId,
            BigDecimal amount,
            String merchant,
            String note,
            String tags,
            LocalDate date,
            int hour) {
        transactionService.create(userId, new CreateTransactionRequest(
                amount, Transaction.Type.INCOME, accountId, null, categoryId,
                merchant, note, CURRENCY, tags, timestamp(date, hour, 0)));
        return 1;
    }

    private int addTransfer(
            UUID userId,
            UUID sourceAccountId,
            UUID destinationAccountId,
            BigDecimal amount,
            String note,
            String tags,
            LocalDate date,
            int hour) {
        transactionService.create(userId, new CreateTransactionRequest(
                amount, Transaction.Type.TRANSFER, sourceAccountId, destinationAccountId, null,
                null, note, CURRENCY, tags, timestamp(date, hour, 30)));
        return 1;
    }

    // -----------------------------------------------------------------------
    // Budgets and goals
    // -----------------------------------------------------------------------

    private int seedBudgets(UUID userId, DemoPersona persona, Map<String, UUID> categories, LocalDate today) {
        double scale = persona.spendingScale();
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate yearStart = today.withDayOfYear(1);

        budgetService.createBudget(userId, new CreateBudgetRequest(
                "Groceries & Dining", money(600 * scale), Budget.Period.MONTHLY,
                cat(categories, "Food"), "Monthly food and dining limit",
                monthStart, null));
        budgetService.createBudget(userId, new CreateBudgetRequest(
                "Monthly Bills", money(persona.rent() + 280 * scale), Budget.Period.MONTHLY,
                cat(categories, "Bills"), "Rent, utilities, internet, and phone",
                monthStart, null));
        budgetService.createBudget(userId, new CreateBudgetRequest(
                "Entertainment", money(170 * scale), Budget.Period.MONTHLY,
                cat(categories, "Entertainment"), "Streaming, movies, and events",
                monthStart, null));
        budgetService.createBudget(userId, new CreateBudgetRequest(
                "Travel", money(1800 * scale), Budget.Period.YEARLY,
                cat(categories, "Travel"), "Annual travel budget",
                yearStart, null));
        budgetService.createBudget(userId, new CreateBudgetRequest(
                "Overall Monthly Spending", money(persona.monthlySalary() * 0.55), Budget.Period.MONTHLY,
                null, "All expenses across every category",
                monthStart, null));
        return 5;
    }

    private int seedGoals(UUID userId, DemoPersona persona, LocalDate start, LocalDate today) {
        double scale = persona.spendingScale();
        LocalDate contributionDayStart = start;

        GoalResponse emergency = goalService.createGoal(userId, new CreateGoalRequest(
                "Emergency Fund", Goal.Type.SAVINGS, money(6000 * scale), today.plusMonths(6),
                null, "Six months of essential expenses"));
        GoalResponse travel = goalService.createGoal(userId, new CreateGoalRequest(
                "Travel Fund", Goal.Type.CUSTOM, money(4500 * scale), today.plusMonths(9),
                null, "Flights, hotels, and experiences"));
        GoalResponse debt = goalService.createGoal(userId, new CreateGoalRequest(
                "Debt Payoff", Goal.Type.DEBT_PAYOFF, money(9000 * scale), today.plusMonths(12),
                null, "Pay down the remaining loan balance"));

        YearMonth cursor = YearMonth.from(contributionDayStart);
        YearMonth endMonth = YearMonth.from(today);
        while (!cursor.isAfter(endMonth)) {
            LocalDate contributionDate = day(cursor, 5, start, today);
            if (contributionDate != null) {
                goalService.addContribution(userId, emergency.id(), new AddGoalContributionRequest(
                        money(420 * scale), "Monthly emergency fund contribution", contributionDate));
                goalService.addContribution(userId, travel.id(), new AddGoalContributionRequest(
                        money(180 * scale), "Monthly travel savings", contributionDate));
                goalService.addContribution(userId, debt.id(), new AddGoalContributionRequest(
                        money(300 * scale), "Extra loan payment", contributionDate));
            }
            cursor = cursor.plusMonths(1);
        }
        return 3;
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private UUID cat(Map<String, UUID> categories, String name) {
        return categories.get("EXPENSE:" + name) != null
                ? categories.get("EXPENSE:" + name)
                : categories.get("INCOME:" + name);
    }

    private BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal amount(Random rng, double min, double max, double scale) {
        return money((min + rng.nextDouble() * (max - min)) * scale);
    }

    private LocalDate day(YearMonth month, int preferredDay, LocalDate start, LocalDate end) {
        int day = Math.min(Math.max(preferredDay, 1), month.lengthOfMonth());
        LocalDate date = month.atDay(day);
        return date.isBefore(start) || date.isAfter(end) ? null : date;
    }

    private LocalDate day(YearMonth month, Random rng, int preferredDay, int spread, LocalDate start, LocalDate end) {
        int offset = rng.nextInt(spread * 2 + 1) - spread;
        return day(month, preferredDay + offset, start, end);
    }

    private OffsetDateTime timestamp(LocalDate date, int hour, int minute) {
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime candidate = date.atTime(hour, minute).atOffset(ZoneOffset.UTC);
        return candidate.isAfter(now) ? now.minusMinutes(30) : candidate;
    }

    private String groceryMerchant(Random rng) {
        return List.of("Whole Foods", "Trader Joe's", "Fresh Market", "Costco", "Local Grocer").get(rng.nextInt(5));
    }

    private String diningMerchant(Random rng) {
        return List.of("Blue Fork Bistro", "Taco House", "Noodle Bar", "River Cafe", "Pizza Corner").get(rng.nextInt(5));
    }

    private String shoppingMerchant(Random rng) {
        return List.of("Amazon", "Target", "Nova Mall", "Urban Outfitters").get(rng.nextInt(4));
    }

    private record DemoPersona(
            String email,
            String fullName,
            double monthlySalary,
            double startingChecking,
            double startingSavings,
            double startingCash,
            double rent,
            double spendingScale,
            int seed) {
    }

    private record SeedResult(int accounts, int transactions, int budgets, int goals) {
    }
}
