package bank

import bank.domain.AccountNumber
import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Deposit
import bank.domain.IdempotencyKey
import bank.domain.Money
import bank.domain.OpenAccount
import bank.domain.TransactionType
import bank.domain.Transfer
import bank.domain.Withdraw
import bank.repository.inmemory.InMemoryAccountRepository
import bank.repository.inmemory.InMemoryIdempotencyStore
import bank.repository.inmemory.InMemoryTransactionRepository
import bank.repository.inmemory.InMemoryUnitOfWork
import bank.service.BankService
import bank.service.RandomTransactionIdGenerator
import bank.service.SequentialAccountNumberGenerator
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Currency
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * End-to-end stories, written to be read top to bottom.
 * Start here to see how the bank is used.
 */
class BankScenarioTest {

    private val bank = newBank()

    @Test
    fun `everyday banking`() {
        // Ann opens an account with SGD 100.00, Bob with SGD 20.00
        val ann = bank.openAccount(OpenAccount(key("open-ann"), "Ann", sgd("100.00"))).getOrFail().number
        val bob = bank.openAccount(OpenAccount(key("open-bob"), "Bob", sgd("20.00"))).getOrFail().number
        assertEquals(sgd("100.00"), bank.balanceOf(ann).getOrFail())
        assertEquals(sgd("20.00"), bank.balanceOf(bob).getOrFail())

        // Ann deposits 50.00
        bank.deposit(Deposit(key("ann-deposit"), ann, sgd("50.00"))).getOrFail()
        assertEquals(sgd("150.00"), bank.balanceOf(ann).getOrFail())

        // Ann withdraws 30.00
        bank.withdraw(Withdraw(key("ann-withdraw"), ann, sgd("30.00"))).getOrFail()
        assertEquals(sgd("120.00"), bank.balanceOf(ann).getOrFail())

        // Bob tries to withdraw 500.00 but only has 20.00: rejected, nothing changes
        val overdraft = bank.withdraw(Withdraw(key("bob-overdraft"), bob, sgd("500.00")))
        assertEquals(BankResult.Failure(BankError.InsufficientFunds(bob, sgd("20.00"), sgd("500.00"))), overdraft)
        assertEquals(sgd("20.00"), bank.balanceOf(bob).getOrFail())

        // Ann transfers 40.00 to Bob
        bank.transfer(Transfer(key("ann-to-bob"), ann, bob, sgd("40.00"))).getOrFail()
        assertEquals(sgd("80.00"), bank.balanceOf(ann).getOrFail())
        assertEquals(sgd("60.00"), bank.balanceOf(bob).getOrFail())

        // Both histories tell the same story
        val annHistory = bank.transactionsOf(ann).getOrFail()
        assertEquals(
            listOf(
                TransactionType.DEPOSIT,
                TransactionType.DEPOSIT,
                TransactionType.WITHDRAWAL,
                TransactionType.TRANSFER,
            ),
            annHistory.map { it.type },
        )
        assertEquals(
            listOf(sgd("100.00"), sgd("50.00"), sgd("30.00"), sgd("40.00")),
            annHistory.map { it.amount },
        )
        val bobHistory = bank.transactionsOf(bob).getOrFail()
        assertEquals(listOf(TransactionType.DEPOSIT, TransactionType.TRANSFER), bobHistory.map { it.type })
        assertEquals(listOf(sgd("20.00"), sgd("40.00")), bobHistory.map { it.amount })
    }

    @Test
    fun `a client retry after a lost response moves money once`() {
        // Ann has 100.00 and Bob has 20.00
        val ann = bank.openAccount(OpenAccount(key("open-ann"), "Ann", sgd("100.00"))).getOrFail().number
        val bob = bank.openAccount(OpenAccount(key("open-bob"), "Bob", sgd("20.00"))).getOrFail().number

        // Ann sends a transfer of 40.00, but the response is lost on the way back
        val transfer = Transfer(key("ann-to-bob"), ann, bob, sgd("40.00"))
        val firstAnswer = bank.transfer(transfer)

        // The client sends the very same request again
        val retryAnswer = bank.transfer(transfer)

        // It gets the same answer, and the money moved only once
        assertEquals(firstAnswer, retryAnswer)
        assertEquals(sgd("60.00"), bank.balanceOf(ann).getOrFail())
        assertEquals(sgd("60.00"), bank.balanceOf(bob).getOrFail())
    }

