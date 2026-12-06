# Banking Service — Design

Date: 2026-12-06
Status: Approved (2026-12-06)

## 1. Intent

A take-home assignment: build a Kotlin module that simulates basic banking operations
(open account with initial deposit, deposit, withdraw, transfer, check balance) with
in-memory storage. No API or server is required — "service" means a software component.

The assignment explicitly grades two things:

1. **Problem solving against real-world bank constraints** — money must never be created,
   lost, or overdrawn, even under concurrent access and client retries.
2. **Engineering best practices** — clear domain model, tests, reproducible build.

It is also the **base for a follow-up pair-programming session**, so the code must be easy
to read, run, and extend live (likely extensions: multi-currency/FX, statements, account
closure, a real database).

## 2. Goals, non-goals, anti-goals

**Goals**
- All five required operations, correct under concurrent use from many threads.
- No overdraft, ever. Total money in the system is conserved by transfers.
- Every money movement is recorded in an append-only transaction history (audit trail).
- Idempotent money-moving operations: a retried request never moves money twice.
- One-command verification: `./gradlew test`. No runnable `main`: end-to-end usage is shown
  by readable **scenario tests** (`BankScenarioTest`), used in the pair session (section 11).
- Built strictly **test-first (TDD)**, with a git history that shows it (section 9).

**Non-goals**
- HTTP/gRPC API, Spring, dependency-injection frameworks, persistence to disk/DB.
- Foreign-exchange conversion (the model is currency-aware; FX is a follow-up topic).
- Authentication/authorization, customers as a separate entity, account closure,
  interest, fees, limits, idempotency-key expiry.

**Anti-goals (would be a failure even if it "works")**
- Floating-point money (`Double`/`Float`) anywhere.
- Raw numbers passed around as money (`Long amount` parameters instead of `Money`).
- A transfer that can leave money half-moved (debited but not credited) on any error path.
- Overengineering that obscures the core logic (DTO layers, generic frameworks, event bus).
- Tests that pass only by luck (non-deterministic time/IDs, sleeps instead of latches).

## 3. Constraints

- Language: Kotlin (current stable, 2.4.x at time of writing).
- **JDK 25** via Gradle Java toolchain (`jvmToolchain(25)`). The machine currently has only
  JDK 27 installed, so the build applies the `org.gradle.toolchains.foojay-resolver-convention`
  plugin to auto-provision JDK 25.
- Build: Gradle (Kotlin DSL) with the Gradle wrapper committed. Gradle is not installed
  locally; the wrapper must be generated once (e.g. `brew install gradle` then
  `gradle wrapper`).
- Testing: JUnit 5 + `kotlin-test`. No other runtime dependencies.
- Storage: in-memory only, behind repository interfaces.
- The brief prescribes no method signatures, no submission format and no time limit
  ("take as long as you need"). The API in section 6 is our own design.

## 4. Approaches considered and decisions

### 4.1 Project shape
| Option | Trade-off |
|---|---|
| Runnable Spring Boot server | Brief says no API needed; framework noise hides the interesting logic. |
| Loose `.kt` files | No build, no tests, reviewer must figure out how to compile. |
| **Gradle Kotlin library + tests, with scenario tests as the demo** ✅ | One command to verify; zero framework noise; easy to extend live. A `main` demo was dropped: it would be the only untested code, and a library has no `main`. |

### 4.2 Money representation
| Option | Trade-off |
|---|---|
| `Int` minor units | Overflows at ~$21.4M — a real bug for corporate accounts. |
| `BigDecimal` | Correct, but `equals` is scale-sensitive (`2.0 != 2.00`) and needs rounding discipline. |
| **`Long` minor units wrapped in a `Money` value type** ✅ | Exact, fast, overflow-checked with `Math.addExact`/`subtractExact`; the type carries currency and validation. `BigDecimal` used only at the construction boundary (`Money.of(BigDecimal, Currency)`). |

Known limit of `Long` minor units, for discussion: no precision below one minor unit.
Interest, FX and percentage fees would be *calculated* in `BigDecimal` and rounded to minor
units with an explicit `RoundingMode` when *posted* (calculation precision vs settlement
precision). `Money` stays as is. Stored integers also depend on a currency's
`defaultFractionDigits`, which can change on redenomination (rare).

