package bank.service

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Money
import bank.domain.OpenAccount
import bank.domain.Transaction
import bank.domain.TransactionType
import bank.repository.AccountRepository
import bank.repository.IdempotencyStore
import bank.repository.TransactionRepository
import bank.repository.UnitOfWork
import java.time.Clock

class BankService(
    private val unitOfWork: UnitOfWork,
    private val accounts: AccountRepository,
    private val transactions: TransactionRepository,
    private val idempotency: IdempotencyStore,
    private val accountNumbers: AccountNumberGenerator,
    private val transactionIds: TransactionIdGenerator,
    private val clock: Clock,
) {
    fun openAccount(cmd: OpenAccount): BankResult<Account> = unitOfWork.execute {
        val number = accountNumbers.next()
        val now = clock.instant()
        val account = Account(number, cmd.ownerName, cmd.initialDeposit, now)
        val opening = Transaction(
            transactionIds.next(), cmd.key, TransactionType.DEPOSIT, null, number, cmd.initialDeposit, now,
        )
        transactions.append(opening)
        accounts.insert(account)
        BankResult.Success(account)
    }

    fun balanceOf(number: AccountNumber): BankResult<Money> = unitOfWork.execute {
        val account = accounts.findAllForUpdate(listOf(number))[number]
            ?: return@execute BankResult.Failure(BankError.AccountNotFound(number))
        BankResult.Success(account.balance)
    }

    fun transactionsOf(number: AccountNumber): BankResult<List<Transaction>> = unitOfWork.execute {
        accounts.findAllForUpdate(listOf(number))[number]
            ?: return@execute BankResult.Failure(BankError.AccountNotFound(number))
        BankResult.Success(transactions.findByAccount(number))
    }
}
