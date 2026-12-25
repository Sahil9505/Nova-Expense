# Nova Phase 8A — Scheduling Core & Recurring Transactions
## Stage 1: Architecture Audit and Implementation Design (READ-ONLY)

**Audit date:** 2026-12-03
**Repository:** `/Users/sahilsharma/Downloads/Engineering/Github/Nova`
**Branch:** `phase-8a-recurring-transactions`
**HEAD:** `6405b4a` (merge PR #16); Phase 8.0 foundation merged at `51b8527`
**Mode:** read-only audit. No source files, migrations, dependencies, or tests were changed or executed.

**Legend:** **[V]** verified in the repository · **[P]** proposed design · **[Q]** unresolved / requires approval.

---

## Bottom line

Phase 8.0 gives Nova the necessary primitives: account optimistic locking, an injectable `Clock`, a strict IANA timezone policy, and `FinancialDates` month-end anchoring. What does not exist is any scheduling infrastructure, recurrence engine, occurrence persistence, or idempotent posting mechanism.

The recommended Phase 8A design is:

- A `recurring` domain with `recurring_schedules` and durable `recurring_occurrences`.
- Occurrences are materialized when they become due, with a **snapshot** of the transaction template so later schedule edits affect only future occurrences.
- All posting goes through the existing `TransactionService.create`, preserving expense/income/transfer semantics, ownership checks, and atomic balance updates.
- A PostgreSQL-backed claim/lease plus unique constraints, occurrence `@Version`, and a single database transaction for "create transaction + mark occurrence posted" guarantees **at most one committed financial transaction per occurrence**.
- Spring `@Scheduled` plus database claims is sufficient. Quartz, Redis, Kafka, or a distributed lock service are not justified.
- Automatic posting is opt-in (`auto_post = false` by default) and is never treated as proof that an external payment cleared.
- V9 is additive: two new tables and indexes only. V1–V8 are untouched.

---

## 1. Verified current architecture

### 1.1 Repository and documentation state

| Item | Verified state |
|---|---|
| Current branch | `phase-8a-recurring-transactions` |
| Phase 8.0 commit | `51b8527 feat(finance): establish Phase 8 financial correctness foundation` |
| Latest release note | `docs/CHANGELOG.md` `[0.10.0] — Phase 8.0` |
| Architecture rules | `docs/NOVA_ARCHITECTURE_BIBLE.md` |
| Database design | `docs/DATABASE_DESIGN.md`; documents V1–V8 |
| Decisions | `docs/DECISION_LOG.md` D-8-1 … D-8-5 |
| Open bugs | `docs/BUG_TRACKER.md`: none known |
| Phase 8A code | none found |
| Scheduling code | no `@EnableScheduling`, no `@Scheduled`, no Quartz/ShedLock/Redis/Kafka references |

**[V]** The repository contains no recurring-transaction implementation, schema, endpoint, or frontend route. Phase 8A starts from the Phase 8.0 foundation only.

### 1.2 Backend stack and conventions

| Area | Verified behavior |
|---|---|
| Framework | Spring Boot 3.5.5, Java 21, Maven |
| Persistence | Spring Data JPA/Hibernate; `ddl-auto=validate`; `open-in-view=false` |
| Migrations | Flyway 12.6.0 + `flyway-database-postgresql`; `baseline-on-migrate=true` |
| Database | PostgreSQL 18 in production/local; H2 in PostgreSQL mode for tests |
| Mapping | MapStruct 1.6.3; Lombok; constructor injection |
| API envelope | `ApiResponse<T>` with `success`, `message`, `data`, `timestamp` |
| Errors | `GlobalExceptionHandler`, stable `ErrorCode`, `ApiError` |
| Audit | `BaseEntity` supplies `created_at` / `updated_at` |
| Security | Stateless JWT; `SecurityConfig` permits only health/docs/auth; all other requests authenticated |
| Ownership | Repositories expose `findByIdAndUserId`; controllers pass `principal.getUserId()` |
| Pagination | **None** in existing APIs; lists return `List<T>`; receipts use a capped `limit` |
| Scheduling | **None** |

**[V]** New endpoints are protected by `anyRequest().authenticated()` by default. There is no method-level security; authorization is enforced through ownership-scoped repository queries.

### 1.3 Phase 8.0 primitives

#### Account optimistic locking

**[V]** `Account` has:

```java
@Version
@Column(name = "version", nullable = false)
private Long version;
```

`V8__account_optimistic_version.sql` adds `accounts.version BIGINT NOT NULL DEFAULT 0`. `TransactionService` mutates balances through managed entities; a stale writer fails on flush. `GlobalExceptionHandler` maps `OptimisticLockingFailureException` to `409 CONCURRENCY_CONFLICT`. There is deliberately no automatic retry.

#### Clock

**[V]** `ClockConfig` exposes one `java.time.Clock` bean:

```java
@Bean
@ConditionalOnMissingBean(Clock.class)
public Clock clock() {
    return Clock.systemDefaultZone();
}
```

Tests substitute a fixed clock with `@TestConfiguration` + `@Primary` (see `ClockInjectionTest`). Date-sensitive services inject `Clock`; production behavior is unchanged.

#### Timezone policy

**[V]** `TimeZonePolicy.resolve` accepts only IDs in `ZoneId.getAvailableZoneIds()`; `null`/blank falls back to UTC. `TimeZonePolicy.normalize` stores `null` for absent values. `UserService.updateProfile` validates timezone input and returns `400 BAD_REQUEST` for invalid values.

#### Financial dates

**[V]** `FinancialDates` is pure and provides:

- `monthlyOccurrence(LocalDate anchor, long monthsElapsed)` → `anchor.plusMonths(n)`
- `dayOfMonthClamped(YearMonth month, int requestedDay)`
- `endOfMonth(LocalDate date)`
- `startOfDayInZone(LocalDate date, ZoneId zone)`
- `startOfDayInstant(LocalDate date, ZoneId zone)`
- `localDateAt(Instant instant, ZoneId zone)`

Tests cover Jan 31 → Feb 28/29 → Mar 31, leap-day recurrence, invalid arguments, and New York DST transitions.

**Important verified nuance:** `monthlyOccurrence` preserves the day-of-month of the **anchor passed to it**. If a caller constructs a clamped February anchor (e.g. Feb 28) and then calls `monthlyOccurrence(anchor, 1)`, it produces Mar 28 — the drift bug. The recurrence engine must therefore use `dayOfMonthClamped` against each target month, or construct the anchor in a month where the requested day exists. This is a key implementation trap for 8A.

### 1.4 Transaction domain

**[V]** `Transaction` supports `INCOME`, `EXPENSE`, `TRANSFER`; amount is positive; direction is implied by type. `TransactionService`:

- `create(userId, request)` loads the user, validates type-specific rules, verifies account/category ownership, verifies active accounts, verifies category type matches transaction type, verifies transfer source ≠ destination, resolves currency from the account, applies the balance effect, and saves inside one transaction.
- `update` reverses the old balance effect, validates the new state, then reapplies.
- `delete` reverses the effect and deletes the row.
- Transfers subtract from the source and add to the destination in the same transaction; they are never represented as an expense plus an unrelated income.
- `occurredAt` defaults to `OffsetDateTime.now(clock)`.

**[V]** `ReceiptService.finalize` is the existing precedent for reusing the transaction domain from another service: it calls `transactionService.create(...)` and updates the receipt in the same transaction. Recurring posting should follow this pattern.

**[V]** Cross-currency transfer gap: `TransactionService` uses the source account's currency for the transaction and increments the destination balance by the same numeric amount. It does not verify that source and destination currencies match. This is pre-existing behavior and is not introduced by 8A.

**[V]** Category deletion is guarded by `transactionRepository.countByCategoryId(id)`. Accounts are soft-deactivated, not hard-deleted. There is no schedule-aware deletion guard yet.

### 1.5 Frontend conventions

| Area | Verified behavior |
|---|---|
| Stack | React 18, TypeScript strict, Vite, Tailwind |
| Data | TanStack Query; typed hooks per domain |
| Forms | `react-hook-form` + `zod` |
| API client | `frontend/src/lib/api.ts`, typed methods, one silent refresh on 401 |
| UI | shadcn-style primitives in `components/ui`; `Dialog`, `ConfirmDialog`, `Badge`, `EmptyState`, `Skeleton`, `LoadingState`, `Toast` |
| Pages | `Transactions.tsx`, `Goals.tsx`, `Budgets.tsx` establish list/card/form/error patterns |
| Routes | `frontend/src/routes/router.tsx` |
| Navigation | `frontend/src/components/layout/Sidebar.tsx` |
| Tests | **No frontend test framework**; CI runs `lint` and `build` only |

**[V]** Sidebar's version marker still reads `Phase 6 · v0.8.0`, stale relative to Phase 8.0. This is a P2 housekeeping item.

### 1.6 Migrations and test database

**[V]** V1–V8 are additive and never edited. V8 only adds `accounts.version`. Test configuration (`backend/src/test/resources/application.yml`) uses H2 in PostgreSQL mode, `ddl-auto=create-drop`, and Flyway disabled. `AccountConcurrencyTest` runs real threads against H2, not PostgreSQL.

### 1.7 Infrastructure and CI

**[V]** `docker-compose.infra.yml` runs PostgreSQL 18 on host port 5433; no Redis. `.github/workflows/ci.yml` runs:

- backend: `mvn -B test` (H2)
- frontend: `npm ci`, `npm run lint`, `npm run build`

There is no PostgreSQL service container, no Testcontainers dependency, and no scheduler integration test job.

---

## 2. Existing reusable components

| Component | Location | Reuse in 8A |
|---|---|---|
| `TransactionService.create` | `backend/.../finance/transaction/TransactionService.java` | **Primary posting path.** All generated transactions must use it. |
| Account `@Version` | `Account.java`, `V8` | Detects concurrent balance writers; background posting must handle `CONCURRENCY_CONFLICT`. |
| `Clock` bean | `common/time/ClockConfig.java` | Deterministic recurrence, due-date evaluation, retry scheduling, tests. |
| `TimeZonePolicy` | `common/time/TimeZonePolicy.java` | Validate schedule timezone; default absent to UTC. |
| `FinancialDates` | `common/time/FinancialDates.java` | Month-end clamping, start-of-day instant, local-date projection. Extend with a recurrence calculator rather than duplicating. |
| `BaseEntity` | `common/BaseEntity.java` | Audit columns for new entities. |
| `ApiResponse` / `ApiError` / `ErrorCode` | `common/api`, `common/exception` | Standard envelope and stable error codes. |
| `GlobalExceptionHandler` | `common/exception` | Add mappings for new recurring errors if needed; reuse existing conflict/validation mappings. |
| Ownership repositories | e.g. `findByIdAndUserId` | Schedule/occurrence isolation. |
| MapStruct | `TransactionMapper`, `BudgetMapper`, etc. | Schedule/occurrence response mapping. |
| `ReceiptService.finalize` | `finance/receipt/ReceiptService.java` | Precedent for calling `TransactionService` from another domain service. |
| Budget/Goal lifecycle patterns | `BudgetService`, `GoalService` | Soft lifecycle, pause/resume, ownership, duplicate-name checks. |
| Frontend primitives and hooks | `components/ui`, `hooks/useTransactions.ts`, `hooks/useBudgets.ts` | Recurring page, dialogs, filters, invalidation. |
| `ConfirmDialog` | `components/ui/confirm-dialog.tsx` | Cancel/pause destructive confirmations. |

---

## 3. Identified gaps

| ID | Gap | Evidence | Severity | Classification |
|---|---|---|---|---|
| G1 | No scheduler activation or job infrastructure | No `@EnableScheduling` / `@Scheduled` anywhere | P0 for 8A | **[V]** |
| G2 | No recurrence engine beyond monthly date helpers | `FinancialDates` has no daily/weekly/yearly rule engine | P0 | **[V]** |
| G3 | No schedule or occurrence schema | V1–V8 contain no recurring tables | P0 | **[V]** |
| G4 | No idempotent occurrence posting or claim mechanism | No unique occurrence key, no claim/lease | P0 | **[V]** |
| G5 | No PostgreSQL integration test path | Tests use H2; CI has no PG service | P1 | **[V]** |
| G6 | No frontend test harness | `package.json` has no Vitest/Jest/RTL | P2 | **[V]** |
| G7 | Cross-currency transfers are not validated | `TransactionService` uses source currency without destination check | P1 | **[V]** |
| G8 | Category deletion has no schedule-aware guard | `CategoryService` checks only transactions | P1 | **[V]** |
| G9 | No pagination convention | All list APIs return `List<T>` | P2 (P1 for occurrence history) | **[V]** |
| G10 | No provenance from generated transaction to schedule | `transactions` has no recurring link | P2 | **[V]** |
| G11 | No explicit external-payment disclaimer in transaction/occurrence model | Existing UI says "recorded", but no recurring-specific copy | P1 | **[V]** |
| G12 | No scheduler disable switch for tests | Adding `@EnableScheduling` would run in every test context | P1 | **[P]** |
| G13 | No retry policy for background optimistic conflicts | Existing API deliberately does not retry | P1 | **[V]** |
| G14 | No bounded catch-up policy for downtime | No scheduler exists | P1 | **[P]** |
| G15 | No timezone snapshot decision for schedules | `User.timezone` is mutable | P1 | **[Q]** |
| G16 | No manual-review/edit policy for due occurrences | No occurrence model | P1 | **[Q]** |
| G17 | No decision on generated-transaction deletion | Generic transaction delete is allowed | P2 | **[Q]** |
| G18 | No `PageResponse` type | No pagination exists | P2 | **[P]** |
| G19 | Stale sidebar version marker | `Sidebar.tsx` says Phase 6 · v0.8.0 | P2 | **[V]** |
| G20 | No notification/alerting mechanism | Out of scope | — | **[V]** |

---

## 4. Recommended domain model and lifecycle

### 4.1 Package layout

**[P]** Add a new package-by-domain module:

```
com.nova.finance.recurring
  RecurringSchedule.java
  RecurringOccurrence.java
  RecurrenceFrequency.java
  ScheduleStatus.java
  OccurrenceStatus.java
  RecurrenceCalculator.java
  RecurringScheduleService.java
  RecurringOccurrenceService.java
  RecurringPostingService.java
  RecurringScheduler.java
  RecurringProperties.java
  RecurringScheduleRepository.java
  RecurringOccurrenceRepository.java
  RecurringScheduleMapper.java
  RecurringOccurrenceMapper.java
  web/RecurringScheduleController.java
  web/RecurringOccurrenceController.java
  web/dto/...
```

This follows the existing `finance.account`, `finance.transaction`, `finance.budget` convention.

### 4.2 Entities and relationships

**[P]**

```
User 1 ─── N RecurringSchedule
RecurringSchedule 1 ─── N RecurringOccurrence
RecurringOccurrence 0..1 ─── Transaction
```

- `RecurringSchedule` is the editable template.
- `RecurringOccurrence` is the durable record of a date that became due. It stores a **snapshot** of the transaction template at materialization time.
- `Transaction` remains the only financial event. There is no separate "recurring transaction" table that duplicates ledger semantics.

### 4.3 Schedule fields

**[P]**

| Field | Purpose |
|---|---|
| `id` | UUID PK |
| `user_id` | Owner; FK `app_users` |
| `name` | User-facing label |
| `transaction_type` | `INCOME`, `EXPENSE`, `TRANSFER` |
| `amount` | Positive `NUMERIC(18,4)` |
| `currency` | Snapshot of source account currency |
| `account_id` | Source account |
| `destination_account_id` | Transfer destination; null otherwise |
| `category_id` | Income/expense category; null for transfer |
| `merchant`, `note`, `tags` | Copied into generated transactions |
| `frequency` | `DAILY`, `WEEKLY`, `MONTHLY`, `YEARLY` |
| `day_of_week` | 1–7, required for `WEEKLY` |
| `day_of_month` | 1–31, required for `MONTHLY` and `YEARLY` |
| `month_of_year` | 1–12, required for `YEARLY` |
| `start_date` | First eligible local date |
| `end_date` | Optional inclusive last date |
| `max_occurrences` | Optional total occurrence cap |
| `next_occurrence_date` | Next local date to materialize |
| `next_occurrence_at` | Instant of the next occurrence start-of-day in schedule timezone; indexed for due queries |
| `auto_post` | Explicit opt-in; default `false` |
| `status` | `ACTIVE`, `PAUSED`, `COMPLETED`, `CANCELLED` |
| `timezone` | Snapshot IANA zone at creation |
| `pause_reason` | e.g. `USER`, `FAILURE` |
| `last_error` | Last actionable failure summary |
| `template_version` | Incremented on every edit |
| `version` | JPA optimistic lock |
| audit columns | `created_at`, `updated_at` |

### 4.4 Occurrence fields

**[P]**

| Field | Purpose |
|---|---|
| `id` | UUID PK |
| `schedule_id`, `user_id` | Composite FK to schedule + user for isolation |
| `scheduled_date` | Local financial date; canonical idempotency key |
| `scheduled_for` | Start-of-day instant in schedule timezone |
| `sequence_number` | 1-based occurrence number from the first scheduled date |
| `status` | `DUE`, `PROCESSING`, `POSTED`, `SKIPPED`, `FAILED` |
| `transaction_type`, `amount`, `currency` | Snapshot |
| `account_id`, `destination_account_id`, `category_id` | Snapshot references |
| `merchant`, `note`, `tags` | Snapshot |
| `template_version` | Schedule version at materialization |
| `auto_post` | Mode snapshot at materialization |
| `auto_post_deferred` | True when auto-posting was intentionally deferred to manual review |
| `transaction_id` | Linked generated transaction; unique; `ON DELETE SET NULL` |
| `failure_code`, `failure_message` | Actionable failure details |
| `attempt_count`, `last_attempt_at`, `next_retry_at` | Retry state |
| `claim_token`, `claimed_by`, `claim_expires_at` | Durable claim/lease |
| `posted_at`, `skipped_at`, `skip_reason` | Terminal timestamps/reasons |
| `version` | JPA optimistic lock |
| audit columns | `created_at`, `updated_at` |

### 4.5 Statuses and transitions

#### Schedule lifecycle

**[P]**

```
ACTIVE ──pause──▶ PAUSED ──resume──▶ ACTIVE
ACTIVE / PAUSED ──cancel──▶ CANCELLED   (terminal)
ACTIVE ──end date / max occurrences reached──▶ COMPLETED   (terminal)
```

- Editing is allowed only in `ACTIVE` or `PAUSED`.
- `CANCELLED` is terminal. A new schedule is required to restart.
- `COMPLETED` is terminal; history is preserved.
- Pausing is immediate: no new occurrences are materialized and unposted due occurrences are skipped with `SCHEDULE_PAUSED` (recommended; see decision D4).
- Resuming starts from the next occurrence strictly after today; it does **not** backfill the paused period.

#### Occurrence lifecycle

**[P]**

```
(projected SCHEDULED) ──due──▶ DUE ──claim──▶ PROCESSING ──commit──▶ POSTED
                                      │
                                      ├──retryable error──▶ FAILED ──retry──▶ PROCESSING
                                      ├──non-retryable error──▶ FAILED
                                      └──lease expiry──▶ DUE (recovery)

DUE / FAILED ──skip──▶ SKIPPED
DUE ──pause/cancel policy──▶ SKIPPED
```

- `POSTED` and `SKIPPED` are terminal.
- `PROCESSING` is durable so a crash can be recovered.
- `FAILED` is recoverable by explicit retry or by a bounded automatic retry for transient errors.

### 4.6 Status semantics — explicitly not collapsed

| Concept | Representation | Financial effect |
|---|---|---|
| **Scheduled occurrence** | API projection `SCHEDULED`; computed from the recurrence rule; not persisted | None |
| **Due occurrence** | Persisted occurrence row, status `DUE` | None |
| **Generated transaction** | Occurrence status `POSTED` with `transaction_id`; a real `transactions` row | Balance changes atomically at posting |
| **Completed / confirmed occurrence** | **Not modelled in 8A.** `POSTED` is terminal. No `CONFIRMED` state is added. | None beyond posting |
| **Failed occurrence** | `FAILED` with `failure_code` / `failure_message` | None; rolled back |
| **Skipped occurrence** | `SKIPPED` with `skip_reason` | None |
| **In-progress occurrence** | `PROCESSING` with claim token/lease | None until commit |

**Why no `CONFIRMED`:** Nova has no reconciliation or external-clearing concept. Adding `CONFIRMED` would imply the external payment cleared, which the system cannot know. `POSTED` means "Nova recorded this transaction in its ledger." The UI must use **Recorded**, not **Paid** or **Cleared**. A future reconciliation phase can add `CLEARED`/`RECONCILED` without changing 8A semantics.

### 4.7 Snapshot rule (edits affect future only)

**[P]** When an occurrence is materialized, the schedule's transaction fields are copied onto the occurrence:

- amount, type, currency
- source/destination account IDs
- category ID
- merchant, note, tags
- `auto_post` mode
- `template_version`

Consequences:

- Editing a schedule changes only occurrences materialized **after** the edit.
- A `DUE`, `FAILED`, or `PROCESSING` occurrence keeps the values it was created with.
- `POSTED` occurrences are immutable history.
- If an account is deactivated or a category is deleted after materialization, posting fails with an actionable `FAILED` occurrence rather than silently changing the transaction.
- A user may explicitly apply the current template to unposted occurrences (`applyToUnpostedOccurrences`), which updates their snapshots and resets `FAILED` to `DUE`. This is the recovery path when the original account/category became invalid.

### 4.8 Timezone rule

**[P]** `recurring_schedules.timezone` is captured at creation from the user's profile timezone, falling back to UTC when absent.

- A later profile timezone change does **not** shift existing schedules.
- Editing a schedule may change its timezone; future occurrences use the new zone.
- Existing occurrences keep their `scheduled_for` instant.
- The UI displays the schedule timezone and a note when it differs from the profile.

This avoids silent due-date shifts and makes automatic posting deterministic.

### 4.9 Maximum occurrences and completion

**[P]** `max_occurrences` counts scheduled dates from the first occurrence, regardless of whether an occurrence was posted, skipped, or failed. This keeps the cap deterministic and independent of user actions. When the next sequence number exceeds the cap, or the next date is after `end_date`, the schedule transitions to `COMPLETED`.

---

## 5. Recurrence calculation rules

### 5.1 Recommended engine

**[P]** Add `RecurrenceCalculator` in `com.nova.finance.recurring`, using `FinancialDates` and `Clock`:

```java
public record RecurrenceRule(
        RecurrenceFrequency frequency,
        LocalDate startDate,
        LocalDate endDate,
        Integer maxOccurrences,
        DayOfWeek dayOfWeek,
        Integer dayOfMonth,
        Month monthOfYear) {}

public record RecurrenceDate(int sequenceNumber, LocalDate date) {}
```

Core operations:

- `Optional<RecurrenceDate> firstOnOrAfter(LocalDate date)`
- `Optional<RecurrenceDate> next(RecurrenceDate previous)`
- `List<RecurrenceDate> preview(int limit)`
- `boolean isExhausted(RecurrenceDate last)`

### 5.2 Frequency rules

| Frequency | Rule | Anchor |
|---|---|---|
| `DAILY` | `startDate.plusDays(n)` | Start date |
| `WEEKLY` | First date on/after `startDate` matching `dayOfWeek`; then `+7n` | Selected weekday |
| `MONTHLY` | For each target month, `FinancialDates.dayOfMonthClamped(targetMonth, dayOfMonth)` | Original `dayOfMonth`, never a clamped previous occurrence |
| `YEARLY` | For each target year, `FinancialDates.dayOfMonthClamped(YearMonth.of(year, monthOfYear), dayOfMonth)` | Original `monthOfYear` + `dayOfMonth` |

**Critical monthly rule:** do **not** do this:

```java
LocalDate anchor = FinancialDates.dayOfMonthClamped(YearMonth.from(startDate), 31);
// WRONG if anchor became Feb 28:
FinancialDates.monthlyOccurrence(anchor, 1); // Mar 28 — drift
```

Do this instead:

```java
YearMonth target = YearMonth.from(startDate).plusMonths(n);
LocalDate date = FinancialDates.dayOfMonthClamped(target, dayOfMonth);
```

`dayOfMonthClamped` is the correct reusable primitive for a requested day that may not exist in the start month.

### 5.3 Edge-case policy

| Case | Recommended behavior |
|---|---|
| Monthly day 31 | Jan 31 → Feb 28/29 → Mar 31 → Apr 30 → May 31. Always anchored to 31. |
| Monthly day 30 | Jan 30 → Feb 28/29 → Mar 30 → Apr 30. |
| Monthly day 29 | Feb non-leap → Feb 28; leap → Feb 29; other months → 29. |
| Leap-day yearly (Feb 29) | 2024-02-29 → 2025-02-28 → 2026-02-28 → 2027-02-28 → 2028-02-29. |
| Weekly day selection | `dayOfWeek` required; first occurrence is the next selected weekday on/after `startDate`. |
| Start date in the future | First occurrence is the first rule date on/after `startDate`. |
| Start date today | First occurrence may be today; it becomes due at the start of the local day. |
| Start date in the past (create) | Reject if older than `maxBackdateDays` (default 31) with `400 VALIDATION_ERROR`. |
| Start date in the past (edit) | Recompute from the new rule, strictly after today; do not backfill on edit. |
| End date | Inclusive. If the next date is after `end_date`, the schedule becomes `COMPLETED`. |
| Max occurrences | Count from sequence 1; when the next sequence exceeds the cap, `COMPLETED`. |
| Scheduler downtime | Catch-up policy in §6.7; never silently auto-post an unbounded backlog. |
| Pause | No new materialization; unposted due occurrences become `SKIPPED / SCHEDULE_PAUSED`. Resume starts after today. |
| Cancel | Terminal; unposted due/failed occurrences become `SKIPPED / SCHEDULE_CANCELLED`. |
| User timezone change | Existing schedule keeps its snapshot zone; edit explicitly to change. |
| DST | Due date is a `LocalDate`; `scheduled_for = FinancialDates.startOfDayInstant(date, zone)`. Compare instants, not local midnights. |
| Cross-currency transfer | Prohibited for schedules in 8A: source and destination account currencies must match. |

### 5.4 Preview

**[P]** To avoid duplicating recurrence logic in TypeScript, expose an authenticated preview endpoint:

`POST /api/recurring/schedules/preview`

Request: recurrence fields + `count` (default 5, max 12). Response: `List<{ sequenceNumber, date }>`. No persistence, no user data. The form debounces calls and renders "Next occurrences: …".

---

## 6. Scheduler reliability and idempotency strategy

### 6.1 Requirement

The system must guarantee that one occurrence row cannot create more than one committed financial transaction, across:

- application restarts
- missed execution windows
- multiple application instances
- two scheduler runs racing
- database rollback
- optimistic-lock conflicts
- process interruption after claiming
- duplicate frontend HTTP requests

### 6.2 Options considered

| Option | Decision | Reason |
|---|---|---|
| In-memory lock | **Reject** | Fails across instances and restarts. |
| ShedLock / single-leader job lock | **Reject as correctness mechanism** | Prevents overlapping job runs but not per-occurrence idempotency or crash recovery. |
| Quartz | **Reject** | Adds a scheduler store, clustering configuration, and operational cost with no requirement it uniquely satisfies. |
| Redis / Kafka | **Reject** | Nova has no such infrastructure (D-INFRA-3); PostgreSQL is sufficient. |
| PostgreSQL advisory lock | **Reject as primary** | Connection-scoped, global, and awkward with pooled connections; DB row claims are more granular. |
| `SELECT … FOR UPDATE SKIP LOCKED` | **Optional optimization** | Useful for batch selection, but not required for correctness. |
| Atomic `UPDATE` claim + lease | **Accept** | Portable, crash-safe, multi-instance safe. |
| Unique occurrence key + occurrence `@Version` + same-transaction posting | **Accept** | Provides the at-most-once financial guarantee. |

### 6.3 Recommended posting protocol

**[P]** Each occurrence is processed in three phases.

#### Phase 1 — Materialize (idempotent)

The scheduler finds active schedules whose `next_occurrence_at <= now()` and inserts due occurrences:

```sql
INSERT INTO recurring_occurrences (...)
VALUES (...)
ON CONFLICT (schedule_id, scheduled_date) DO NOTHING;
```

Then advance `next_occurrence_date` / `next_occurrence_at` on the schedule. If the process crashes after inserting but before advancing, the next run re-inserts nothing and advances. The unique constraint is the idempotency guard.

#### Phase 2 — Claim (atomic lease)

```sql
UPDATE recurring_occurrences
SET status = 'PROCESSING',
    claim_token = :token,
    claimed_by = :instance,
    claim_expires_at = :leaseUntil,
    attempt_count = attempt_count + 1,
    last_attempt_at = :now
WHERE id = :id
  AND status IN ('DUE', 'FAILED')
  AND (next_retry_at IS NULL OR next_retry_at <= :now)
  AND (claim_expires_at IS NULL OR claim_expires_at < :now);
```

A claim succeeds only when exactly one row is updated. The loser skips the occurrence.

#### Phase 3 — Post atomically

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)
public void process(UUID occurrenceId, UUID claimToken) {
    RecurringOccurrence occurrence =
            occurrenceRepository.findByIdForUpdate(occurrenceId).orElseThrow();

    if (occurrence.getStatus() != PROCESSING
            || !claimToken.equals(occurrence.getClaimToken())) {
        return; // stale worker
    }

    CreateTransactionRequest request = occurrence.toTransactionRequest();
    TransactionResponse transaction =
            transactionService.create(occurrence.getUserId(), request);

    occurrence.setTransactionId(transaction.id());
    occurrence.setStatus(POSTED);
    occurrence.setPostedAt(clock.instant());
    occurrence.clearClaim();
    // commit: transaction row, balance changes, and POSTED status together
}
```

**Why this is safe:**

1. `transactionService.create` and the occurrence status update share one database transaction.
2. If the occurrence update fails (optimistic lock or stale claim), the whole transaction rolls back — including the new transaction row and balance change.
3. The occurrence `@Version` plus the conditional claim means two workers cannot both commit `POSTED`.
4. `(schedule_id, scheduled_date)` is unique, so one date cannot have two occurrence rows.
5. `transaction_id` is unique, so two occurrences cannot link the same transaction.
6. The claim token prevents a worker whose lease expired from posting after another worker took over.

### 6.4 Failure recording

If `process` throws, its transaction rolls back. The orchestrator then calls a separate `@Transactional(REQUIRES_NEW)` failure recorder:

- Retryable (`CONCURRENCY_CONFLICT`, deadlock, serialization, timeout):
  - if `attempt_count < maxAttempts`: set `FAILED`, `next_retry_at = now + backoff`, clear claim;
  - else: set `FAILED` terminal, clear claim.
- Non-retryable (`BAD_REQUEST`, `RESOURCE_NOT_FOUND`, `ACCOUNT_INACTIVE`, `CURRENCY_MISMATCH`, category mismatch):
  - set `FAILED` immediately with `failure_code` and a user-actionable message;
  - clear claim;
  - optionally auto-pause the schedule after a threshold (decision D7).

### 6.5 Crash recovery

A recovery step runs on every scheduler tick:

```sql
UPDATE recurring_occurrences
SET status = CASE WHEN attempt_count >= :max THEN 'FAILED' ELSE 'DUE' END,
    claim_token = NULL,
    claim_expires_at = NULL,
    claimed_by = NULL,
    next_retry_at = CASE WHEN attempt_count >= :max THEN NULL ELSE :backoff END
