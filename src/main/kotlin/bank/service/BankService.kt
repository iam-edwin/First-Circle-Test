package bank.service

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.BankCommand
import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Deposit
import bank.domain.Money
import bank.domain.OpenAccount
import bank.domain.Transaction
import bank.domain.TransactionType
import bank.domain.Transfer
import bank.domain.Withdraw
import bank.repository.AccountRepository
import bank.repository.IdempotencyStore
import bank.repository.Reservation
import bank.repository.TransactionRepository
import bank.repository.UnitOfWork
import java.time.Clock

class BankService(
    private val unitOfWork: UnitOfWork,
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val idempotencyStore: IdempotencyStore,
    private val accountNumberGenerator: AccountNumberGenerator,
    private val transactionIdGenerator: TransactionIdGenerator,
    private val clock: Clock,
) {
    fun openAccount(cmd: OpenAccount): BankResult<Account> = idempotent(cmd) {
        unitOfWork.execute {
            // 1. Load: nothing, the account is new
            // 2. Validate and plan (no side effects)
            val number = accountNumberGenerator.next()
            val now = clock.instant()
            val account = Account(number, cmd.ownerName, cmd.initialDeposit, now)
            val opening = Transaction(
                transactionIdGenerator.next(),
                cmd.key,
                TransactionType.DEPOSIT,
                null,
                number,
                cmd.initialDeposit,
                now,
            )
            // 3. Apply (writes only). insert goes first: it is the only write that can fail (number
            // already taken), and it fails before writing anything.
            accountRepository.insert(account)
            transactionRepository.append(opening)
            BankResult.Success(account)
        }
    }

    fun balanceOf(number: AccountNumber): BankResult<Money> = unitOfWork.execute {
        val account = accountRepository.findAllForUpdate(listOf(number))[number]
            ?: return@execute BankResult.Failure(BankError.AccountNotFound(number))
        BankResult.Success(account.balance)
    }

    fun transactionsOf(number: AccountNumber): BankResult<List<Transaction>> = unitOfWork.execute {
        accountRepository.findAllForUpdate(listOf(number))[number]
            ?: return@execute BankResult.Failure(BankError.AccountNotFound(number))
        BankResult.Success(transactionRepository.findByAccount(number))
    }

    fun deposit(cmd: Deposit): BankResult<Transaction> = idempotent(cmd) {
        unitOfWork.execute {
            // 1. Load
            val account = accountRepository.findAllForUpdate(listOf(cmd.to))[cmd.to]
                ?: return@execute BankResult.Failure(BankError.AccountNotFound(cmd.to))
            // 2. Validate and plan (no side effects)
            if (cmd.amount.currency != account.currency) {
                return@execute BankResult.Failure(BankError.CurrencyMismatch(account.currency, cmd.amount.currency))
            }
            val newBalance = account.balance.plusOrNull(cmd.amount)
                ?: return@execute BankResult.Failure(
                    BankError.BalanceLimitExceeded(cmd.to, account.balance, cmd.amount),
                )
            val updated = account.copy(balance = newBalance)
            val tx = Transaction(
                transactionIdGenerator.next(),
                cmd.key,
                TransactionType.DEPOSIT,
                null,
                cmd.to,
                cmd.amount,
                clock.instant(),
            )
            // 3. Apply (writes only)
            applyWrites(listOf(updated), tx)
            BankResult.Success(tx)
        }
    }

    fun withdraw(cmd: Withdraw): BankResult<Transaction> = idempotent(cmd) {
        unitOfWork.execute {
            // 1. Load
            val account = accountRepository.findAllForUpdate(listOf(cmd.from))[cmd.from]
                ?: return@execute BankResult.Failure(BankError.AccountNotFound(cmd.from))
            // 2. Validate and plan (no side effects)
            if (cmd.amount.currency != account.currency) {
                return@execute BankResult.Failure(BankError.CurrencyMismatch(account.currency, cmd.amount.currency))
            }
            if (account.balance < cmd.amount) {
                return@execute BankResult.Failure(BankError.InsufficientFunds(cmd.from, account.balance, cmd.amount))
            }
            val updated = account.copy(balance = account.balance - cmd.amount)
            val tx = Transaction(
                transactionIdGenerator.next(),
                cmd.key,
                TransactionType.WITHDRAWAL,
                cmd.from,
                null,
                cmd.amount,
                clock.instant(),
            )
            // 3. Apply (writes only)
            applyWrites(listOf(updated), tx)
            BankResult.Success(tx)
        }
    }

    fun transfer(cmd: Transfer): BankResult<Transaction> = idempotent(cmd) {
        unitOfWork.execute {
            // 1. Load
            val loaded = accountRepository.findAllForUpdate(listOf(cmd.from, cmd.to))
            val from = loaded[cmd.from] ?: return@execute BankResult.Failure(BankError.AccountNotFound(cmd.from))
            val to = loaded[cmd.to] ?: return@execute BankResult.Failure(BankError.AccountNotFound(cmd.to))
            // 2. Validate and plan (no side effects)
            if (cmd.from == cmd.to) return@execute BankResult.Failure(BankError.SameAccountTransfer)
            if (from.currency != to.currency) {
                return@execute BankResult.Failure(BankError.CurrencyMismatch(from.currency, to.currency))
            }
            if (cmd.amount.currency != from.currency) {
                return@execute BankResult.Failure(BankError.CurrencyMismatch(from.currency, cmd.amount.currency))
            }
            if (from.balance < cmd.amount) {
                return@execute BankResult.Failure(BankError.InsufficientFunds(cmd.from, from.balance, cmd.amount))
            }
            val newToBalance = to.balance.plusOrNull(cmd.amount)
                ?: return@execute BankResult.Failure(BankError.BalanceLimitExceeded(cmd.to, to.balance, cmd.amount))
            val updatedFrom = from.copy(balance = from.balance - cmd.amount)
            val updatedTo = to.copy(balance = newToBalance)
            val tx = Transaction(
                transactionIdGenerator.next(),
                cmd.key,
                TransactionType.TRANSFER,
                cmd.from,
                cmd.to,
                cmd.amount,
                clock.instant(),
            )
            // 3. Apply (writes only)
            applyWrites(listOf(updatedFrom, updatedTo), tx)
            BankResult.Success(tx)
        }
    }

    private fun <T> idempotent(cmd: BankCommand, operation: () -> BankResult<T>): BankResult<T> {
        when (val r = idempotencyStore.reserve(cmd.key, cmd)) {
            Reservation.Reserved -> Unit

            is Reservation.Replay ->
                @Suppress("UNCHECKED_CAST")
                return r.result as BankResult<T>

            Reservation.Conflict -> return BankResult.Failure(BankError.IdempotencyConflict(cmd.key))

            Reservation.InProgress -> return BankResult.Failure(BankError.RequestInProgress(cmd.key))
        }
        try {
            // The operation's own unitOfWork.execute joins this one (nested execute joins), so the answer is recorded atomically with its writes.
            return unitOfWork.execute { operation().also { idempotencyStore.complete(cmd.key, it) } }
        } catch (t: Throwable) {
            idempotencyStore.release(cmd.key)
            throw t
        }
    }

    private fun applyWrites(updated: List<Account>, tx: Transaction) {
        updated.forEach { accountRepository.update(it) }
        transactionRepository.append(tx)
    }
}
