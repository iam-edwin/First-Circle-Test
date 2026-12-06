# Banking Service Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Kotlin library that opens accounts, deposits, withdraws, transfers and reports balances in memory. It stays correct under concurrent use and client retries, and it is built test-first.

**Architecture:** Immutable domain values (`Money`, `AccountNumber`, `Account`, `Transaction`, commands) sit under a `BankService`. The service returns `BankResult` values for business outcomes. Storage is behind repository interfaces plus a `UnitOfWork` (a stand-in for `@Transactional`). In-memory implementations take per-account locks in `findAllForUpdate`, in sorted order, and the unit of work releases them. An `IdempotencyStore` gives every key exactly one recorded answer.

**Tech Stack:** Kotlin 2.4.21 (JVM), Gradle Kotlin DSL + wrapper, JDK 25 toolchain (foojay auto-provisioning), JUnit 5 via `kotlin("test")`.

**Spec:** `docs/superpowers/specs/2026-12-06-banking-service-design.md`. Read it first: section numbers below (§) refer to it.

## Global Constraints

- JDK 25 toolchain: `kotlin { jvmToolchain(25) }`. The machine only has JDK 27, so use the foojay resolver to provision 25.
- No runtime dependencies. Test dependency: `kotlin("test")` (JUnit 5 platform) only.
- No `Double`/`Float` for money anywhere. No raw `Long` money parameters: always `Money`.
- Business outcomes are `BankResult` values. Invalid construction and programmer errors throw (`require` → `IllegalArgumentException`, `check` → `IllegalStateException`).
- Single-field identifiers are `@JvmInline value class`.
- Package root `bank`: `bank.domain`, `bank.service`, `bank.repository`, `bank.repository.inmemory`. No `Main.kt`.
- TDD per §9: red (confirm it fails for the expected reason), green (minimum code, full suite), refactor.
- **Commit after every Step** (each `- [ ] **Step N.M**` below), test and code together. Every commit passes `./gradlew test`.
- **Commit directly on `main`.** No feature branches. **Never push.** Stage only the files the step touched (`git add <paths>`, never `git add -A`).
- Tests are deterministic: fixed `Clock`, injected generators, latches instead of `Thread.sleep`.
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- No `main`/`application` plugin. Usage is demonstrated by `BankScenarioTest` (§11).

## Review Focus

