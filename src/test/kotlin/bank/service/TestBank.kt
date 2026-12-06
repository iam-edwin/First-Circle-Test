package bank.service

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.BankResult
import bank.domain.IdempotencyKey
import bank.domain.Money
import bank.domain.OpenAccount
import bank.domain.TransactionId
import bank.repository.inmemory.InMemoryAccountRepository
import bank.repository.inmemory.InMemoryIdempotencyStore
import bank.repository.inmemory.InMemoryTransactionRepository
import bank.repository.inmemory.InMemoryUnitOfWork
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Currency
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertEquals
import kotlin.test.fail

val SGD: Currency = Currency.getInstance("SGD")
val USD: Currency = Currency.getInstance("USD")
val T0: Instant = Instant.parse("2026-01-01T00:00:00Z")

fun sgd(amount: String): Money = Money.of(BigDecimal(amount), SGD)
fun usd(amount: String): Money = Money.of(BigDecimal(amount), USD)

private val keyCounter = AtomicLong()
fun key(): IdempotencyKey = IdempotencyKey("key-${keyCounter.incrementAndGet()}")

class SequentialTransactionIdGenerator : TransactionIdGenerator {
    private val counter = AtomicLong()
    override fun next(): TransactionId = TransactionId(UUID(0, counter.incrementAndGet()))
}

class TestBank(transactionIdGenerator: TransactionIdGenerator = SequentialTransactionIdGenerator()) {
    val unitOfWork = InMemoryUnitOfWork()
    val accountRepository = InMemoryAccountRepository(unitOfWork)
    val transactionRepository = InMemoryTransactionRepository()
    val idempotencyStore = InMemoryIdempotencyStore()
    val service = BankService(
        unitOfWork,
        accountRepository,
        transactionRepository,
        idempotencyStore,
        SequentialAccountNumberGenerator(),
        transactionIdGenerator,
        Clock.fixed(T0, ZoneOffset.UTC),
    )

    fun open(owner: String = "Ann", deposit: Money = sgd("100.00")): Account =
        service.openAccount(OpenAccount(key(), owner, deposit)).getOrFail()
}

fun <T> BankResult<T>.getOrFail(): T = when (this) {
    is BankResult.Success -> value
    is BankResult.Failure -> fail("Expected Success but was Failure($error)")
}

fun TestBank.assertBalanceMatchesHistory(number: AccountNumber) {
    val history = service.transactionsOf(number).getOrFail()
    val credits = history.filter { it.to == number }.sumOf { it.amount.amountInMinorUnits }
    val debits = history.filter { it.from == number }.sumOf { it.amount.amountInMinorUnits }
    assertEquals(credits - debits, service.balanceOf(number).getOrFail().amountInMinorUnits)
}