WHERE status = 'PROCESSING'
  AND claim_expires_at < :now;
```

This handles a process that died after claiming but before committing.

### 6.6 Duplicate HTTP requests

**[P]** The occurrence ID is the idempotency key.

- `POST /api/recurring/occurrences/{id}/post`
  - `DUE` → claim and post; return `{ occurrence, transaction }`.
  - `POSTED` → return the existing occurrence and linked transaction with `200`; do **not** create another.
  - `PROCESSING` → `409 OCCURRENCE_IN_PROGRESS`.
  - `FAILED` → retry path.
  - `SKIPPED` → `409 OCCURRENCE_NOT_POSTABLE`.
- The frontend disables the action while the mutation is pending.
- Two simultaneous requests: one claims; the other gets `409` or, if the first already committed, the idempotent `POSTED` response.

### 6.7 Missed windows and catch-up

**[P]** Configurable policy:

| Situation | Behavior |
|---|---|
| Manual mode, occurrence within `catchUpWindowDays` (default 31) | Materialize as `DUE` for review. |
| Manual mode, occurrence older than window | Materialize as `SKIPPED / MISSED_WINDOW`. |
| Automatic mode, `scheduled_for` within `autoPostGraceHours` (default 48) | Auto-post. |
| Automatic mode, older than grace | Materialize as `DUE` with `auto_post_deferred = true`; require manual review. |
| Automatic mode, older than catch-up window | `SKIPPED / MISSED_WINDOW`. |

This prevents a long outage from silently posting months of transactions while keeping recent occurrences recoverable.

### 6.8 Scheduler activation

**[P]**

```java
@EnableScheduling
@Configuration
public class RecurringSchedulingConfig { ... }
```

```java
@Scheduled(fixedDelayString = "${nova.recurring.scheduler.interval:60000}")
public void processDue() { ... }
```

Properties:

```yaml
nova:
  recurring:
    scheduler:
      enabled: ${NOVA_RECURRING_SCHEDULER_ENABLED:true}
      interval: ${NOVA_RECURRING_SCHEDULER_INTERVAL:60000}
      batch-size: ${NOVA_RECURRING_BATCH_SIZE:50}
      claim-lease-seconds: ${NOVA_RECURRING_CLAIM_LEASE:300}
      max-attempts: ${NOVA_RECURRING_MAX_ATTEMPTS:3}
      retry-backoff-seconds: ${NOVA_RECURRING_RETRY_BACKOFF:60}
      catch-up-window-days: ${NOVA_RECURRING_CATCHUP_DAYS:31}
      auto-post-grace-hours: ${NOVA_RECURRING_AUTO_POST_GRACE:48}
      max-consecutive-failures: ${NOVA_RECURRING_MAX_FAILURES:3}