1. **Amounts with more decimals than the currency allows, or out of range** (`BigDecimal("23.456")` for SGD, `-0.01`, a value beyond `Long` minor units): `Money.of` must reject them with `IllegalArgumentException`, never round them. `23.450` and `1E+3` are exact values and are accepted. Pinned in Task 2, Step 2.2.
2. **A deposit that would overflow the balance**: it must throw `ArithmeticException` and leave the balance and history untouched. Pinned in Task 7, Step 7.1.
3. **Withdrawing exactly the full balance**: this must succeed and leave a zero balance. It's an off-by-one risk in the funds check. Pinned in Task 7, Step 7.2.
4. **A transfer to a non-existent account**: it must return `AccountNotFound` while the source balance stays unchanged. Pinned in Task 8, Step 8.2.
5. **Reusing one idempotency key for a different operation type** (a deposit's key, then a withdrawal with the same key): this must return `IdempotencyConflict`, not replay the deposit. Pinned in Task 9, Step 9.2.

---

## File Structure

```
settings.gradle.kts, build.gradle.kts, gradlew, gradlew.bat, gradle/wrapper/*, .gitignore
src/main/kotlin/bank/
  domain/Money.kt                           Money value type (Task 2)
  domain/AccountNumber.kt                   AccountNumber + Luhn (Task 3)
  domain/Identifiers.kt                     TransactionId, IdempotencyKey (Task 4)
  domain/Account.kt                         Account snapshot (Task 4)
  domain/Transaction.kt                     Transaction, TransactionType (Task 4)
  domain/Commands.kt                        BankCommand + 4 commands (Task 4)
  domain/BankResult.kt                      BankResult, BankError (Task 4)
  service/Generators.kt                     AccountNumberGenerator, TransactionIdGenerator + defaults (Task 3, 4)
  service/BankService.kt                    operations + idempotency wrapper (Tasks 6–9)
  repository/UnitOfWork.kt                  interface + KDoc contract (Task 5)
  repository/AccountRepository.kt           (Task 5)
  repository/TransactionRepository.kt       (Task 5)
  repository/IdempotencyStore.kt            interface + Reservation (Task 5)
  repository/inmemory/InMemoryUnitOfWork.kt (Task 5, locks in Task 10)
  repository/inmemory/InMemoryAccountRepository.kt (Task 5, locks in Task 10)
  repository/inmemory/InMemoryTransactionRepository.kt (Task 5)
  repository/inmemory/InMemoryIdempotencyStore.kt (Task 5)
src/test/kotlin/bank/
  ToolchainTest.kt                          (Task 1)
  domain/MoneyTest.kt, AccountNumberTest.kt, DomainTypesTest.kt
  repository/inmemory/InMemoryAccountRepositoryTest.kt, InMemoryUnitOfWorkTest.kt,
                      InMemoryTransactionRepositoryTest.kt, InMemoryIdempotencyStoreTest.kt
  service/TestBank.kt                       shared fixture + helpers (Task 6)
  service/OpenAccountTest.kt, DepositWithdrawTest.kt, TransferTest.kt, IdempotencyTest.kt
  service/ConcurrencyTest.kt                (Task 10)
  BankScenarioTest.kt                       the demo for the pair session (Task 11)
README.md                                   (Task 11)
```

Run one test class: `./gradlew test --tests 'bank.domain.MoneyTest'`. Run everything: `./gradlew test`.

---

### Task 1: Gradle skeleton on a JDK 25 toolchain

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `.gitignore`, the Gradle wrapper files
- Test: `src/test/kotlin/bank/ToolchainTest.kt`

**Interfaces:**
- Produces: a build in which `./gradlew test` runs JUnit 5 tests on JDK 25.

- [ ] **Step 1.1: Commit the approved docs.** Stage `docs/superpowers/specs/2026-12-06-banking-service-design.md` and `docs/superpowers/plans/2026-12-06-banking-service.md`. Commit message: `docs: approved design and implementation plan`.

- [ ] **Step 1.2: Gradle skeleton on a JDK 25 toolchain.** Commit message: `build: Gradle skeleton on JDK 25 toolchain`.
  - **Wrapper:** run `brew install gradle`, then `gradle wrapper` in the repo root. If Gradle can't run on JDK 27, run `brew install openjdk@25` and re-run with `JAVA_HOME=$(brew --prefix openjdk@25)/libexec/openjdk.jdk/Contents/Home`. Never commit a machine-specific `org.gradle.java.home`.
  - `settings.gradle.kts`: `plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }` and `rootProject.name = "banking-service"`.
  - `build.gradle.kts`:
    - plugin `kotlin("jvm") version "2.4.21"`
    - `mavenCentral()`
    - `testImplementation(kotlin("test"))`
    - `kotlin { jvmToolchain(25) }`
    - `tasks.test { useJUnitPlatform() }`
  - `.gitignore`: `.gradle/`, `build/`, `.kotlin/`, `.idea/`, `*.iml`.
  - If a plugin version doesn't resolve, use the newest stable one that does, and note it in the commit message.
  - Test, `src/test/kotlin/bank/ToolchainTest.kt`:

    ```kotlin
    class ToolchainTest {
        @Test fun `tests run on JDK 25`() = assertEquals(25, Runtime.version().feature())
    }
    ```

  - Run `./gradlew test`. Expected: `BUILD SUCCESSFUL`, 1 test passed. The first run downloads JDK 25. There's no red step here because this is build configuration (§9.1 rule 4).
  - Stage the wrapper files, both build files, `.gitignore` and the test, then commit.

---

### Task 2: `Money`

**Files:**
- Create: `src/main/kotlin/bank/domain/Money.kt`
- Test: `src/test/kotlin/bank/domain/MoneyTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class Money(val amountInMinorUnits: Long, val currency: Currency) : Comparable<Money> {
      val isPositive: Boolean
      operator fun plus(other: Money): Money
      operator fun minus(other: Money): Money
      override fun compareTo(other: Money): Int
      override fun toString(): String          // "SGD 23.45"
      companion object {
          fun of(amount: BigDecimal, currency: Currency): Money
          fun zero(currency: Currency): Money
      }
  }
  ```

Each step: write the tests → run the class (expect FAIL: unresolved reference or assertion) → implement → run `./gradlew test` (PASS) → commit.

- [ ] **Step 2.1: construction invariants.** Commit message: `feat: Money rejects negative amounts and currencies without minor units`.

```kotlin
val SGD = Currency.getInstance("SGD")
@Test fun `negative amount is rejected`() { assertFailsWith<IllegalArgumentException> { Money(-1, SGD) } }
@Test fun `zero is allowed but not positive`() { assertFalse(Money(0, SGD).isPositive); assertTrue(Money(1, SGD).isPositive) }
@Test fun `currency without minor units is rejected`() { assertFailsWith<IllegalArgumentException> { Money(1, Currency.getInstance("XAU")) } }
```

  Implement with `require(amountInMinorUnits >= 0)` and `require(currency.defaultFractionDigits >= 0)` in `init`.

- [ ] **Step 2.2: `Money.of(BigDecimal, Currency)`.** Commit message: `feat: Money.of converts exact BigDecimal amounts`.

```kotlin
val JPY = Currency.getInstance("JPY"); val KWD = Currency.getInstance("KWD")
@Test fun `converts SGD`() = assertEquals(Money(2345, SGD), Money.of(BigDecimal("23.45"), SGD))
@Test fun `fewer decimals are padded`() = assertEquals(Money(2340, SGD), Money.of(BigDecimal("23.4"), SGD))
@Test fun `trailing zeros are exact and accepted`() = assertEquals(Money(2345, SGD), Money.of(BigDecimal("23.450"), SGD))
@Test fun `scientific notation is just a value`() = assertEquals(Money(100000, SGD), Money.of(BigDecimal("1E+3"), SGD))
@Test fun `JPY has no decimals`() = assertEquals(Money(1500, JPY), Money.of(BigDecimal("1500"), JPY))
@Test fun `KWD has three decimals`() = assertEquals(Money(1234, KWD), Money.of(BigDecimal("1.234"), KWD))
@Test fun `amounts needing rounding are rejected, not rounded`() {          // Review Focus 1
    assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("23.456"), SGD) }
    assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("100.5"), JPY) }
}
@Test fun `negative and out-of-range amounts are rejected`() {              // Review Focus 1
    assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("-0.01"), SGD) }
    assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("99999999999999999999"), SGD) }
}
@Test fun `zero`() = assertEquals(Money(0, SGD), Money.zero(SGD))
```

  Convert with `amount.setScale(currency.defaultFractionDigits, RoundingMode.UNNECESSARY).unscaledValue().longValueExact()`. Turn the `ArithmeticException` (rounding needed, or out of `Long` range) into `IllegalArgumentException`. The constructor rejects negative values.

- [ ] **Step 2.3: arithmetic and comparison.** Commit message: `feat: Money arithmetic is currency-safe and overflow-checked`.

```kotlin
val USD = Currency.getInstance("USD")
@Test fun `adds and subtracts`() { assertEquals(Money(300, SGD), Money(100, SGD) + Money(200, SGD)); assertEquals(Money(50, SGD), Money(100, SGD) - Money(50, SGD)) }
@Test fun `mixing currencies throws`() { assertFailsWith<IllegalArgumentException> { Money(1, SGD) + Money(1, USD) } }
@Test fun `overflow throws ArithmeticException`() { assertFailsWith<ArithmeticException> { Money(Long.MAX_VALUE, SGD) + Money(1, SGD) } }
@Test fun `negative result throws`() { assertFailsWith<IllegalArgumentException> { Money(1, SGD) - Money(2, SGD) } }
@Test fun `compares same currency`() { assertTrue(Money(1, SGD) < Money(2, SGD)); assertFailsWith<IllegalArgumentException> { Money(1, SGD).compareTo(Money(1, USD)) } }
```

  Use `Math.addExact` and `Math.subtractExact`.

- [ ] **Step 2.4: formatting.** Commit message: `feat: Money formats as currency code and decimal amount`.

```kotlin
@Test fun `formats`() {
    assertEquals("SGD 23.45", Money(2345, SGD).toString())
    assertEquals("SGD 0.05", Money(5, SGD).toString())
    assertEquals("JPY 1500", Money(1500, JPY).toString())
    assertEquals("KWD 1.234", Money(1234, KWD).toString())
}
```

  Use `BigDecimal.valueOf(amountInMinorUnits, digits).toPlainString()`.

---

### Task 3: `AccountNumber` and its generator

**Files:**
- Create: `src/main/kotlin/bank/domain/AccountNumber.kt`, `src/main/kotlin/bank/service/Generators.kt`
- Test: `src/test/kotlin/bank/domain/AccountNumberTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  @JvmInline value class AccountNumber(val value: String) : Comparable<AccountNumber> {
      override fun compareTo(other: AccountNumber): Int     // by value
      override fun toString(): String                       // value
      companion object { fun fromSequence(sequence: Long): AccountNumber }   // 1..999_999_999
  }
  fun interface AccountNumberGenerator { fun next(): AccountNumber }          // bank.service
  class SequentialAccountNumberGenerator(start: Long = 1) : AccountNumberGenerator
  ```

- [ ] **Step 3.1: format and Luhn validation.** Commit message: `feat: AccountNumber validates 10 digits with Luhn check digit`.

```kotlin
@Test fun `valid Luhn number is accepted`() { AccountNumber("1234567897"); AccountNumber("0000000018") }
@Test fun `wrong check digit is rejected`() { assertFailsWith<IllegalArgumentException> { AccountNumber("1234567890") } }
@Test fun `wrong length or non-digits are rejected`() {
    listOf("", "123456789", "12345678970", "12345678a7").forEach { assertFailsWith<IllegalArgumentException>(it) { AccountNumber(it) } }
}
@Test fun `fromSequence pads and appends check digit`() {
    assertEquals(AccountNumber("0000000018"), AccountNumber.fromSequence(1))
    assertEquals(AccountNumber("1234567897"), AccountNumber.fromSequence(123_456_789))
}
@Test fun `fromSequence rejects out of range`() { listOf(0L, 1_000_000_000L).forEach { assertFailsWith<IllegalArgumentException> { AccountNumber.fromSequence(it) } } }
@Test fun `orders by value`() = assertTrue(AccountNumber.fromSequence(1) < AccountNumber.fromSequence(2))
```

  Luhn check digit for a 9-digit payload: walk the digits from the right. Double the 1st, 3rd, 5th… (subtract 9 if the result is over 9), sum everything, and the check digit is `(10 - sum % 10) % 10`. Keep it as a private helper in `AccountNumber.kt`.

- [ ] **Step 3.2: the sequential generator.** Commit message: `feat: sequential account number generator`.

```kotlin
@Test fun `generates consecutive valid numbers`() {
    val gen = SequentialAccountNumberGenerator()
    assertEquals(listOf(AccountNumber.fromSequence(1), AccountNumber.fromSequence(2)), listOf(gen.next(), gen.next()))
}
@Test fun `is unique across threads`() {
    val gen = SequentialAccountNumberGenerator()
    val pool = Executors.newFixedThreadPool(8)
    val numbers = (1..1000).map { pool.submit(Callable { gen.next() }) }.map { it.get() }
    pool.shutdown()
    assertEquals(1000, numbers.toSet().size)
}
```

  Back it with an `AtomicLong`.

---

### Task 4: Identifiers, `Account`, `Transaction`, commands and results

**Files:**
- Create: `domain/Identifiers.kt`, `domain/Account.kt`, `domain/Transaction.kt`, `domain/Commands.kt`, `domain/BankResult.kt` (all under `src/main/kotlin/bank/`). Modify: `service/Generators.kt`
- Test: `src/test/kotlin/bank/domain/DomainTypesTest.kt`

**Interfaces:**
- Consumes: `Money`, `AccountNumber`.
- Produces:
  ```kotlin
  @JvmInline value class TransactionId(val value: UUID)
  @JvmInline value class IdempotencyKey(val value: String)              // non-blank, length <= 255
  data class Account(val number: AccountNumber, val ownerName: String, val balance: Money, val openedAt: Instant) {
      val currency: Currency                                              // = balance.currency
  }
  enum class TransactionType { DEPOSIT, WITHDRAWAL, TRANSFER }
  data class Transaction(val id: TransactionId, val idempotencyKey: IdempotencyKey, val type: TransactionType,
                         val from: AccountNumber?, val to: AccountNumber?, val amount: Money, val occurredAt: Instant)
  sealed interface BankCommand { val key: IdempotencyKey }
  data class OpenAccount(override val key: IdempotencyKey, val ownerName: String, val initialDeposit: Money) : BankCommand
  data class Deposit(override val key: IdempotencyKey, val to: AccountNumber, val amount: Money) : BankCommand
  data class Withdraw(override val key: IdempotencyKey, val from: AccountNumber, val amount: Money) : BankCommand
  data class Transfer(override val key: IdempotencyKey, val from: AccountNumber, val to: AccountNumber, val amount: Money) : BankCommand
  sealed interface BankResult<out T> { data class Success<T>(val value: T); data class Failure(val error: BankError) }   // exactly as §5.4
  sealed interface BankError { AccountNotFound(number), InsufficientFunds(number, balance, requested),
                               CurrencyMismatch(expected, actual), SameAccountTransfer, IdempotencyConflict(key), RequestInProgress(key) }  // exactly as §5.4
  fun interface TransactionIdGenerator { fun next(): TransactionId }     // bank.service
  class RandomTransactionIdGenerator : TransactionIdGenerator
  ```
  `BankCommand` refines §7's `command: Any`, so the idempotency store only accepts commands.

- [ ] **Step 4.1: identifiers and `Account`.** Commit message: `feat: identifiers and Account snapshot`.

```kotlin
@Test fun `idempotency key must be non-blank and at most 255 chars`() {
    assertFailsWith<IllegalArgumentException> { IdempotencyKey("  ") }
    assertFailsWith<IllegalArgumentException> { IdempotencyKey("k".repeat(256)) }
    IdempotencyKey("k".repeat(255))
}
@Test fun `account currency comes from its balance`() = assertEquals(SGD, Account(AccountNumber.fromSequence(1), "Ann", Money(0, SGD), T0).currency)
@Test fun `account owner name must be non-blank`() { assertFailsWith<IllegalArgumentException> { Account(AccountNumber.fromSequence(1), " ", Money(0, SGD), T0) } }
```

  `T0 = Instant.parse("2026-01-01T00:00:00Z")`.

- [ ] **Step 4.2: `Transaction` shape rules.** Commit message: `feat: Transaction enforces from/to shape per type`.

```kotlin
@Test fun `deposit has only to, withdrawal only from, transfer both and distinct`() {
    tx(DEPOSIT, from = null, to = A); tx(WITHDRAWAL, from = A, to = null); tx(TRANSFER, from = A, to = B)
    assertFailsWith<IllegalArgumentException> { tx(DEPOSIT, from = A, to = A) }
    assertFailsWith<IllegalArgumentException> { tx(WITHDRAWAL, from = null, to = A) }
    assertFailsWith<IllegalArgumentException> { tx(TRANSFER, from = A, to = null) }
    assertFailsWith<IllegalArgumentException> { tx(TRANSFER, from = A, to = A) }
}
@Test fun `transaction amount must be positive`() { assertFailsWith<IllegalArgumentException> { tx(DEPOSIT, null, A, amount = Money(0, SGD)) } }
```

  `tx(...)` is a local helper with fixed id, key and `T0`. `A`/`B` = `fromSequence(1)` and `fromSequence(2)`.

- [ ] **Step 4.3: commands, results and the transaction ID generator.** Commit message: `feat: commands validate inputs; BankResult and BankError`.

```kotlin
@Test fun `commands require positive amounts`() {
    val zero = Money(0, SGD)
    assertFailsWith<IllegalArgumentException> { OpenAccount(K, "Ann", zero) }
    assertFailsWith<IllegalArgumentException> { Deposit(K, A, zero) }
    assertFailsWith<IllegalArgumentException> { Withdraw(K, A, zero) }
    assertFailsWith<IllegalArgumentException> { Transfer(K, A, B, zero) }
}
@Test fun `open account requires a non-blank owner`() { assertFailsWith<IllegalArgumentException> { OpenAccount(K, "   ", Money(100, SGD)) } }
@Test fun `transfer to same account is constructible (rejected later as a business error)`() { Transfer(K, A, A, Money(1, SGD)) }
@Test fun `commands with equal fields are equal (they are the idempotency fingerprint)`() = assertEquals(Deposit(K, A, Money(1, SGD)), Deposit(K, A, Money(1, SGD)))
@Test fun `random transaction ids are distinct`() { val g = RandomTransactionIdGenerator(); assertNotEquals(g.next(), g.next()) }
```

---

### Task 5: Repository interfaces and in-memory implementations (no locking yet)

**Files:**
- Create: `repository/UnitOfWork.kt`, `repository/AccountRepository.kt`, `repository/TransactionRepository.kt`, `repository/IdempotencyStore.kt`, and `repository/inmemory/InMemory{UnitOfWork,AccountRepository,TransactionRepository,IdempotencyStore}.kt`
- Test: `src/test/kotlin/bank/repository/inmemory/*Test.kt` (four classes)

**Interfaces:**
- Consumes: the domain types from Tasks 2–4.
- Produces: the interfaces in §7, copied verbatim, including the `UnitOfWork` KDoc contract and the `findAllForUpdate` KDoc. One change: `IdempotencyStore.reserve(key: IdempotencyKey, command: BankCommand): Reservation`. Also:
  ```kotlin
  class InMemoryUnitOfWork : UnitOfWork { internal val isActive: Boolean }    // thread-local context
  class InMemoryAccountRepository(private val unitOfWork: InMemoryUnitOfWork) : AccountRepository
  class InMemoryTransactionRepository : TransactionRepository
  class InMemoryIdempotencyStore : IdempotencyStore
  ```

- [ ] **Step 5.1: `InMemoryUnitOfWork`.** Commit message: `feat: in-memory unit of work with thread-local context`.

```kotlin
@Test fun `returns the work's result and is active only inside`() {
    val uow = InMemoryUnitOfWork()
    assertFalse(uow.isActive)
    assertEquals(42, uow.execute { assertTrue(uow.isActive); 42 })
    assertFalse(uow.isActive)
}
@Test fun `nested execute joins the outer unit of work`() {
    val uow = InMemoryUnitOfWork()
    uow.execute { uow.execute { }; assertTrue(uow.isActive) }
    assertFalse(uow.isActive)
}
@Test fun `exception propagates and context is cleared`() {
    val uow = InMemoryUnitOfWork()
    assertFailsWith<IllegalStateException> { uow.execute { error("boom") } }
    assertFalse(uow.isActive)
}
```

  The context is a `ThreadLocal<Context?>`, where `Context` holds a `MutableList<ReentrantLock>` that stays empty until Task 10. An outer `execute` creates it and clears it in `finally`. A nested `execute` just runs `work()`.

- [ ] **Step 5.2: `InMemoryAccountRepository`.** Commit message: `feat: in-memory account repository`.

```kotlin
@Test fun `insert then find`() { repo.insert(acc(A)); assertEquals(acc(A), repo.find(A)) }
@Test fun `find unknown returns null`() = assertNull(repo.find(A))
@Test fun `duplicate insert throws`() { repo.insert(acc(A)); assertFailsWith<IllegalStateException> { repo.insert(acc(A)) } }
@Test fun `update replaces snapshot`() { repo.insert(acc(A)); repo.update(acc(A, Money(5, SGD))); assertEquals(Money(5, SGD), repo.find(A)!!.balance) }
@Test fun `update unknown throws`() { assertFailsWith<IllegalStateException> { repo.update(acc(A)) } }
@Test fun `findAllForUpdate outside a unit of work throws`() { assertFailsWith<IllegalStateException> { repo.findAllForUpdate(listOf(A)) } }
@Test fun `findAllForUpdate returns only existing accounts`() {
    repo.insert(acc(A))
    assertEquals(mapOf(A to acc(A)), uow.execute { repo.findAllForUpdate(listOf(A, B)) })
}
```

  Store accounts in a `ConcurrentHashMap<AccountNumber, Account>`. Use `check` for the duplicate and unknown cases, and `check(unitOfWork.isActive)` in `findAllForUpdate`.

- [ ] **Step 5.3: `InMemoryTransactionRepository`.** Commit message: `feat: in-memory transaction repository indexed by account`.

```kotlin
@Test fun `transfer appears in both histories`() { repo.append(transfer(A, B)); assertEquals(1, repo.findByAccount(A).size); assertEquals(1, repo.findByAccount(B).size) }
@Test fun `history is in append order`() { val t1 = deposit(A); val t2 = withdrawal(A); repo.append(t1); repo.append(t2); assertEquals(listOf(t1, t2), repo.findByAccount(A)) }
@Test fun `unknown account has empty history`() = assertEquals(emptyList(), repo.findByAccount(A))
```

  Use `ConcurrentHashMap<AccountNumber, CopyOnWriteArrayList<Transaction>>`, indexing each transaction under its `from` and `to`. `findByAccount` returns `toList()`.

- [ ] **Step 5.4: `InMemoryIdempotencyStore`.** Commit message: `feat: in-memory idempotency store with atomic reservation`.

```kotlin
val cmd = Deposit(K, A, Money(100, SGD)); val other = Deposit(K, A, Money(200, SGD)); val ok = BankResult.Success("done")
@Test fun `first reservation is Reserved`() = assertEquals(Reservation.Reserved, store.reserve(K, cmd))
@Test fun `same command while in progress is InProgress`() { store.reserve(K, cmd); assertEquals(Reservation.InProgress, store.reserve(K, cmd)) }
@Test fun `different command while in progress is Conflict`() { store.reserve(K, cmd); assertEquals(Reservation.Conflict, store.reserve(K, other)) }
@Test fun `after complete same command replays`() { store.reserve(K, cmd); store.complete(K, ok); assertEquals(Reservation.Replay(ok), store.reserve(K, cmd)) }
@Test fun `after complete different command conflicts`() { store.reserve(K, cmd); store.complete(K, ok); assertEquals(Reservation.Conflict, store.reserve(K, other)) }
@Test fun `release allows a fresh reservation`() { store.reserve(K, cmd); store.release(K); assertEquals(Reservation.Reserved, store.reserve(K, cmd)) }
@Test fun `complete without reservation throws`() { assertFailsWith<IllegalStateException> { store.complete(K, ok) } }
```

  Store entries in a `ConcurrentHashMap<IdempotencyKey, Entry>` with `sealed Entry { InProgress(command), Completed(command, result) }`. `reserve` is a single `compute` call, following the decision table in §8.1. The lambda only decides; it does nothing else.

---

### Task 6: `BankService`: open an account, balance, history

**Files:**
- Create: `src/main/kotlin/bank/service/BankService.kt`, `src/test/kotlin/bank/service/TestBank.kt`
- Test: `src/test/kotlin/bank/service/OpenAccountTest.kt`

**Interfaces:**
- Consumes: everything from Tasks 2–5.
- Produces: `BankService` with the constructor and six methods from §6, verbatim. Test fixtures:
  ```kotlin
  val SGD: Currency; val USD: Currency; val T0: Instant
  fun sgd(amount: String): Money                       // Money.of(BigDecimal(amount), SGD), test-only readability helper
  fun usd(amount: String): Money                       // Money.of(BigDecimal(amount), USD)
  fun key(): IdempotencyKey                            // unique per call
  class SequentialTransactionIds : TransactionIdGenerator   // UUID(0, n) for n = 1, 2, ...
  class TestBank(transactionIds: TransactionIdGenerator = SequentialTransactionIds()) {
      val unitOfWork: InMemoryUnitOfWork; val accounts: InMemoryAccountRepository
      val transactions: InMemoryTransactionRepository; val idempotency: InMemoryIdempotencyStore
      val service: BankService                         // fixed Clock at T0, SequentialAccountNumberGenerator()
      fun open(owner: String = "Ann", deposit: Money = sgd("100.00")): Account   // asserts Success
  }
  fun <T> BankResult<T>.getOrFail(): T                 // fails the test on Failure
  fun TestBank.assertBalanceMatchesHistory(number: AccountNumber)   // balance == Σ credits − Σ debits (§10)
  ```

- [ ] **Step 6.1: `openAccount`.** Commit message: `feat: open account with initial deposit recorded as DEPOSIT`.

```kotlin
@Test fun `opens with initial deposit as balance`() {
    val k = key()
    val acc = bank.service.openAccount(OpenAccount(k, "Ann", sgd("100.00"))).getOrFail()
    assertEquals(Account(AccountNumber.fromSequence(1), "Ann", sgd("100.00"), T0), acc)
}
@Test fun `records the initial deposit as a DEPOSIT transaction`() {
    val k = key(); val acc = bank.service.openAccount(OpenAccount(k, "Ann", sgd("100.00"))).getOrFail()
    assertEquals(listOf(Transaction(TransactionId(UUID(0, 1)), k, DEPOSIT, null, acc.number, sgd("100.00"), T0)),
                 bank.service.transactionsOf(acc.number).getOrFail())
    bank.assertBalanceMatchesHistory(acc.number)
}
@Test fun `each account gets a distinct number`() = assertNotEquals(bank.open().number, bank.open().number)
```

  Follow §8.4: inside `unitOfWork.execute`, generate the number, build the `Account` and the `Transaction`, **append first, then insert**.

- [ ] **Step 6.2: `balanceOf` and `transactionsOf`.** Commit message: `feat: balance and transaction history queries`.

```kotlin
@Test fun `balanceOf returns the balance`() { val a = bank.open(deposit = sgd("42.00")); assertEquals(BankResult.Success(sgd("42.00")), bank.service.balanceOf(a.number)) }
@Test fun `unknown account returns AccountNotFound`() {
    val n = AccountNumber.fromSequence(999)
    assertEquals(BankResult.Failure(BankError.AccountNotFound(n)), bank.service.balanceOf(n))
    assertEquals(BankResult.Failure(BankError.AccountNotFound(n)), bank.service.transactionsOf(n))
}
```

  Both methods run in `unitOfWork.execute { accounts.findAllForUpdate(listOf(number)) … }` (§8.2). A missing entry becomes `AccountNotFound`.

---

### Task 7: Deposit and withdraw

**Files:**
- Modify: `src/main/kotlin/bank/service/BankService.kt`
- Test: `src/test/kotlin/bank/service/DepositWithdrawTest.kt`

**Interfaces:**
- Consumes: the Task 6 fixtures. Produces `deposit` and `withdraw`, each returning `BankResult<Transaction>`, where the value is the recorded transaction.

Every operation follows the three phases in §8.3: **load** (`findAllForUpdate` → `AccountNotFound`), **validate and plan** (no side effects: checks, ID, clock, `Money` arithmetic, new snapshots, `Transaction`), then **apply** (writes only). Keep the apply phase visibly separate, for example in a private `apply(updated: List<Account>, tx: Transaction)`.

- [ ] **Step 7.1: deposit.** Commit message: `feat: deposit`.

```kotlin
@Test fun `deposit increases balance and records DEPOSIT`() {
    val a = bank.open(deposit = sgd("100.00")); val k = key()
    val tx = bank.service.deposit(Deposit(k, a.number, sgd("25.50"))).getOrFail()
    assertEquals(Transaction(TransactionId(UUID(0, 2)), k, DEPOSIT, null, a.number, sgd("25.50"), T0), tx)
    assertEquals(sgd("125.50"), bank.service.balanceOf(a.number).getOrFail()); bank.assertBalanceMatchesHistory(a.number)
}
@Test fun `deposit to unknown account`() { val n = AccountNumber.fromSequence(999); assertEquals(BankResult.Failure(BankError.AccountNotFound(n)), bank.service.deposit(Deposit(key(), n, sgd("1.00")))) }
@Test fun `deposit in another currency is rejected`() {
    val a = bank.open()
    assertEquals(BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)), bank.service.deposit(Deposit(key(), a.number, usd("1.00"))))
    assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
}
@Test fun `deposit that would overflow throws and changes nothing`() {          // Review Focus 2
    val a = bank.open(deposit = Money(Long.MAX_VALUE - 10, SGD))
    assertFailsWith<ArithmeticException> { bank.service.deposit(Deposit(key(), a.number, Money(11, SGD))) }
    assertEquals(Money(Long.MAX_VALUE - 10, SGD), bank.service.balanceOf(a.number).getOrFail())
    assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
}
```

- [ ] **Step 7.2: withdraw.** Commit message: `feat: withdraw without overdraft`.

```kotlin
@Test fun `withdraw decreases balance and records WITHDRAWAL`() { /* 100.00 − 30.00 = 70.00; tx type WITHDRAWAL, from = a.number, to = null */ }
@Test fun `withdrawal larger than balance returns InsufficientFunds and changes nothing`() {
    val a = bank.open(deposit = sgd("50.00"))
    assertEquals(BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("50.00"), sgd("80.00"))),
                 bank.service.withdraw(Withdraw(key(), a.number, sgd("80.00"))))
    assertEquals(sgd("50.00"), bank.service.balanceOf(a.number).getOrFail())
    assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
}
@Test fun `withdrawing exactly the full balance leaves zero`() {                  // Review Focus 3
    val a = bank.open(deposit = sgd("50.00"))
    bank.service.withdraw(Withdraw(key(), a.number, sgd("50.00"))).getOrFail()
    assertEquals(sgd("0.00"), bank.service.balanceOf(a.number).getOrFail())
}
@Test fun `withdraw from unknown account`() { /* Failure(AccountNotFound(n)) */ }
@Test fun `withdraw in another currency`() { /* Failure(CurrencyMismatch(SGD, USD)), balance unchanged */ }
```

  Check order (§8.3): `CurrencyMismatch`, then `InsufficientFunds`.

---

### Task 8: Transfer

**Files:**
- Modify: `src/main/kotlin/bank/service/BankService.kt`
- Test: `src/test/kotlin/bank/service/TransferTest.kt`

**Interfaces:**
- Produces `transfer(cmd: Transfer): BankResult<Transaction>`.

Check order (§8.3): load both via one `findAllForUpdate(listOf(from, to))` call. A missing account gives `AccountNotFound(that number)`, checking `from` first. Then `SameAccountTransfer`, then `CurrencyMismatch(expected = from.currency, actual = to.currency)` if the accounts differ, then `CurrencyMismatch(expected = from.currency, actual = amount.currency)`, then `InsufficientFunds(from, fromBalance, amount)`.

- [ ] **Step 8.1: happy path and funds.** Commit message: `feat: transfer between accounts`.

```kotlin
@Test fun `moves money and records one TRANSFER in both histories`() {
    val a = bank.open(deposit = sgd("100.00")); val b = bank.open(deposit = sgd("10.00"))
    val tx = bank.service.transfer(Transfer(key(), a.number, b.number, sgd("40.00"))).getOrFail()
    assertEquals(TRANSFER, tx.type)
    assertEquals(sgd("60.00"), bank.service.balanceOf(a.number).getOrFail()); assertEquals(sgd("50.00"), bank.service.balanceOf(b.number).getOrFail())
    assertTrue(tx in bank.service.transactionsOf(a.number).getOrFail()); assertTrue(tx in bank.service.transactionsOf(b.number).getOrFail())
    bank.assertBalanceMatchesHistory(a.number); bank.assertBalanceMatchesHistory(b.number)
}
@Test fun `insufficient funds changes neither account`() { /* a 30.00 → b 40.00: Failure(InsufficientFunds(a, 30.00, 40.00)); both balances unchanged */ }
```

- [ ] **Step 8.2: rejections.** Commit message: `feat: transfer rejects same-account, missing accounts and currency mismatch`.

```kotlin
@Test fun `same account`() { val a = bank.open(); assertEquals(BankResult.Failure(BankError.SameAccountTransfer), bank.service.transfer(Transfer(key(), a.number, a.number, sgd("1.00")))) }
@Test fun `transfer to a missing account leaves the source unchanged`() {          // Review Focus 4
    val a = bank.open(); val missing = AccountNumber.fromSequence(999)
    assertEquals(BankResult.Failure(BankError.AccountNotFound(missing)), bank.service.transfer(Transfer(key(), a.number, missing, sgd("1.00"))))
    assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
}
@Test fun `transfer from a missing account`() { /* Failure(AccountNotFound(missing)) */ }
@Test fun `accounts in different currencies`() { /* b opened with usd("10.00"): Failure(CurrencyMismatch(SGD, USD)) */ }
@Test fun `amount in a different currency`() { /* both SGD, amount USD: Failure(CurrencyMismatch(SGD, USD)) */ }
```

---

### Task 9: Idempotency

**Files:**
- Modify: `src/main/kotlin/bank/service/BankService.kt`
- Test: `src/test/kotlin/bank/service/IdempotencyTest.kt`

**Interfaces:**
- Consumes: `IdempotencyStore`/`Reservation` (Task 5) and all four money-moving operations. No public API change.

Wrap `openAccount`, `deposit`, `withdraw` and `transfer` in one private wrapper. This algorithm is fixed by §8.1:

```kotlin
private fun <T> idempotent(cmd: BankCommand, operation: () -> BankResult<T>): BankResult<T> {
    when (val r = idempotency.reserve(cmd.key, cmd)) {
        Reservation.Reserved -> Unit
        is Reservation.Replay -> @Suppress("UNCHECKED_CAST") return r.result as BankResult<T>
        Reservation.Conflict -> return BankResult.Failure(BankError.IdempotencyConflict(cmd.key))
        Reservation.InProgress -> return BankResult.Failure(BankError.RequestInProgress(cmd.key))
    }
    try {
        return unitOfWork.execute { operation().also { idempotency.complete(cmd.key, it) } }
    } catch (t: Throwable) { idempotency.release(cmd.key); throw t }
}
```

The operations' own `unitOfWork.execute` calls now join this outer unit of work (nested `execute`).

- [ ] **Step 9.1: replay.** Commit message: `feat: idempotent replay of successes and business failures`.

```kotlin
@Test fun `replayed deposit returns the same transaction and moves money once`() {
    val a = bank.open(); val cmd = Deposit(key(), a.number, sgd("10.00"))
    val first = bank.service.deposit(cmd); assertEquals(first, bank.service.deposit(cmd))
    assertEquals(sgd("110.00"), bank.service.balanceOf(a.number).getOrFail())
}
@Test fun `replayed openAccount returns the original snapshot and opens one account`() {
    val cmd = OpenAccount(key(), "Ann", sgd("100.00"))
    val first = bank.service.openAccount(cmd).getOrFail()
    bank.service.deposit(Deposit(key(), first.number, sgd("5.00")))
    assertEquals(first, bank.service.openAccount(cmd).getOrFail())                       // balance still 100.00 in the replay
    assertEquals(AccountNumber.fromSequence(2), bank.open().number)                      // no second account was opened
}
@Test fun `a failure replays as the same failure even after funds arrive (no ghost success)`() {
    val a = bank.open(deposit = sgd("50.00")); val k1 = Withdraw(key(), a.number, sgd("80.00"))
    val first = bank.service.withdraw(k1)
    bank.service.deposit(Deposit(key(), a.number, sgd("3000.00")))
    assertEquals(first, bank.service.withdraw(k1))
    assertEquals(BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("50.00"), sgd("80.00"))), first)
    assertEquals(sgd("3050.00"), bank.service.balanceOf(a.number).getOrFail())
}
```

- [ ] **Step 9.2: conflicts.** Commit message: `feat: idempotency conflicts`.

```kotlin
@Test fun `same key with a different command conflicts`() {
    val a = bank.open(); val k = key()
    bank.service.deposit(Deposit(k, a.number, sgd("10.00")))
    assertEquals(BankResult.Failure(BankError.IdempotencyConflict(k)), bank.service.deposit(Deposit(k, a.number, sgd("20.00"))))
}
@Test fun `same key reused for a different operation type conflicts`() {          // Review Focus 5
    val a = bank.open(); val k = key()
    bank.service.deposit(Deposit(k, a.number, sgd("10.00")))
    assertEquals(BankResult.Failure(BankError.IdempotencyConflict(k)), bank.service.withdraw(Withdraw(k, a.number, sgd("10.00"))))
    assertEquals(sgd("110.00"), bank.service.balanceOf(a.number).getOrFail())
}
```

- [ ] **Step 9.3: release on exception, and requests in progress.** Commit message: `feat: release key on exception; reject concurrent duplicate as RequestInProgress`.

  Test doubles, implementing `TransactionIdGenerator` and kept in the test file:
  - `ThrowingOnceIds`: the first `next()` throws `IllegalStateException("boom")`, later calls delegate to `SequentialTransactionIds`.
  - `BlockingOnceIds(entered: CountDownLatch, release: CountDownLatch)`: the first `next()` counts down `entered` and awaits `release` (5 s timeout), later calls delegate.

  Both doubles delegate to `SequentialTransactionIds` until `arm()` is called. Their one-shot behaviour applies to the first `next()` after `arm()`, so `bank.open()` can run first.

```kotlin
@Test fun `exception before any write releases the key; retry succeeds once`() {
    val ids = ThrowingOnceIds(); val bank = TestBank(ids); val a = bank.open(); ids.arm()
    val cmd = Withdraw(key(), a.number, sgd("10.00"))
    assertFailsWith<IllegalStateException> { bank.service.withdraw(cmd) }
    assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail()); assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
    bank.service.withdraw(cmd).getOrFail()
    assertEquals(sgd("90.00"), bank.service.balanceOf(a.number).getOrFail())
}
@Test fun `duplicate while the first is running gets RequestInProgress, then replay`() {
    val entered = CountDownLatch(1); val release = CountDownLatch(1)
    val ids = BlockingOnceIds(entered, release); val bank = TestBank(ids); val a = bank.open(); ids.arm()
    val cmd = Withdraw(key(), a.number, sgd("10.00"))
    val first = CompletableFuture.supplyAsync { bank.service.withdraw(cmd) }
    assertTrue(entered.await(5, SECONDS))
    assertEquals(BankResult.Failure(BankError.RequestInProgress(cmd.key)), bank.service.withdraw(cmd))
    release.countDown()
    val result = first.get(5, SECONDS); assertIs<BankResult.Success<Transaction>>(result)
    assertEquals(result, bank.service.withdraw(cmd)); assertEquals(sgd("90.00"), bank.service.balanceOf(a.number).getOrFail())
}
```

---

### Task 10: Concurrency: real locking, driven by tests

**Files:**
- Modify: `repository/inmemory/InMemoryUnitOfWork.kt`, `repository/inmemory/InMemoryAccountRepository.kt`
- Test: `src/test/kotlin/bank/service/ConcurrencyTest.kt`, and add to `InMemoryAccountRepositoryTest.kt`

**Interfaces:**
- Produces, `internal` for tests:
  - `InMemoryUnitOfWork.registerLock(lock: ReentrantLock)`, which does `check(isActive)` and appends to the current context
  - `InMemoryAccountRepository.isLocked(number: AccountNumber): Boolean`
  - `InMemoryAccountRepository.lockCount(): Int`

  The service doesn't change.

Test helper in `ConcurrencyTest.kt`: `runConcurrently(threads: Int, timeoutSeconds: Long = 10, task: (threadIndex: Int) -> Unit)`. It uses a fixed pool of **daemon** threads, so a deadlock can't hang the test JVM, and all threads start on one `CountDownLatch`. It fails if the pool doesn't finish within the timeout, and rethrows the first task exception.

Follow §9.4 exactly. The red steps are real, and their outcome goes in the commit message.

- [ ] **Step 10.1: lost updates. Write the tests before any locking.**

```kotlin
@RepeatedTest(20) fun `concurrent withdrawals never overdraw`() {
    val bank = TestBank(); val a = bank.open(deposit = sgd("100.00"))
    val successes = AtomicInteger()
    runConcurrently(50) { if (bank.service.withdraw(Withdraw(key(), a.number, sgd("10.00"))) is BankResult.Success) successes.incrementAndGet() }
    assertEquals(10, successes.get()); assertEquals(sgd("0.00"), bank.service.balanceOf(a.number).getOrFail()); bank.assertBalanceMatchesHistory(a.number)
}
@Test fun `random concurrent transfers conserve total money`() {
    val bank = TestBank(); val accs = List(5) { bank.open(deposit = sgd("1000.00")) }.map { it.number }
    runConcurrently(16) { repeat(500) { val (f, t) = accs.shuffled().take(2); bank.service.transfer(Transfer(key(), f, t, Money((1L..5000L).random(), SGD))) } }
    assertEquals(sgd("5000.00"), accs.map { bank.service.balanceOf(it).getOrFail() }.reduce(Money::plus))
    accs.forEach { bank.assertBalanceMatchesHistory(it) }
}
@Test fun `same key submitted concurrently moves money once`() {
    val bank = TestBank(); val a = bank.open(); val cmd = Withdraw(key(), a.number, sgd("10.00"))
    val results = ConcurrentLinkedQueue<BankResult<Transaction>>()
    runConcurrently(20) { results += bank.service.withdraw(cmd) }
    val success = results.filterIsInstance<BankResult.Success<Transaction>>().distinct().single()
    assertTrue(results.all { it == success || it == BankResult.Failure(BankError.RequestInProgress(cmd.key)) })
    assertEquals(sgd("90.00"), bank.service.balanceOf(a.number).getOrFail())
}
```

  - **Then:** run `./gradlew test --tests 'bank.service.ConcurrencyTest'` and record the result. Expected: the first two tests go red (overdraft, a broken total, or a history mismatch), at least intermittently. The third passes, because the idempotency store already serializes the key.
  - **Then:** implement locking, **unsorted** for now. Add a `ConcurrentHashMap<AccountNumber, ReentrantLock>` registry to the repository, created with `computeIfAbsent`. `findAllForUpdate` iterates over `numbers` **in the given order** (deduplicated). Missing accounts get no lock entry. For each existing account: if the lock isn't already held by the current thread, call `lock()` and then `unitOfWork.registerLock(lock)`. Re-read the snapshot after locking. `InMemoryUnitOfWork` unlocks the registered locks in reverse order in the outer `finally`.
  - **Then:** run → PASS. Commit: `feat: per-account locks held for the unit of work`. Say in the message whether the red reproduced.

- [ ] **Step 10.2: deadlock (a reproducible red → green).**

```kotlin
@Test fun `opposing transfers do not deadlock`() {
    val bank = TestBank(); val a = bank.open(deposit = sgd("1000000.00")).number; val b = bank.open(deposit = sgd("1000000.00")).number
    runConcurrently(16, timeoutSeconds = 10) { i -> repeat(1000) {
        if (i % 2 == 0) bank.service.transfer(Transfer(key(), a, b, sgd("0.01"))) else bank.service.transfer(Transfer(key(), b, a, sgd("0.01")))
    } }
    assertEquals(sgd("2000000.00"), bank.service.balanceOf(a).getOrFail() + bank.service.balanceOf(b).getOrFail())
}
```

  - **Then:** run → expect FAIL by timeout, because `transfer` loads `listOf(from, to)` and the order is unsorted.
  - **Then:** in `findAllForUpdate`, iterate `numbers.distinct().sorted()`.
  - **Then:** run → PASS. Commit: `fix: acquire account locks in sorted order to prevent deadlock`.

- [ ] **Step 10.3: lock lifecycle.** Add to `InMemoryAccountRepositoryTest`. Commit message: `test: lock lifecycle of the in-memory unit of work`.

```kotlin
@Test fun `lock is held during the unit of work and released after`() {
    repo.insert(acc(A)); uow.execute { repo.findAllForUpdate(listOf(A)); assertTrue(repo.isLocked(A)) }; assertFalse(repo.isLocked(A))
}
@Test fun `lock is released when work throws`() {
    repo.insert(acc(A)); assertFailsWith<IllegalStateException> { uow.execute { repo.findAllForUpdate(listOf(A)); error("boom") } }; assertFalse(repo.isLocked(A))
}
@Test fun `locking twice in one unit of work does not leak a hold`() {
    repo.insert(acc(A)); uow.execute { repo.findAllForUpdate(listOf(A)); repo.findAllForUpdate(listOf(A)) }; assertFalse(repo.isLocked(A))
}
@Test fun `missing account creates no lock entry`() { uow.execute { repo.findAllForUpdate(listOf(A)) }; assertEquals(0, repo.lockCount()) }
```

  These should pass straight away. If one fails, fix the code in the same commit and note it.

---

### Task 11: Scenario tests (the demo) and README

**Files:**
- Create: `src/test/kotlin/bank/BankScenarioTest.kt`, `README.md`

**Interfaces:**
- Consumes the public API only: `BankService`, the in-memory implementations, the generators and the domain types.
- `BankScenarioTest` must **not** use `TestBank`. It wires everything itself, exactly as a real caller would, because it's the file shown to the pair-programming engineers:
  - `InMemoryUnitOfWork()`, then `InMemoryAccountRepository(unitOfWork)` and the other in-memory implementations
  - `SequentialAccountNumberGenerator()`, `RandomTransactionIdGenerator()`
  - `Clock.fixed(T0, UTC)`

  It may define its own small private helpers (`sgd`, `key`, `getOrFail`, a concurrent runner).

Write it to be read top to bottom: one test per story, each step introduced by a short comment in plain words (`// Bob tries to withdraw more than he has`), and one assertion block per step. Assert on balances, result values and transaction **types and amounts**, not on random IDs.