### 4.3 Currency
**Single-currency operations, currency-aware model** ✅. Every `Money` and `Account` carries a
`java.util.Currency`. Operations mixing currencies are rejected (`CurrencyMismatch`).
No FX — that is the natural follow-up extension.

### 4.4 Concurrency
| Option | Trade-off |
|---|---|
| A. One global lock | Trivially correct, fully serialized. Looks naive. |
| **B. Per-account locks acquired in sorted order** ✅ | Unrelated accounts run in parallel; global lock ordering makes deadlock impossible. |
| C. Optimistic versioning + retry | Closest to a DB, but more code and harder to explain live. |

### 4.5 Error handling
| Option | Trade-off |
|---|---|
| Exceptions only | Concise, but invisible in signatures; callers can forget; awkward to replay for idempotency. |
| Result types only | Explicit and exhaustive, but forces wrapping even for programmer bugs. |
| **Hybrid** ✅ | Expected business outcomes are **values** (`BankResult<T>` with a sealed `BankError`); programmer errors / invalid construction are **exceptions** (`require`/`check`). Rule: *"If the caller can reasonably react to it, it's a value; if it means someone wrote a bug, it's an exception."* |

Not `kotlin.Result` (failure is untyped `Throwable`), not Arrow (unjustified dependency).
One shared `BankError` hierarchy rather than per-operation error types (less boilerplate;
per-operation types are a possible refinement).

### 4.6 Idempotency — what gets recorded
| Option | Trade-off |
|---|---|
| Record only successes | Simpler; a retry after a lost failure response is re-evaluated and may succeed later — a "ghost success" that contradicts an answer already given. |
| **Record every business outcome** ✅ | *"A key gets exactly one answer, forever."* Retries are timing-independent. The client changes its mind with a new key. Matches Stripe / IETF `Idempotency-Key` practice. |

Recorded: `Success` and `Failure(BankError)` produced by the operation.
Not recorded: thrown exceptions (bugs — nothing was mutated, so retry is safe),
`IdempotencyConflict`, `RequestInProgress` (these describe the request, not an outcome).

**Concurrent duplicates (same key, same command, first still running):**
| Option | Trade-off |
|---|---|
| Wait for the first to finish (`CompletableFuture` + timeout) | Caller gets the real answer in one call, but blocks threads, still needs `RequestInProgress` on timeout, and must handle the first request throwing (re-reserve and run). Impractical across servers / with a DB. |
| **Reject with `RequestInProgress`** ✅ | Simple, never blocks. The duplicate is by definition a retry; the client retries and gets the replayed answer. Same as Stripe / IETF draft (`409 Conflict`). |

### 4.7 Structure
**`BankService` + repository interfaces + `UnitOfWork` interface + in-memory
implementations** ✅. The brief invites adding a database; the interfaces are that seam.
`Clock` and ID generators are injected for deterministic tests. No further layers.

### 4.8 Transaction boundary and locks
Modelled on how MySQL + Spring does it, so a DB version changes no service code.

| Option | Trade-off |
|---|---|
| Locks owned by `BankService` (an `AccountLocks` helper) | Simple, but every lock call site in the service would have to change for a DB: half a seam. |
| Repository exposes explicit `lock()` / `unlock()` | Manual unlock is the dangerous part (forgotten, or released in the wrong place). |
| **Repository acquires locks on read and on insert; the unit of work releases them** ✅ | Mirrors `SELECT … FOR UPDATE` + `@Transactional`: a lock's lifetime equals the unit of work, nobody calls unlock. Adding MySQL = new classes only. |

| Concern | MySQL + Spring | This design (in-memory) |
|---|---|---|
| Boundary of one business operation | `@Transactional` on the service | `unitOfWork.execute { … }` in the service |
| Acquiring row locks | Repository: `SELECT … FOR UPDATE`, `INSERT` | Repository: `findAllForUpdate(...)` and `insert(...)` take `ReentrantLock`s |
| Releasing locks | COMMIT / ROLLBACK | End of `execute` (`finally`) |