```

Tests set `nova.recurring.scheduler.enabled=false` and invoke `processDue()` directly with a fixed `Clock`.

### 6.9 Multi-instance behavior

Every instance runs the scheduler. No leader election is required:

- Materialization is idempotent via the unique key.
- Claiming is atomic via the conditional `UPDATE`.
- Posting is protected by the occurrence `@Version` and the single transaction.
- Recovery is idempotent.

This is the safest approach for the current PostgreSQL-only architecture and avoids new infrastructure.

---

## 7. Database migration proposal

### 7.1 Migration

**[P]** Add `V9__recurring_transactions.sql`. Do not modify V1–V8.

The migration is additive and backward compatible: two new tables, constraints, and indexes. No existing table or column changes.

```sql
-- Phase 8A: Recurring transactions.
-- Additive only. V1-V8 are never edited.

CREATE TABLE recurring_schedules (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    name                    VARCHAR(120) NOT NULL,
    transaction_type        VARCHAR(16) NOT NULL,
    amount                  NUMERIC(18, 4) NOT NULL,
    currency                VARCHAR(8) NOT NULL,
    account_id              UUID NOT NULL REFERENCES accounts (id) ON DELETE NO ACTION,
    destination_account_id  UUID REFERENCES accounts (id) ON DELETE NO ACTION,
    category_id             UUID REFERENCES categories (id) ON DELETE NO ACTION,
    merchant                VARCHAR(255),
    note                    VARCHAR(255),
    tags                    VARCHAR(255),
    frequency               VARCHAR(16) NOT NULL,
    day_of_week             SMALLINT,
    day_of_month            SMALLINT,
    month_of_year           SMALLINT,
    start_date              DATE NOT NULL,
    end_date                DATE,
    max_occurrences         INTEGER,
    next_occurrence_date    DATE,
    next_occurrence_at      TIMESTAMPTZ,
    auto_post               BOOLEAN NOT NULL DEFAULT false,
    status                  VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    timezone                VARCHAR(64) NOT NULL,
    pause_reason            VARCHAR(32),
    last_error              VARCHAR(512),
    template_version        INTEGER NOT NULL DEFAULT 1,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_rs_id_user UNIQUE (id, user_id),
    CONSTRAINT ck_rs_amount CHECK (amount > 0),
    CONSTRAINT ck_rs_type CHECK (transaction_type IN ('INCOME', 'EXPENSE', 'TRANSFER')),
    CONSTRAINT ck_rs_frequency CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY', 'YEARLY')),
    CONSTRAINT ck_rs_status CHECK (status IN ('ACTIVE', 'PAUSED', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT ck_rs_dates CHECK (end_date IS NULL OR end_date >= start_date),
    CONSTRAINT ck_rs_max CHECK (max_occurrences IS NULL OR max_occurrences > 0),
    CONSTRAINT ck_rs_shape CHECK (
        (transaction_type = 'TRANSFER'
            AND destination_account_id IS NOT NULL
            AND category_id IS NULL)
        OR
        (transaction_type IN ('INCOME', 'EXPENSE')
            AND destination_account_id IS NULL
            AND category_id IS NOT NULL)
    ),
    CONSTRAINT ck_rs_recurrence CHECK (
        (frequency = 'DAILY'
            AND day_of_week IS NULL AND day_of_month IS NULL AND month_of_year IS NULL)
        OR (frequency = 'WEEKLY'
            AND day_of_week BETWEEN 1 AND 7
            AND day_of_month IS NULL AND month_of_year IS NULL)
        OR (frequency = 'MONTHLY'
            AND day_of_month BETWEEN 1 AND 31
            AND day_of_week IS NULL AND month_of_year IS NULL)
        OR (frequency = 'YEARLY'
            AND month_of_year BETWEEN 1 AND 12
            AND day_of_month BETWEEN 1 AND 31
            AND day_of_week IS NULL)
    )
);

CREATE TABLE recurring_occurrences (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    schedule_id             UUID NOT NULL,
    user_id                 UUID NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    scheduled_date          DATE NOT NULL,
    scheduled_for           TIMESTAMPTZ NOT NULL,
    sequence_number         INTEGER NOT NULL,
    status                  VARCHAR(16) NOT NULL DEFAULT 'DUE',
    transaction_type        VARCHAR(16) NOT NULL,
    amount                  NUMERIC(18, 4) NOT NULL,
    currency                VARCHAR(8) NOT NULL,
    account_id              UUID NOT NULL REFERENCES accounts (id) ON DELETE NO ACTION,
    destination_account_id  UUID REFERENCES accounts (id) ON DELETE NO ACTION,
    category_id             UUID REFERENCES categories (id) ON DELETE NO ACTION,
    merchant                VARCHAR(255),
    note                    VARCHAR(255),
    tags                    VARCHAR(255),
    template_version        INTEGER NOT NULL,
    auto_post               BOOLEAN NOT NULL,
    auto_post_deferred      BOOLEAN NOT NULL DEFAULT false,
    transaction_id          UUID UNIQUE REFERENCES transactions (id) ON DELETE SET NULL,
    failure_code            VARCHAR(64),
    failure_message         VARCHAR(512),
    attempt_count           INTEGER NOT NULL DEFAULT 0,
    last_attempt_at         TIMESTAMPTZ,
    next_retry_at           TIMESTAMPTZ,
    claim_token             UUID,
    claimed_by              VARCHAR(128),
    claim_expires_at        TIMESTAMPTZ,
    posted_at               TIMESTAMPTZ,
    skipped_at              TIMESTAMPTZ,
    skip_reason             VARCHAR(32),
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_ro_schedule_user
        FOREIGN KEY (schedule_id, user_id)
        REFERENCES recurring_schedules (id, user_id) ON DELETE CASCADE,
    CONSTRAINT uq_ro_schedule_date UNIQUE (schedule_id, scheduled_date),
    CONSTRAINT ck_ro_status CHECK (status IN ('DUE', 'PROCESSING', 'POSTED', 'SKIPPED', 'FAILED')),
    CONSTRAINT ck_ro_amount CHECK (amount > 0),
    CONSTRAINT ck_ro_sequence CHECK (sequence_number > 0),
    CONSTRAINT ck_ro_shape CHECK (
        (transaction_type = 'TRANSFER'
            AND destination_account_id IS NOT NULL
            AND category_id IS NULL)
        OR
        (transaction_type IN ('INCOME', 'EXPENSE')
            AND destination_account_id IS NULL
            AND category_id IS NOT NULL)
    )
);

CREATE INDEX idx_rs_user_status
    ON recurring_schedules (user_id, status);
CREATE INDEX idx_rs_due
    ON recurring_schedules (status, next_occurrence_at)
    WHERE status = 'ACTIVE';

CREATE INDEX idx_ro_user_status_date
    ON recurring_occurrences (user_id, status, scheduled_date DESC);
CREATE INDEX idx_ro_schedule_date
    ON recurring_occurrences (schedule_id, scheduled_date DESC);
CREATE INDEX idx_ro_due
    ON recurring_occurrences (scheduled_date)
    WHERE status = 'DUE';
CREATE INDEX idx_ro_retry
    ON recurring_occurrences (next_retry_at)
    WHERE status = 'FAILED';
CREATE INDEX idx_ro_claim
    ON recurring_occurrences (claim_expires_at)
    WHERE status = 'PROCESSING';
```

### 7.2 Constraint and delete-behavior notes

- `ON DELETE NO ACTION` on schedule account/category FKs is intentional. `NO ACTION` is checked at the end of the statement, allowing a `DELETE FROM app_users` cascade to remove schedules and accounts in one statement. A direct account delete still fails while a schedule references it. This must be covered by a migration test.
- `recurring_occurrences.transaction_id` is `UNIQUE` and `ON DELETE SET NULL`. If a user deletes a generated transaction, the occurrence remains `POSTED` with a null link. It is **not** re-postable, preventing accidental duplication. The UI should show "linked transaction deleted."
- The composite FK `(schedule_id, user_id)` enforces that an occurrence cannot belong to a different user than its schedule.
- `recurring_schedules.next_occurrence_at` is the scheduler's indexed due key; `next_occurrence_date` is the human-facing date. Both are updated together.
- No `transactions` table change is required. Provenance is available by joining `recurring_occurrences.transaction_id`.

### 7.3 Migration strategy

1. Add V9 only.
2. Map entities exactly to the DDL; `ddl-auto=validate` enforces this.
3. Run the existing H2 suite (entities create their own schema).
4. Run a PostgreSQL migration/validation test with Flyway enabled.
5. Verify the user-delete cascade and direct account/category delete behavior.
6. Do not add undo migrations; Flyway convention is forward-only.

---

## 8. API contract proposal

### 8.1 Endpoints

**[P]** All endpoints are authenticated and scoped to `principal.getUserId()`. No request body accepts `userId`.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/recurring/schedules` | List schedules; optional `status` filter |
| `POST` | `/api/recurring/schedules` | Create schedule |
| `GET` | `/api/recurring/schedules/{id}` | Get schedule with upcoming projections |
| `PATCH` | `/api/recurring/schedules/{id}` | Edit future-affecting fields |
| `POST` | `/api/recurring/schedules/{id}/pause` | Pause |
| `POST` | `/api/recurring/schedules/{id}/resume` | Resume |
| `POST` | `/api/recurring/schedules/{id}/cancel` | Cancel terminally |
| `POST` | `/api/recurring/schedules/preview` | Preview next N recurrence dates |
| `GET` | `/api/recurring/schedules/{id}/occurrences` | Occurrence history for one schedule |
| `GET` | `/api/recurring/occurrences` | Occurrence history across schedules; filters + pagination |
| `GET` | `/api/recurring/occurrences/{id}` | One occurrence |
| `POST` | `/api/recurring/occurrences/{id}/post` | Manually post a due/failed occurrence (idempotent) |
| `POST` | `/api/recurring/occurrences/{id}/skip` | Skip an occurrence |
| `POST` | `/api/recurring/occurrences/{id}/retry` | Retry a failed occurrence |

Optional, P2:

- `GET /api/recurring/summary` — counts by status and next due date for dashboard/summary cards.

### 8.2 Request DTOs

**`CreateRecurringScheduleRequest`**

```json
{
  "name": "Rent",
  "transactionType": "EXPENSE",
  "amount": 1800.00,
  "accountId": "uuid",
  "destinationAccountId": null,
  "categoryId": "uuid",
  "merchant": "Landlord",
  "note": "Monthly rent",
  "tags": null,
  "frequency": "MONTHLY",
  "dayOfMonth": 31,
  "startDate": "2026-01-31",
  "endDate": null,
  "maxOccurrences": null,
  "autoPost": false,
  "timezone": "America/New_York"
}
```

Validation:

| Field | Rule |
|---|---|
| `name` | required, 1–120 chars |
| `transactionType` | required enum |
| `amount` | required, > 0 |
| `accountId` | required; owned by principal; active |
| `destinationAccountId` | required for `TRANSFER`; must differ; owned; active; same currency as source |
| `categoryId` | required for `INCOME`/`EXPENSE`; owned; type must match; forbidden for `TRANSFER` |
| `merchant` / `note` / `tags` | max 255 |
| `frequency` | required enum |
| `dayOfWeek` | required for `WEEKLY`, 1–7; forbidden otherwise |
| `dayOfMonth` | required for `MONTHLY`/`YEARLY`, 1–31; forbidden otherwise |
| `monthOfYear` | required for `YEARLY`, 1–12; forbidden otherwise |
| `startDate` | required; not older than `maxBackdateDays` |
| `endDate` | optional; `>= startDate` |
| `maxOccurrences` | optional; > 0 |
| `autoPost` | optional boolean; default `false` |
| `timezone` | optional IANA ID; defaults to user timezone or UTC |
| `currency` | **not accepted**; derived from account |

**`UpdateRecurringScheduleRequest`** — same fields optional, plus:

- `applyToUnpostedOccurrences` (boolean, default `false`) — explicit recovery action that updates `DUE`/`FAILED` occurrence snapshots to the new template and resets `FAILED` to `DUE`.
- Effective-state validation after merge.
- Reject edits when `CANCELLED` or `COMPLETED`.
- Reject `startDate` older than today on edit; future-only.
- Enabling `autoPost` applies only to future occurrences; existing due occurrences keep their mode snapshot.

**`PostOccurrenceRequest`** — empty in 8A. Manual review is read-only: post the snapshot or skip. Editing is done on the generated transaction afterward. (Decision D10.)

**`SkipOccurrenceRequest`**

```json
{ "reason": "No longer needed" }
```

### 8.3 Response DTOs

**`RecurringScheduleResponse`**

Includes: `id`, `name`, `transactionType`, `amount`, `currency`, `account`, `destinationAccount`, `category`, `merchant`, `note`, `tags`, `frequency`, `dayOfWeek`, `dayOfMonth`, `monthOfYear`, `startDate`, `endDate`, `maxOccurrences`, `autoPost`, `status`, `timezone`, `nextOccurrenceDate`, `nextOccurrenceAt`, `templateVersion`, `createdAt`, `updatedAt`, plus:

- `upcoming`: next 3 projected occurrences with status `SCHEDULED`
- `dueCount`, `failedCount` (optional convenience)
- `lastError` / `pauseReason`

**`RecurringOccurrenceResponse`**

Includes: `id`, `scheduleId`, `scheduleName`, `scheduledDate`, `scheduledFor`, `sequenceNumber`, `status`, `transactionType`, `amount`, `currency`, `account`, `destinationAccount`, `category`, `merchant`, `note`, `tags`, `transactionId`, `failureCode`, `failureMessage`, `attemptCount`, `postedAt`, `skippedAt`, `skipReason`, `createdAt`, `updatedAt`.

**`PostOccurrenceResponse`**

```json
{
  "occurrence": { "...": "..." },
  "transaction": { "...": "..." },
  "alreadyPosted": false
}
```

### 8.4 Pagination and filtering

**[P]** Occurrence history can grow without bound, so it must be paginated. Schedules are user-bounded and can follow Nova's existing list style, but a small page wrapper is acceptable.

Introduce `PageResponse<T>` in `com.nova.common.api`:

```java
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext) {}
```

`GET /api/recurring/occurrences`:

| Param | Behavior |
|---|---|
| `status` | Optional occurrence status |
| `scheduleId` | Optional schedule scope; ownership enforced |
| `from`, `to` | Optional `scheduledDate` range |
| `page` | Default 0 |
| `size` | Default 20, max 100 |
| `sort` | Fixed `scheduledDate,desc` for history; `asc` for upcoming |

### 8.5 Error responses

Reuse the standard envelope. Add stable codes:

| Code | HTTP | Meaning |
|---|---|---|
| `RECURRING_SCHEDULE_NOT_EDITABLE` | 409 | Schedule is `CANCELLED` or `COMPLETED` |
| `OCCURRENCE_NOT_DUE` | 409 | Occurrence is not yet due |
| `OCCURRENCE_IN_PROGRESS` | 409 | Another worker/request holds the claim |
| `OCCURRENCE_NOT_POSTABLE` | 409 | Occurrence is `SKIPPED` or otherwise terminal |
| `CURRENCY_MISMATCH` | 400 | Transfer accounts or account snapshot currencies differ |
| `ACCOUNT_INACTIVE` | 400 | Account deactivated before posting |

Existing `RESOURCE_NOT_FOUND`, `VALIDATION_ERROR`, `CONFLICT`, `CONCURRENCY_CONFLICT`, and `BAD_REQUEST` cover the rest. Other users' schedule/occurrence IDs return `404`, matching Nova's existing ownership pattern.

### 8.6 Security

- Every endpoint uses `@AuthenticationPrincipal NovaUserPrincipal`.
- Repository methods always include `userId`.
- Account/category references are revalidated for ownership at create, update, and posting.
- The scheduler passes the occurrence's stored `user_id` to `TransactionService.create`; it never trusts request input.
- No endpoint exposes another user's data through IDs, filters, or counts.

---

## 9. Frontend implementation proposal

### 9.1 Routes and navigation

**[P]**

- Add `/recurring` to `frontend/src/routes/router.tsx`.
- Add a Sidebar item after Transactions: **Recurring**, icon `Repeat` or `CalendarClock`.
- Do not redesign unrelated pages.

### 9.2 Page structure

`frontend/src/pages/Recurring.tsx`:

1. Header: "Recurring transactions" with a short description and **New schedule** button.
2. Summary strip using existing `StatCard`:
   - Active schedules
   - Due for review
   - Failed occurrences
   - Next 30 days (projected)
3. Tabs or segmented control:
   - **Schedules**
   - **Occurrences**
4. Schedules tab:
   - Card/list of schedules.
   - Each card: name, type icon, amount, account/category (or source → destination), recurrence summary, mode badge (`Manual` / `Automatic`), status badge (`Active` / `Paused` / `Completed` / `Cancelled`), next occurrence, due/failed counts.
   - Actions: Edit, Pause/Resume, Cancel (ConfirmDialog).
5. Occurrences tab:
   - Filters: status, schedule, date range.
   - Paginated list/table.
   - Row: date, schedule, amount, status badge, mode, failure message, actions.
   - `DUE`: Post, Skip.
   - `FAILED`: Retry, Skip, View schedule.
   - `POSTED`: View transaction.
   - `SKIPPED`: reason.

### 9.3 Schedule form

`RecurringScheduleFormDialog.tsx` or a full-page form, matching the Budget/Goal dialog patterns.

Fields:

- Name
- Type (`Income`, `Expense`, `Transfer`)
- Amount
- Account
- Destination account (transfer only)
- Category (income/expense only)
- Merchant, note, tags
- Frequency
- Weekly day selector (when `WEEKLY`)
- Monthly day selector (when `MONTHLY`/`YEARLY`)
- Month selector (when `YEARLY`)
- Start date
- End date (optional)
- Max occurrences (optional)
- Timezone (defaulted, editable)
- Mode:
  - **Manual review (recommended)**
  - **Automatic posting**
- When automatic is selected, require an explicit checkbox:
  > "I understand Nova will record a transaction automatically on each due date. This does not confirm that an external payment cleared."
- Recurrence preview: call the preview endpoint and render the next 3–5 dates.
- Edit mode: show a warning that changes apply to future occurrences; existing due occurrences keep their details. Offer `applyToUnpostedOccurrences` only when there are due/failed occurrences.

Use `react-hook-form` + `zod` in `frontend/src/lib/validations.ts`:

```ts
export const RECURRENCE_FREQUENCIES = ['DAILY', 'WEEKLY', 'MONTHLY', 'YEARLY'] as const;

export const recurringScheduleSchema = z.object({ ... }).superRefine(...);
```

Conditional validation mirrors the backend: transfer/category rules, weekly/monthly/yearly field requirements, end date ordering, max occurrences, and auto-post acknowledgement.

### 9.4 Occurrence history and recovery

- Status badges:
  - `DUE` → warning
  - `POSTED` → success, label **Recorded**
  - `FAILED` → danger
  - `SKIPPED` → outline
  - `PROCESSING` → primary
- Inline help text:
  > "Recorded means Nova created a transaction in your ledger. It does not confirm that an external payment cleared."
- Failed rows show `failureCode`/`failureMessage`, attempt count, and a Retry action.
- If the schedule auto-paused after failures, show a banner with a Resume action.
- Empty states per filter, loading skeletons, error panel with Retry, and toast feedback for mutations.

### 9.5 Hooks and API client

**[P]**

`frontend/src/hooks/useRecurring.ts`:

- `useRecurringSchedules(status?)`
- `useRecurringSchedule(id)`
- `useCreateRecurringSchedule`
- `useUpdateRecurringSchedule`
- `usePauseRecurringSchedule`
- `useResumeRecurringSchedule`
- `useCancelRecurringSchedule`
- `useRecurringOccurrences(query)`
- `usePostOccurrence`
- `useSkipOccurrence`
- `useRetryOccurrence`
- `useRecurrencePreview`

Invalidation:

- schedules → `['recurring','schedules']`
- occurrences → `['recurring','occurrences']`
- posting/skipping → also invalidate `['transactions']`, `['accounts']`, `['dashboard']` because a transaction and balance may change.

`frontend/src/lib/api.ts` adds a `recurringApi` object with typed methods.

`frontend/src/types/index.ts` adds:

- `RecurrenceFrequency`
- `RecurringScheduleStatus`
- `RecurringOccurrenceStatus`
- `RecurringSchedule`
- `RecurringOccurrence`
- request/response payloads
- `RecurringOccurrenceQuery`
- `PageResponse<T>`

### 9.6 Visual and accessibility rules

- Use existing tokens, `Card`, `Badge`, `Button`, `Dialog`, `ConfirmDialog`, `TextField`, `Select`, `EmptyState`, `Skeleton`, `LoadingState`, `Toast`.
- No new design system.
- Responsive: cards on mobile, list/table on desktop.
- Accessible labels for icon buttons, keyboard-reachable controls, visible focus states.
- Destructive actions use `ConfirmDialog` with clear consequences.

---

## 10. Detailed implementation roadmap

**[P]** Each sub-stage is independently reviewable.

### 8A.1 — Recurrence engine and preview

Deliverables:

- `RecurrenceFrequency`, `RecurrenceRule`, `RecurrenceDate`, `RecurrenceCalculator`.
- Uses `FinancialDates.dayOfMonthClamped`; no drift.
- `POST /api/recurring/schedules/preview`.
- Unit tests for daily/weekly/monthly/yearly, month-end, leap day, end date, max occurrences.

Review gate: date correctness, no duplicate recurrence logic, deterministic clock tests.

### 8A.2 — V9 schema, entities, repositories

Deliverables:

- `V9__recurring_transactions.sql`.
- `RecurringSchedule`, `RecurringOccurrence`, enums, repositories, mappers.
- Flyway/`ddl-auto=validate` compatibility.
- PostgreSQL migration test.
- User-delete cascade and account/category delete behavior verified.

Review gate: additive migration only; no V1–V8 edits; constraints/indexes correct.

### 8A.3 — Schedule CRUD and lifecycle

Deliverables:

- Schedule service, controller, DTOs, validation, ownership.
- Create/edit/pause/resume/cancel.
- `nextOccurrenceDate`/`nextOccurrenceAt` computation.
- Snapshot rule and `templateVersion`.
- API tests for validation, ownership, lifecycle, timezone.

Review gate: no posting yet; schedule state is correct and isolated.

### 8A.4 — Occurrence materialization, claim, and atomic posting

Deliverables:

- Occurrence materialization with unique-key idempotency.
- Atomic claim/lease.
- `RecurringPostingService` using `TransactionService.create` in one transaction.
- Recovery of expired `PROCESSING`.
- Retry/backoff and failure recording.
- Scheduler config and `@Scheduled` activation.
- H2 integration tests and PostgreSQL concurrency tests.

Review gate: one occurrence cannot create two transactions; crash/restart safe; multi-instance safe.

### 8A.5 — Manual review endpoints

Deliverables:

- `post`, `skip`, `retry`.
- Idempotent post semantics.
- `PageResponse` occurrence listing with filters.
- Tests for duplicate HTTP, wrong user, terminal states.

Review gate: manual mode changes balances only on explicit post; no automatic change on due.

### 8A.6 — Frontend

Deliverables:

- Types, API client, hooks.
- `/recurring` route and Sidebar entry.
- Schedules page/cards, form dialog, recurrence preview, mode consent.
- Occurrence history, filters, pagination, failed recovery.
- Empty/loading/error/validation states.
- Frontend validation tests (decision D13).

Review gate: matches Nova visual system; no unrelated redesign; all states covered.

### 8A.7 — Documentation, CI, and regression

Deliverables:

- `docs/CHANGELOG.md` 8A entry.
- `docs/DECISION_LOG.md` Phase 8A decisions.
- `docs/DATABASE_DESIGN.md` V9 section.
- `README.md` recurring API section.
- PostgreSQL CI job and scheduler-disabled test profile.
- Full regression: backend tests, frontend lint/typecheck/build.

Review gate: release-ready; no existing tests weakened.

---

## 11. Risks and mitigations

| ID | Risk | Severity | Mitigation |
|---|---|---|---|
| R1 | One occurrence creates two transactions | **P0** | Unique `(schedule_id, scheduled_date)`, unique `transaction_id`, occurrence `@Version`, atomic claim, transaction + `POSTED` in one DB transaction, claim token |
| R2 | Cross-user access / IDOR | **P0** | Principal-only user ID, `findByIdAndUserId`, composite `(schedule_id, user_id)` FK, 404 for foreign IDs |
| R3 | Balance corruption | **P0** | Only `TransactionService` mutates balances; account `@Version`; full rollback |
| R4 | Automatic posting without consent | **P0** | `auto_post` default false; explicit checkbox; backend boolean; audit fields |
| R5 | Crash after claim / before commit | **P0** | Durable `PROCESSING` + lease + recovery; same-transaction commit |
| R6 | Missed occurrences after downtime | **P1** | Bounded catch-up; auto-post grace; `SKIPPED / MISSED_WINDOW`; UI visibility |
| R7 | Timezone/DST drift | **P1** | Schedule timezone snapshot; `LocalDate` semantics; `startOfDayInstant`; DST tests |
| R8 | Month-end drift | **P1** | Explicit `day_of_month`; `dayOfMonthClamped` per target month; tests |
| R9 | Optimistic-lock conflicts | **P1** | Bounded retry for retryable errors; occurrence idempotency makes retry safe; `FAILED` after max |
| R10 | Account/category invalid at posting | **P1** | Snapshot + revalidation; actionable `FAILED`; retry/skip; `applyToUnpostedOccurrences` |
| R11 | Cross-currency transfer | **P1** | Prohibit mismatched currencies for schedules; flag existing transaction gap separately |
| R12 | H2/PostgreSQL divergence | **P1** | PostgreSQL CI service, Flyway validation, PG concurrency tests |
| R13 | Scheduler runs in tests | **P1** | `nova.recurring.scheduler.enabled=false`; direct service invocation |
| R14 | Duplicate frontend requests | **P1** | Idempotent post by occurrence ID; 409 for `PROCESSING`; disabled pending button |
| R15 | Unbounded occurrence history | **P2** | Pagination, indexes, optional retention policy later |
| R16 | No notifications | **P2** | Out of scope; due counts visible in the UI only |
| R17 | No frontend test harness | **P2** | Add Vitest + RTL (decision D13) |
| R18 | Stale sidebar version | **P2** | Update in release |
| R19 | Generated transaction deleted | **P2** | `ON DELETE SET NULL`; occurrence stays `POSTED`; UI note; no re-post |
| R20 | Configuration mis-tuning | **P2** | Documented defaults; safe bounds; startup validation |

---

## 12. Test matrix

| Area | Test | Type | Expected |
|---|---|---|---|
| Recurrence | Daily +n | Unit | Consecutive dates |
| Recurrence | Weekly selected day | Unit | First on/after start; +7n |
| Recurrence | Monthly 31 | Unit | Jan 31 → Feb 28/29 → Mar 31 → Apr 30 |
| Recurrence | Monthly 30 / 29 | Unit | Correct clamping, no drift |
| Recurrence | Leap-day yearly | Unit | Feb 29 → Feb 28 → … → Feb 29 |
| Recurrence | End date / max occurrences | Unit | Stops exactly at bound |
| Recurrence | Start date mid-month | Unit | First rule date on/after start |
| Timezone | UTC, Asia/Kolkata, America/New_York | Unit | `scheduled_for` correct |
| Timezone | US spring/fall DST | Unit | No date shift |
| Timezone | Midnight-DST zone (e.g. America/Santiago) | Unit | `atStartOfDay` resolves safely |
| Timezone | Profile change after creation | Integration | Existing schedule zone unchanged |
| Schedule lifecycle | Create/edit/pause/resume/cancel | Integration | Allowed transitions; terminal states enforced |
| Schedule lifecycle | Edit affects future only | Integration | Due occurrence snapshot unchanged |
| Schedule lifecycle | `applyToUnpostedOccurrences` | Integration | Due/failed snapshots updated explicitly |
| Ownership | Other user's schedule/occurrence | Integration | 404 |
| Validation | Type/account/category/currency rules | Integration | 400 with field errors |
| Materialization | Due dates inserted once | Integration | Unique constraint; no duplicates |
| Scheduler | Restart after materialization | Integration | No duplicate occurrences |
| Scheduler | Crash after claim | Integration | Lease recovery returns to `DUE` |
| Scheduler | Two workers same occurrence | PG integration | Exactly one `POSTED` |
| Scheduler | Two scheduler runs | PG integration | No duplicate transactions |
| Scheduler | Missed window | Integration | `SKIPPED / MISSED_WINDOW` |
| Scheduler | Auto-post grace | Integration | Older occurrence deferred to `DUE` |
| Posting | Expense/income/transfer | Integration | Correct balance effects |
| Posting | Transfer preserves total | Integration | Source + destination total unchanged |
| Posting | Atomic rollback | Integration | Failure leaves no transaction/balance change |
| Posting | Optimistic conflict retry | PG integration | Bounded retry; no duplicate |
| Posting | Deactivated account | Integration | `FAILED`, actionable message |
| Posting | Currency mismatch | Integration | `FAILED` / `CURRENCY_MISMATCH` |
| API | Manual post idempotency | Integration | Second call returns existing; no second transaction |
| API | Duplicate concurrent post | PG integration | One transaction only |
| API | Skip / retry | Integration | Correct transitions |
| API | Pagination/filtering | Integration | Stable page metadata |
| Frontend | Zod recurrence rules | Unit | Invalid combinations rejected |
| Frontend | Auto-post consent | Unit/component | Submit blocked until acknowledged |
| Frontend | Occurrence status rendering | Component | Correct labels/actions |
| Frontend | Empty/loading/error | Component | All states render |
| Regression | Existing backend suite | Integration | Unchanged and passing |
| Regression | Frontend lint/typecheck/build | CI | Passing |

**Test environment notes:**

- Use the injected `Clock` for all date tests.
- Disable the scheduler in tests; call `processDue()` directly.
- Keep existing H2 tests. Add a PostgreSQL CI job for Flyway, constraints, and true concurrency.
- Do not weaken or remove existing tests.

---

## 13. Decisions requiring approval

| ID | Decision | Recommendation | Alternative |
|---|---|---|---|
| D1 | Occurrence persistence model | Materialize when due; project future occurrences as `SCHEDULED` | Pre-materialize a 12-month horizon |
| D2 | Status set | `DUE`, `PROCESSING`, `POSTED`, `SKIPPED`, `FAILED`; projected `SCHEDULED`; no `CONFIRMED` | Add `CONFIRMED`/`CLEARED` now |
| D3 | Catch-up policy | Manual: 31-day window; auto: 48-hour grace; older → `SKIPPED`/deferred manual | Auto-post all missed occurrences |
| D4 | Pause behavior | Skip unposted due occurrences; resume from next future date | Keep due occurrences waiting |
| D5 | Edit scope | Snapshot; future-only; explicit `applyToUnpostedOccurrences` | Update all unposted occurrences automatically |
| D6 | Timezone handling | Snapshot at creation; explicit edit to change | Resolve dynamically from user profile |
| D7 | Failure auto-pause | Pause schedule after 3 consecutive/non-retryable failures | Never auto-pause |
| D8 | Retry policy | 3 automatic attempts with exponential backoff; manual retry unlimited | No automatic retry |
| D9 | Cross-currency transfers | Prohibit for schedules; require matching currencies | Allow with existing semantics |
| D10 | Manual review editing | Read-only post/skip in 8A; edit generated transaction afterward | Allow per-occurrence overrides |
| D11 | Scheduler cadence/limits | 60s interval, batch 50, 5-minute lease | Different values |
| D12 | PostgreSQL test approach | CI service container + Maven profile | Testcontainers |
| D13 | Frontend tests | Add Vitest + React Testing Library | No new test dependency |
| D14 | Recurrence preview | Backend preview endpoint | Client-side duplicate logic |
| D15 | Generated transaction deletion | Keep occurrence `POSTED`, link `SET NULL`, no re-post | Block deletion of generated transactions |
| D16 | `applyToUnpostedOccurrences` | Include as an explicit recovery flag | Separate endpoint |

---

## Closing note

This audit was read-only. No files, migrations, dependencies, or tests were modified or executed. The design above builds directly on Phase 8.0's `Clock`, `TimeZonePolicy`, `FinancialDates`, and account optimistic locking, reuses `TransactionService` for all financial effects, and introduces no scheduler infrastructure beyond Spring's built-in scheduling plus PostgreSQL-backed claims.
