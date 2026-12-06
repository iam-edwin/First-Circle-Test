# Banking service (Kotlin library)

A small in-memory banking library: open accounts, deposit, withdraw, transfer, check balances and
history. Safe under concurrency, safe to retry (idempotency keys), and ready to swap the storage
for a database. There is no server or `main`; the tests are the demo.

## How to run

```
./gradlew test
```

JDK 25 is provisioned automatically by Gradle (foojay toolchain resolver); no runtime dependencies.

Formatting is checked by ktlint (IntelliJ IDEA style, 120 columns; see `.editorconfig`). `./gradlew check`
runs it with the tests; `./gradlew ktlintFormat` fixes most findings. `./gradlew test` ignores style.

**Start reading at `src/test/kotlin/bank/BankScenarioTest.kt`.** It wires the bank the way a caller
would and tells four stories: everyday banking, a client retry, a rejected request that stays
rejected, and many clients at once.

The brief's "Account creation" is `BankService.openAccount(OpenAccount(key, ownerName, initialDeposit))`.

Code layout (`src/main/kotlin/bank/`):

| Package | Contents |
|---|---|
| `domain` | `Money`, `Account`, `Transaction`, commands, `BankResult` / `BankError` |
| `service` | `BankService`, ID generators |
| `repository` | Interfaces: `AccountRepository`, `TransactionRepository`, `IdempotencyStore`, `UnitOfWork` |
| `repository.inmemory` | In-memory implementations |

## Design decisions

Short form; the options considered and the reasoning are in
[the design spec](docs/superpowers/specs/2026-12-06-banking-service-design.md).

- **Project shape (4.1):** a Gradle library with tests, not a server. Scenario tests act as the demo.
- **Money (4.2):** `Long` minor units inside a `Money` value type. Exact, overflow-checked
  (`Math.addExact`), carries its currency. A deposit or transfer that would push a balance past
  `Long.MAX_VALUE` minor units returns `BalanceLimitExceeded`. Limit: nothing below one minor unit.
  Interest or FX would be computed in `BigDecimal` and rounded with an explicit `RoundingMode` when posted.
- **Currency (4.3):** every `Money` and `Account` has a currency; mixing currencies is rejected
  (`CurrencyMismatch`). No FX.
- **Concurrency (4.4):** per-account locks, always taken in sorted order, so opposing transfers cannot deadlock.
  Unrelated accounts run in parallel.
- **Errors (4.5):** business outcomes are values (`BankResult` with a sealed `BankError`). Bugs and invalid
  construction throw (`require` / `check`).
- **Idempotency (4.6):** every business outcome is recorded, including failures, so a key gets one answer
  forever. A rejected request retried later is not re-evaluated. A concurrent duplicate gets
  `RequestInProgress` instead of blocking. The same key with a different command gets `IdempotencyConflict`.
- **Structure (4.7):** `BankService` plus repository and `UnitOfWork` interfaces plus in-memory
  implementations. `Clock` and ID generators are injected.
- **Transaction boundary (4.8):** repositories take the locks when loading (`findAllForUpdate`) or
  inserting (`insert`), and the unit of work releases them when it ends, like `SELECT ... FOR UPDATE`
  and `INSERT` inside `@Transactional`.
- **Write-phase failure (4.9):** each operation loads, validates and plans, then applies writes only. No rollback
  code is written, because only JVM errors can happen among the writes (see limits below).

## Assumptions and limits

- **No durability.** State lives in memory and is lost on restart.
- **Owner names are validated, not cleaned.** Non-blank, at most 140 characters, no leading or trailing
  whitespace, no control characters. The caller trims input; the domain rejects rather than silently
  changing it.
- **JVM errors in the write phase are fatal.** In memory there is no rollback; all business checks and
  fallible computation happen before the first write (`openAccount`'s `insert` can fail on a taken
  number, but then writes nothing). Anyone embedding this should run the JVM with
  `-XX:+ExitOnOutOfMemoryError`, because an `OutOfMemoryError` otherwise only kills the allocating thread.
- **A unit of work runs on one thread.** Its context is thread-local.
- **No cross-account consistent snapshot.** Each balance read is consistent for its own account;
  reading several accounts is not one atomic view.
- **In-process locks protect a single JVM only.** Multiple instances need database locking.
- **One `findAllForUpdate` call per unit of work.** Lock ordering is only guaranteed within a call, so
  each operation loads all the accounts it needs at once; composing service calls can deadlock.
- **One account-number generator per account store.** If two generators hand out the same number, `insert`
  claims it atomically: one request wins and the other throws `IllegalStateException` before writing
  anything, so the ledger stays consistent. Its key is released, and a retry draws a new number, which can
  collide again while the two generators stay in step.
- **History appends are O(history).** Each account's history is a copy-on-write list, so every append
  copies it (fine for this scope).

## How MySQL would slot in

The service only sees the interfaces, so a database version is new classes, not service changes.

| Concern | MySQL + Spring | In-memory (this repo) |
|---|---|---|
| One business operation | `@Transactional` on the service | `unitOfWork.execute { ... }` |
| Locking accounts | `SELECT ... FOR UPDATE` / `INSERT` in the repository | `findAllForUpdate` / `insert` take `ReentrantLock`s |
| Releasing locks | COMMIT / ROLLBACK | End of `execute` |
| Rollback | From the DB transaction | None (see limits) |
| Idempotency record | Table with a unique key on the idempotency key | `InMemoryIdempotencyStore` |

Add `JdbcAccountRepository`, `JdbcTransactionRepository`, `JdbcIdempotencyStore` and a transactional
`UnitOfWork`. Lock accounts in ascending account number order to keep deadlock-freedom. Details are in section 7
of the spec.

## What I'd do next

- FX: convert between currencies at posting time.
- MySQL-backed repositories and unit of work.
- Expiry for idempotency keys.
- Account closure.
- Per-operation error types instead of one shared `BankError`.
- A double-entry ledger.
- Wait for the first request instead of rejecting concurrent duplicates.

## How I used AI

I used an AI coding assistant (Claude Code) for designing, implementing and reviewing this solution. I
reviewed and supervised everything the AI suggested and wrote.

- **Design.** I talked the design through with the AI: it laid out options with trade-offs, and I made
  the calls, for example `Long` minor units in a `Money` type, per-account locks taken in sorted order,
  a result type for business errors, recording every idempotency outcome, and a `UnitOfWork` modelled on
  `@Transactional` with MySQL in mind. The agreed design is written up in
  `docs/superpowers/specs/2026-12-06-banking-service-design.md`.
- **Implementation.** The AI wrote the code test-first (red → green → refactor), one small step per commit,
  following a plan I approved, and I reviewed each step.
- **Code review.** I had separate AI reviewers check the code from different angles (requirements,
  concurrency, ledger consistency, code style, edge cases and tests). They proved their findings with
  failing tests and by re-introducing bugs to check the tests catch them. I decided which findings to fix,
  and every fix went through the same review again.

AI made it faster to explore designs and to test the code much harder than I could have alone in the same
time. The decisions, and the responsibility for the result, are mine.