- [ ] **Step 11.1: Scenario tests.** Commit message: `test: end-to-end banking scenarios for the pair session`.
  - `everyday banking`:
    - Ann opens with SGD 100.00 and Bob with SGD 20.00.
    - Ann deposits 50.00 → 150.00, then withdraws 30.00 → 120.00.
    - Bob withdraws 500.00 → `Failure(InsufficientFunds(bob, sgd("20.00"), sgd("500.00")))`, and Bob is still at 20.00.
    - Ann transfers 40.00 to Bob → Ann 80.00, Bob 60.00.
    - History types: Ann `[DEPOSIT, DEPOSIT, WITHDRAWAL, TRANSFER]`, Bob `[DEPOSIT, TRANSFER]`.
  - `a client retry after a lost response moves money once`: the same `Transfer` command sent twice returns equal results, and the balances move once.
  - `a rejected withdrawal stays rejected on retry (no ghost success)`:
    - Bob at 20.00 withdraws 80.00 with key K1 → `InsufficientFunds`.
    - Bob deposits 100.00.
    - The K1 retry returns the identical failure.
    - The same withdrawal with a **new** key succeeds → Bob at 40.00.
  - `many clients at once`:
    - Two accounts at SGD 1000.00 each.
    - 8 threads × 200 transfers of SGD 0.01–5.00, half A→B and half B→A, all starting on one latch on daemon threads.
    - All finish within 10 s, both balances stay ≥ 0, and the total stays at SGD 2000.00.
  - Run `./gradlew test --tests 'bank.BankScenarioTest'`. Expected: PASS on the first run, because the behaviour already exists (§9.3 step 9). If a scenario fails, it has found a bug: fix it in the same commit and say so in the message.
  - Run `./gradlew test` (full suite PASS), stage the test file, commit.