### 4.9 Failure during the write phase (rollback)
| Option | Trade-off |
|---|---|
| Undo log in `InMemoryUnitOfWork` | Real rollback, ~30 lines. But it protects only against JVM-level errors, whose correct handling is a restart, which loses in-memory state anyway. |
| **No rollback; JVM errors in the write phase are fatal** ✅ | All business checks and all fallible computation happen before the first write (8.3), so only JVM-level errors (`OutOfMemoryError`) can occur among the writes. The one write that can fail, `openAccount`'s `insert` of a taken number, is the first write and writes nothing when it fails (8.4). That is the durability limit of in-memory storage, made explicit (see 8.3 for the four conditions). A DB implementation gets full rollback from its transaction. |

Note: `OutOfMemoryError` does **not** kill the process by default. It is thrown in the
allocating thread only. Hence the README recommends `-XX:+ExitOnOutOfMemoryError` to
embedders (8.3).

## 5. Domain model

Package root: `bank` (builder's call on exact naming), split into `bank.domain`,
`bank.service`, `bank.repository` (interfaces incl. `UnitOfWork`; + `bank.repository.inmemory`),
(no `Main.kt`).

### 5.1 Value types
- **`Money(amountInMinorUnits: Long, currency: Currency)`**
  - Named `amountInMinorUnits` (e.g. `2345` = SGD 23.45), not `minorUnits`: in ISO 4217
    "minor unit" means the *number of decimal digits*, so the shorter name is ambiguous.
  - Invariant: `amountInMinorUnits >= 0` (amounts and balances are never negative in this
    domain).
  - `plus`/`minus` require same currency (throws — callers in the service check currency
    first and return `CurrencyMismatch` as a value); use `Math.addExact`/`subtractExact`.
    `minus` producing a negative is a bug → exception (the service checks funds first).
  - `plusOrNull` returns `null` instead of overflowing; the service turns that into
    `BalanceLimitExceeded` for a deposit or the receiving side of a transfer.
  - `isPositive`, `compareTo` (same currency only), `toString()` → e.g. `USD 23.45`.
  - Factory `Money.of(amount: BigDecimal, currency: Currency)`. `BigDecimal` is the JVM's
    standard exact-decimal type, and what JSON parsers and MySQL `DECIMAL` columns produce.
    There is no String factory: the library has no text-input boundary. The rule is
    **value-based**: `amount.setScale(currency.defaultFractionDigits, RoundingMode.UNNECESSARY)`,
    so `23.450` is accepted (it is exactly 23.45) and `23.456` is **rejected** (not rounded).
    Negative amounts and values beyond `Long` range are rejected. Works for JPY (0 digits)
    and KWD (3 digits). Tests use a test-only helper `sgd("23.45")` for readability.
  - Currencies whose `defaultFractionDigits` is `-1` (e.g. XAU) are rejected.
Single-field identifiers are `@JvmInline value class`es: zero runtime cost, but they make
argument mix-ups (`OpenAccount(ownerName, key)` with two `String`s) a compile error and keep
validation in one place. *Never pass raw primitives for domain concepts.*

- **`AccountNumber(value: String)`** (value class) — 10 digits: 9-digit sequence + 1 Luhn
  check digit. `init` validates format and check digit (invalid → exception). `Comparable`
  (used for lock ordering). *My call: Luhn check digit included as a lightweight real-bank
  touch.*
- **`TransactionId(value: UUID)`** (value class) — generated internally only, never parsed
  from input, so `UUID` guarantees the format at no cost; switching ID schemes later
  touches only this type.
- **`IdempotencyKey(value: String)`** (value class) — non-blank, max 255 characters.
- **Currency** is `java.util.Currency` (validated ISO 4217 code, provides
  `defaultFractionDigits`, one instance per code). A currency code string is resolved
  with `Currency.getInstance("SGD")` by whoever calls the library. Alternative noted for discussion: an own
  `enum class Currency(val fractionDigits: Int)` restricting the bank to currencies it
  supports — explicit, but every new currency needs a code change.

### 5.2 Entities
- **`Account`** — immutable data class snapshot:
  `number, ownerName, balance: Money, openedAt: Instant`, with a derived
  `val currency: Currency get() = balance.currency`. No separate stored `currency` field:
  one source of truth, so an account whose currency disagrees with its balance cannot be
  constructed.
  The repository stores the latest snapshot; the service replaces it via `copy(...)` inside
  a unit of work, while holding the account's lock. Returned values are snapshots — callers can never mutate
  shared state.
- **`Transaction`** — immutable, append-only:
  `id, idempotencyKey, type (DEPOSIT | WITHDRAWAL | TRANSFER), from: AccountNumber?,
  to: AccountNumber?, amount: Money, occurredAt: Instant`.
  - DEPOSIT: `to` only. WITHDRAWAL: `from` only. TRANSFER: both (enforced in `init`).
  - The **initial deposit of account opening is recorded as a DEPOSIT** so the invariant
    "balance = Σ credits − Σ debits of its transactions" holds from the first moment.
  - The ledger contains only money that actually moved; rejected attempts live only in the
    idempotency store.

### 5.3 Commands (inputs)
Data classes; `init` blocks validate with `require` (invalid → `IllegalArgumentException`):
- `OpenAccount(key, ownerName: String, initialDeposit: Money /*positive*/)`. The owner name (also
  checked by `Account`) is non-blank, at most 140 characters, has no leading or trailing
  whitespace and no control characters; the domain rejects rather than trims.
- `Deposit(key, to: AccountNumber, amount: Money /*positive*/)`
- `Withdraw(key, from: AccountNumber, amount: Money /*positive*/)`
- `Transfer(key, from: AccountNumber, to: AccountNumber, amount: Money /*positive*/)`

*My call:* initial deposit must be positive (the brief says "with an initial deposit").
A configurable minimum opening balance is a follow-up. Transfer with `from == to` is a
business error value (`SameAccountTransfer`), not a construction error, so it is visible in
the result type and tests — *my call*.

### 5.4 Results and errors
```kotlin
sealed interface BankResult<out T> {
    data class Success<T>(val value: T) : BankResult<T>
    data class Failure(val error: BankError) : BankResult<Nothing>
}

sealed interface BankError {
    data class AccountNotFound(val number: AccountNumber) : BankError
    data class InsufficientFunds(val number: AccountNumber, val balance: Money, val requested: Money) : BankError
    data class BalanceLimitExceeded(val number: AccountNumber, val balance: Money, val requested: Money) : BankError
    data class CurrencyMismatch(val expected: Currency, val actual: Currency) : BankError
    data object SameAccountTransfer : BankError
    data class IdempotencyConflict(val key: IdempotencyKey) : BankError
    data class RequestInProgress(val key: IdempotencyKey) : BankError
}
```
`CurrencyMismatch` covers: deposit/withdraw amount currency ≠ account currency; transfer
between accounts of different currencies; transfer amount currency ≠ either account.

## 6. Service API

```kotlin
class BankService(
    unitOfWork: UnitOfWork,
    accountRepository: AccountRepository,
    transactionRepository: TransactionRepository,
    idempotencyStore: IdempotencyStore,
    accountNumberGenerator: AccountNumberGenerator,
    transactionIdGenerator: TransactionIdGenerator,
    clock: Clock,
) {
    fun openAccount(cmd: OpenAccount): BankResult<Account>
    fun deposit(cmd: Deposit): BankResult<Transaction>
    fun withdraw(cmd: Withdraw): BankResult<Transaction>
    fun transfer(cmd: Transfer): BankResult<Transaction>
    fun balanceOf(number: AccountNumber): BankResult<Money>
    fun transactionsOf(number: AccountNumber): BankResult<List<Transaction>>
}
```
- Naming follows banking language: accounts are *opened* (and later *closed*), not
  "created". The README maps the brief's "Account creation" → `openAccount`.
- `transactionsOf` is not in the brief; it is included because the audit trail is only
  useful if it can be read, and tests need it for the balance invariant. Ordered by
  occurrence.
- Replay of `openAccount` returns the `Account` snapshot recorded at creation time, not the
  current balance (documented behaviour of "one answer per key").

## 7. Repositories

```kotlin
interface UnitOfWork {
    /**
     * Runs [work] as one unit: locks acquired by repositories inside it are held until it
     * ends. Our stand-in for @Transactional / TransactionTemplate.execute.
     * In-memory implementation: atomic with respect to business failures (all checks run
     * before the first write, and the only write that can fail, openAccount's insert of a taken
     * number, is the first one and writes nothing); JVM errors during the write phase are fatal.
     * A database implementation gets full rollback from its DB transaction.
     */
    fun <T> execute(work: () -> T): T
}
interface AccountRepository {             // no unlocked read: accounts are read only under a lock
    /** Locks the existing accounts among [numbers] in ascending order, held until the
     *  current unit of work ends. Missing numbers are absent from the result (not locked).
     *  Throws if called outside a unit of work. */
    fun findAllForUpdate(numbers: Collection<AccountNumber>): Map<AccountNumber, Account>
    /** Inserts and locks the account until the unit of work ends (like a MySQL INSERT's row
     *  lock). Claiming the number is atomic: throws, writing nothing, if it exists.
     *  Throws if called outside a unit of work. */
    fun insert(account: Account)
    /** Replaces an account this unit of work has locked (findAllForUpdate or insert).
     *  Throws if it does not exist, is not locked by this unit of work, or outside one. */
    fun update(account: Account)
}
interface TransactionRepository {
    fun append(tx: Transaction)                   // while the accounts it touches are locked
    fun findByAccount(number: AccountNumber): List<Transaction>  // consistent with the balance only after locking the account
}
interface IdempotencyStore {
    fun reserve(key: IdempotencyKey, command: Any): Reservation   // atomic
    fun complete(key: IdempotencyKey, result: BankResult<*>)
    fun release(key: IdempotencyKey)
}
sealed interface Reservation {
    data object Reserved : Reservation
    data class Replay(val result: BankResult<*>) : Reservation
    data object Conflict : Reservation
    data object InProgress : Reservation
}
```
**Why `IdempotencyStore` is separate from `TransactionRepository`** (rather than looking
up a transaction by its idempotency key):
- **Failures are outcomes but not transactions.** We record every business outcome
  (4.6). A rejected withdrawal must be replayable, but it moved no money, so it doesn't
  belong in the ledger. Putting it there would break "the ledger holds only money that
  moved" and the balance = Σ transactions invariant.
- **Not every result is a `Transaction`.** `openAccount` returns an `Account`.
- **Conflict detection needs the full request.** The store keeps the command as a
  fingerprint. A `Transaction` doesn't hold everything (e.g. `ownerName`).
- **"In progress" has to exist before any transaction does.** The atomic reservation
  that blocks concurrent duplicates has no equivalent in an append-only ledger.
- **Different lifecycles.** Idempotency keys expire (typically after about 24h; a follow-up
  here). The ledger is kept for years.

Note: if we recorded only successes, a unique constraint on `Transaction.idempotencyKey`
would be a common, simpler DB pattern. The separate store follows from the
"record every outcome" decision. `Transaction` still carries its `idempotencyKey`
for traceability.

In-memory implementations use `ConcurrentHashMap`. The transaction repository must be safe
for concurrent `append` + `findByAccount` (builder's choice of structure).

**`InMemoryUnitOfWork`** keeps the locks held by the current unit of work in a
thread-local context and releases them all in `finally` (in reverse acquisition order).
A nested `execute` on the same thread joins the outer unit of work (like Spring's default
`REQUIRED` propagation). **`InMemoryAccountRepository`** owns the per-account
`ReentrantLock` registry (`ConcurrentHashMap<AccountNumber, ReentrantLock>`,
`computeIfAbsent`) and receives the `InMemoryUnitOfWork` in its constructor so it can
register acquired locks with the current context. A lock already held by the current
thread is not acquired twice.

Known assumption, stated in the README: the repository and the unit of work are connected
through thread-local state, so a unit of work must run on one thread (no coroutines/async
hand-off inside it). Spring's transaction management has the same constraint.

**How MySQL would slot in** (not built, described in the README):
`DatabaseUnitOfWork` = `@Transactional`/`TransactionTemplate`;
`findAllForUpdate` = `SELECT … WHERE number IN (…) ORDER BY number FOR UPDATE`; reads in
`balanceOf` could use InnoDB's consistent snapshot read instead of locking; MySQL detects
deadlocks (error 1213) and aborts one transaction, so a DB version needs a retry.
Repositories join the current DB transaction via the thread-bound connection.

Generators: `AccountNumberGenerator` (default: `AtomicLong` sequence starting at 1 +
Luhn digit), `TransactionIdGenerator` (default: random UUID). Tests may inject fixed ones.

## 8. Algorithms

### 8.1 Idempotency wrapper (all money-moving operations, including `openAccount`)
1. `reserve(key, cmd)` atomically, as a single `ConcurrentHashMap.compute(key) { … }`.
   No explicit lock: the map makes `compute` atomic per key. Keep the lambda tiny (decide
   only). The money operation runs outside the map.
   - absent → store `InProgress(cmd)`, return `Reserved`
   - `Completed(cmd, result)` with equal `cmd` → `Replay(result)` → return `result`
   - `Completed`/`InProgress` with a different `cmd` → return `Failure(IdempotencyConflict)`
   - `InProgress` with equal `cmd` → return `Failure(RequestInProgress)` (4.6: reject,
     don't wait)
2. Inside `unitOfWork.execute { … }`: run the operation, producing a `BankResult`, then
   `complete(key, result)`, which stores `Completed(cmd, result)` for success **and**
   business failure. Completing inside the unit of work means a DB version commits the
   money movement and its recorded answer together.
3. If anything throws: `release(key)` in a `catch`, then rethrow.

Command equality is data-class `equals` (the command *is* the fingerprint). Keys are global
across operation types: the same key reused for a different operation is a conflict.

### 8.2 Locking
- Every operation that reads-then-writes, and every read that must be consistent, runs in
  `unitOfWork.execute { … }` and loads its accounts with
  `accountRepository.findAllForUpdate(numbers)`.
- **Lock ordering lives in the repository:** `findAllForUpdate` sorts by `AccountNumber`
  before acquiring, so the deadlock-avoidance rule is in one place, not at every call site.
  Acquisition is blocking `lock()`; ordering guarantees no deadlock.
- **`insert` also locks**, outside the sorted path: it locks the new account's number before
  claiming it. That is safe because it is the only lock `openAccount` takes.
- **Locks are released only by the unit of work** (end of `execute`, `finally`, reverse
  order). No `unlock` exists on any repository.
- **Missing accounts are never locked:** `findAllForUpdate` checks existence before
  creating a lock entry, so garbage account numbers don't grow the lock registry. The
  service turns a missing entry into `AccountNotFound`. Safe because accounts are never
  deleted in this scope.
- `balanceOf` and `transactionsOf` also run in a unit of work and lock that one account via
  `findAllForUpdate(listOf(number))`. A reader therefore never sees an account's balance out
  of step with its own transaction history. (MySQL would use a consistent snapshot read
  instead of a lock; in-memory storage has no snapshot mechanism.) *My call.*
- No cross-account consistent snapshot: during a transfer, a reader of A and then B may
  observe A debited before B is credited. No operation in the API sums across accounts, so
  this is accepted and documented in the README; a consistent multi-account view
  (e.g. statement-at-time or a DB snapshot) is a pair-session topic. *My call.*

### 8.3 Validate, then plan, then apply (inside the unit of work)
Every operation has three visible phases:
1. **Load:** `findAllForUpdate(...)` → `AccountNotFound` for any missing account
   (`openAccount` loads nothing: the account is new).
2. **Validate and plan (no side effects):** `SameAccountTransfer` → `CurrencyMismatch` →
   `InsufficientFunds` → `BalanceLimitExceeded` (the receiving balance would pass `Long.MAX_VALUE`
   minor units; a value, not an exception, because the caller can react to it); then compute
   everything fallible: transaction ID, clock read, the new `Account` snapshots and the `Transaction`.
3. **Apply:** a short block containing **only** repository writes (`update` account(s),
   `append` the transaction; for `openAccount`, `insert` then `append`), then `complete` the
   idempotency record. The only write that can fail is `openAccount`'s `insert` of a taken
   number; it is the first write and writes nothing when it fails (8.4).

No rollback code is written (4.9). The conditions that make this an honest decision:
1. **The rule is visible in code:** phase 3 contains nothing but writes, so a reader can
   check at a glance that nothing fallible follows the first write.
2. **The assumption is made enforceable:** a library can't set its host's JVM flags, so
   the README tells anyone embedding it to run with `-XX:+ExitOnOutOfMemoryError`.
3. **The contract is written down** in the `UnitOfWork` KDoc (section 7): atomic with
   respect to business failures; JVM errors in the write phase are fatal.
4. **The interview answer is ready:** "In memory, only JVM errors can happen among the
   writes, and we treat them as fatal. With MySQL, `@Transactional` rolls it back. That's
   why `UnitOfWork` is the seam."

Consequences:
- An exception releasing the idempotency key (8.1 step 3) is safe, because any exception
  short of a fatal JVM error happens before the first write.
- The "exception releases the key" test injects the failure **before any write** (e.g. a
  throwing `TransactionIdGenerator`), not inside a repository.

### 8.4 Account opening
Inside a unit of work: generate number → build `Account` (balance = initial deposit) and the
DEPOSIT `Transaction` → **`insert` the account, then append the transaction** → `complete`.
`insert` works like a MySQL INSERT: it claims the number atomically and keeps the new account
locked until the unit of work ends. So it is the only write that can fail (a number already
taken), and it fails before anything is written; and since readers always lock
(`findAllForUpdate`), a reader that finds the new account waits until the opening transaction is
there.

## 9. Development process: TDD

The implementation is built with red → green → refactor, one behaviour at a time.

### 9.1 Rules
1. **Red:** write one failing test for the next smallest behaviour. Run it and confirm it
   fails *for the expected reason* (an assertion failure or a missing symbol, not a typo or
   a broken build elsewhere).
2. **Green:** write the minimum production code to make it pass. Run the whole suite.
3. **Refactor:** clean up the test and production code while the suite stays green.
4. No production code without a failing test that demands it. The exceptions are build
   configuration, the Gradle wrapper, and the README.
5. Tests describe behaviour in domain language (e.g.
   `` `withdrawal larger than balance returns InsufficientFunds and changes nothing` ``),
   and assert on results and observable state, not on internal calls.

### 9.2 Commits
- One commit per completed red → green → refactor cycle (test and code together), so
  every commit compiles and passes. The commit message names the behaviour added.
- The git log should read as the order in which behaviours were added, so a reviewer can
  see the design emerge test by test.

### 9.3 Build order (inside-out)
Each step is several TDD cycles:
1. **Gradle skeleton** with one trivial passing test, which proves the toolchain works.
2. **`Money`**: construction invariants → parsing → arithmetic → overflow → currency
   mismatch → formatting.
3. **`AccountNumber`**: format and Luhn validation, then the sequential generator.
4. **Commands and `Transaction`**: construction invariants.
5. **In-memory repositories and unit of work, without locking:** insert/find/update rules,
   append/findByAccount, `findAllForUpdate` returning existing accounts only and throwing
   outside `execute`, nested `execute` joining the outer one. No test demands locking yet,
   so nothing locks yet.
6. **`BankService`**, one operation at a time: `openAccount` → `balanceOf` → `deposit` →
   `withdraw` → `transfer` → `transactionsOf`. The happy path first, then each `BankError`
   that operation can return. It already uses `unitOfWork.execute` and
   `findAllForUpdate`, so step 8 adds locking without touching the service.
7. **Idempotency**: replay, failure replay, conflict, release on exception, in-progress.
8. **Concurrency**: real locking, driven by tests (see 9.4).
9. **Scenario tests and README.** Scenario tests exercise behaviour that already exists, so
   they are expected to pass on first run; if one fails, it has found a bug, which gets a
   fix in the same commit.

### 9.4 TDD for concurrency (an honest caveat)
Race conditions don't fail deterministically, so the "red" step is done carefully:
1. **Lost updates / overdraft.** Write the concurrent-withdrawal and random-transfer tests
   **before** any locking exists. Maximise contention: many threads released together by a
   `CountDownLatch`, repeated for many iterations. Run them and record whether they
   actually go red (overdraft, lost update, broken total). Then make `findAllForUpdate`
   acquire per-account locks (in the order given, *unsorted* for now) that the unit of work
   releases → green. If the red doesn't reproduce reliably, don't fake it: note that in
   the commit message and keep the test as a regression guard.
2. **Deadlock.** With unsorted locking in place, write the opposing-transfers test
   (A→B and B→A from many threads, with a timeout). Expect red via timeout. Then sort
   inside `findAllForUpdate` → green. This is a real, reproducible red → green and a good
   story for the interview.
3. **Lock lifecycle.** Locks are released after `execute` returns *and* after it throws;
   a missing account creates no lock entry; a lock already held isn't acquired twice.

## 10. Test coverage

Deterministic: fixed `Clock`, injected generators. No `Thread.sleep`; use
`CountDownLatch`/`ExecutorService` and timeouts.

- **`Money`**: `Money.of` (exact values, trailing zeros accepted, too many significant
  decimals rejected, negative and out-of-range rejected, JPY/KWD), overflow throws,
  currency mismatch throws, negative construction throws, formatting.
- **`AccountNumber`**: Luhn validation, generator produces valid unique numbers.
- **Unit of work and locking**: `findAllForUpdate` outside `execute` throws; nested
  `execute` joins the outer one; locks released on normal return and on exception;
  missing accounts not locked and not returned.
- **Each operation**: happy path (result + balance + transaction recorded); every
  `BankError` it can return; invalid command construction throws.
- **Idempotency**: replay returns identical result and moves money once; replay of a
  *failure* returns the same failure even after funds arrive (the "ghost success" case);
  same key + different command → `IdempotencyConflict`; exception before any write
  (throwing ID generator) → key released, nothing changed, retry succeeds once;
  same key + same command while the first is still running → `RequestInProgress`
  (made deterministic by blocking the first request on a latch, e.g. via a test
  `TransactionIdGenerator` that waits).
- **Concurrency**:
  - N threads withdraw from one account at once → successes × amount ≤ starting balance,
    balance never negative.
  - Opposing transfers A→B and B→A in many threads → completes within timeout (no
    deadlock), total conserved.
  - Random transfers among M accounts from many threads → Σ balances unchanged.
  - Same idempotency key submitted concurrently → money moves at most once.
- **Invariant check helper**: for every account, balance = Σ credits − Σ debits from
  `transactionsOf`. Run after every concurrency test.

## 11. Scenario tests (the demo)

`BankScenarioTest` is the file shown to the pair-programming engineers. It wires the
in-memory implementations exactly as a real caller would and tells end-to-end stories, one
test per story, written to be read top to bottom (named steps, domain wording, one
assertion block per step):
1. **Everyday banking:** open two accounts → deposit → withdraw → overdraft attempt is
   rejected with `InsufficientFunds` and changes nothing → transfer → final balances and
   both transaction histories.
2. **A client retry after a lost response:** the same request sent twice moves money once
   and returns the same answer.
3. **No ghost success:** a rejected withdrawal, retried with the same key after funds
   arrive, is still rejected; a new key succeeds.
4. **Many clients at once:** concurrent transfers in both directions finish without
   deadlock, no balance goes negative, and the total is conserved.

## 12. Deliverables beyond code

- `README.md`:
  - how to run the tests, pointing to `BankScenarioTest` as the place to start reading;
    the brief's "Account creation" → `openAccount`
  - the design decisions above in short form
  - stated assumptions and limits: no durability; JVM errors in the write phase are fatal
    (embedders should set `-XX:+ExitOnOutOfMemoryError`); a unit of work runs on one thread
    (thread-local context); no cross-account consistent snapshot; in-process locks protect
    a single JVM only
  - "how MySQL would slot in" (section 7)
  - "what I'd do next": FX, MySQL-backed repositories and unit of work, key expiry,
    account closure, per-operation error types, double-entry ledger, waiting instead of
    rejecting concurrent duplicates

## 13. Left to the builder

- Exact package names, file split, Kotlin/Gradle/JUnit versions (latest stable supporting
  JDK 25 toolchain).
- Internal structure of the in-memory transaction repository.
- Helper functions for chaining `BankResult` (e.g. `map`, `flatMap`) — add only if used.
- Wording of `toString` output and scenario-test step names.