    @Test
    fun `a rejected withdrawal stays rejected on retry (no ghost success)`() {
        // Bob has 20.00
        val bob = bank.openAccount(OpenAccount(key("open-bob"), "Bob", sgd("20.00"))).getOrFail().number

        // Bob tries to withdraw 80.00 with key K1: rejected
        val k1 = Withdraw(key("K1"), bob, sgd("80.00"))
        val rejected = bank.withdraw(k1)
        assertEquals(BankResult.Failure(BankError.InsufficientFunds(bob, sgd("20.00"), sgd("80.00"))), rejected)

        // Bob then deposits 100.00, so he could now afford it
        bank.deposit(Deposit(key("bob-deposit"), bob, sgd("100.00"))).getOrFail()
        assertEquals(sgd("120.00"), bank.balanceOf(bob).getOrFail())

        // A retry of K1 gets the same rejection: a key has one answer, forever
        assertEquals(rejected, bank.withdraw(k1))
        assertEquals(sgd("120.00"), bank.balanceOf(bob).getOrFail())

        // If Bob still wants the money, he sends the withdrawal again with a new key
        bank.withdraw(Withdraw(key("K2"), bob, sgd("80.00"))).getOrFail()
        assertEquals(sgd("40.00"), bank.balanceOf(bob).getOrFail())
    }

    @Test
    fun `many clients at once`() {
        // Two accounts with SGD 1000.00 each
        val a = bank.openAccount(OpenAccount(key("open-a"), "A", sgd("1000.00"))).getOrFail().number
        val b = bank.openAccount(OpenAccount(key("open-b"), "B", sgd("1000.00"))).getOrFail().number

        // 8 clients each make 200 transfers of 0.01 to 5.00, half from A to B and half from B to A
        val keyCounter = AtomicInteger()
        val successfulTransfers = AtomicInteger()
        runConcurrently(threads = 8) { client ->
            repeat(200) { n ->
                val (from, to) = if ((client + n) % 2 == 0) a to b else b to a
                val amount = Money((1L..500L).random(), SGD)
                val result = bank.transfer(Transfer(key("t-${keyCounter.incrementAndGet()}"), from, to, amount))
                if (result is BankResult.Success) successfulTransfers.incrementAndGet()
            }
        }

        // Everyone finished (no deadlock), nobody is overdrawn, and no money appeared or vanished
        val balanceA = bank.balanceOf(a).getOrFail()
        val balanceB = bank.balanceOf(b).getOrFail()
        assertTrue(balanceA >= Money.zero(SGD), "A went negative: $balanceA")
        assertTrue(balanceB >= Money.zero(SGD), "B went negative: $balanceB")
        assertEquals(sgd("2000.00"), balanceA + balanceB)
        assertTrue(successfulTransfers.get() > 0, "No transfer succeeded")

        // Each balance is exactly what its history says
        assertBalanceMatchesHistory(a)
        assertBalanceMatchesHistory(b)
    }

    // --- Wiring: this is how a caller builds a bank from the in-memory parts ---

    private fun newBank(): BankService {
        val unitOfWork = InMemoryUnitOfWork()
        return BankService(
            unitOfWork = unitOfWork,
            accountRepository = InMemoryAccountRepository(unitOfWork),
            transactionRepository = InMemoryTransactionRepository(),
            idempotencyStore = InMemoryIdempotencyStore(),
            accountNumberGenerator = SequentialAccountNumberGenerator(),
            transactionIdGenerator = RandomTransactionIdGenerator(),
            clock = Clock.fixed(T0, ZoneOffset.UTC),
        )
    }

    // --- Small helpers ---

    private fun assertBalanceMatchesHistory(number: AccountNumber) {
        val history = bank.transactionsOf(number).getOrFail()
        val credits = history.filter { it.to == number }.sumOf { it.amount.amountInMinorUnits }
        val debits = history.filter { it.from == number }.sumOf { it.amount.amountInMinorUnits }
        assertEquals(credits - debits, bank.balanceOf(number).getOrFail().amountInMinorUnits)
    }

    private companion object {
        val SGD: Currency = Currency.getInstance("SGD")
        val T0: Instant = Instant.parse("2026-01-01T00:00:00Z")

        fun sgd(amount: String): Money = Money.of(BigDecimal(amount), SGD)

        fun key(value: String) = IdempotencyKey(value)
    }

    private fun <T> BankResult<T>.getOrFail(): T = when (this) {
        is BankResult.Success -> value
        is BankResult.Failure -> fail("Expected Success but was Failure($error)")
    }

    /** Runs [task] on [threads] daemon threads released together; fails if they take over 10 s. */
    private fun runConcurrently(threads: Int, task: (clientIndex: Int) -> Unit) {
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val firstError = AtomicReference<Throwable?>()
        repeat(threads) { index ->
            Thread {
                try {
                    start.await()
                    task(index)
                } catch (t: Throwable) {
                    firstError.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }.apply { isDaemon = true }.start()
        }
        start.countDown()
        if (!done.await(10, TimeUnit.SECONDS)) fail("Clients did not finish within 10 s (deadlock?)")
        firstError.get()?.let { throw it }
    }
}