- [ ] **Step 11.2: README.** Commit message: `docs: README with design decisions, limits and next steps`. Contents as listed in §12, in this order:
  1. how to run (`./gradlew test`; JDK 25 is auto-provisioned), **start reading at `BankScenarioTest`**, and the brief's "Account creation" → `openAccount`
  2. design decisions in short form (§4.1–4.9, one or two lines each, including the `Long` minor-units limit from §4.2)
  3. assumptions and limits: no durability; JVM errors in the write phase are fatal (embedders should run with `-XX:+ExitOnOutOfMemoryError`); a unit of work runs on one thread; no cross-account consistent snapshot; in-process locks protect a single JVM only
  4. "How MySQL would slot in" (§7)
  5. "What I'd do next" (§12 list)

  Run `./gradlew test` (PASS), stage `README.md`, commit.

---

## Task dependencies

```
1 ──► 2 ──┐
  └─► 3 ──┴─► 4 ──► 5 ──► 6 ──► 7 ──► 8 ──► 9 ──► 10 ──► 11.1
                                                         11.2 (README: needs only the spec; any time after 1)
```

- **Independent pairs:** Task 2 ∥ Task 3 (different files), and Step 11.2 ∥ anything after Task 1.
- **Not independent, although they look it:** Tasks 7 and 8 both edit `BankService.kt`. Tasks 3 and 4 both edit `Generators.kt`.
- **Shared-tree hazard:** all tasks share one Gradle build. While one agent is at a red step (a test that references code that doesn't exist yet), `compileTestKotlin` fails for **everyone** in the same working tree. So parallel agents in a single checkout break each other's test runs.
