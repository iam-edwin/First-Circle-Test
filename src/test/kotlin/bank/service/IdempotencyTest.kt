package bank.service

import bank.domain.AccountNumber
import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Deposit
import bank.domain.OpenAccount
import bank.domain.Transaction
import bank.domain.TransactionId
import bank.domain.Transfer
import bank.domain.Withdraw
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ThrowingOnceTransactionIdGenerator : TransactionIdGenerator {
    private val delegate = SequentialTransactionIdGenerator()
    private val armed = AtomicBoolean(false)
    fun arm() = armed.set(true)
    override fun next(): TransactionId {
        if (armed.compareAndSet(true, false)) throw IllegalStateException("boom")
        return delegate.next()
    }
}

class BlockingOnceTransactionIdGenerator(private val entered: CountDownLatch, private val release: CountDownLatch) :
    TransactionIdGenerator {
    private val delegate = SequentialTransactionIdGenerator()
    private val armed = AtomicBoolean(false)
    fun arm() = armed.set(true)
    override fun next(): TransactionId {
        if (armed.compareAndSet(true, false)) {
            entered.countDown()
            check(release.await(5, SECONDS)) { "release latch timed out" }
        }
        return delegate.next()
    }
}

class IdempotencyTest {
    private val bank = TestBank()

    @Test fun `replayed deposit returns the same transaction and moves money once`() {
        val a = bank.open()
        val cmd = Deposit(key(), a.number, sgd("10.00"))
        val first = bank.service.deposit(cmd)

        assertEquals(first, bank.service.deposit(cmd))
        assertEquals(sgd("110.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `replayed openAccount returns the original snapshot and opens one account`() {
        val cmd = OpenAccount(key(), "Ann", sgd("100.00"))
        val first = bank.service.openAccount(cmd).getOrFail()
        bank.service.deposit(Deposit(key(), first.number, sgd("5.00")))

        assertEquals(first, bank.service.openAccount(cmd).getOrFail()) // balance still 100.00 in the replay
        assertEquals(AccountNumber.fromSequence(2), bank.open().number) // no second account was opened
    }

    @Test fun `a failure replays as the same failure even after funds arrive (no ghost success)`() {
        val a = bank.open(deposit = sgd("50.00"))
        val k1 = Withdraw(key(), a.number, sgd("80.00"))
        val first = bank.service.withdraw(k1)
        bank.service.deposit(Deposit(key(), a.number, sgd("3000.00")))

        assertEquals(first, bank.service.withdraw(k1))
        assertEquals(BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("50.00"), sgd("80.00"))), first)
        assertEquals(sgd("3050.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `same key with a different command conflicts`() {
        val a = bank.open()
        val k = key()
        bank.service.deposit(Deposit(k, a.number, sgd("10.00")))

        assertEquals(
            BankResult.Failure(BankError.IdempotencyConflict(k)),
            bank.service.deposit(Deposit(k, a.number, sgd("20.00"))),
        )
        assertEquals(sgd("110.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `a conflicting reuse does not overwrite the recorded answer`() {
        val a = bank.open()
        val original = Deposit(key(), a.number, sgd("10.00"))
        val first = bank.service.deposit(original)
        bank.service.deposit(Deposit(original.key, a.number, sgd("20.00")))

        assertEquals(first, bank.service.deposit(original))
        assertEquals(sgd("110.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `a SameAccountTransfer failure replays as the same failure`() {
        val a = bank.open()
        val cmd = Transfer(key(), a.number, a.number, sgd("1.00"))

        assertEquals(BankResult.Failure(BankError.SameAccountTransfer), bank.service.transfer(cmd))
        assertEquals(BankResult.Failure(BankError.SameAccountTransfer), bank.service.transfer(cmd))
    }

    @Test fun `same key reused for a different operation type conflicts`() {
        val a = bank.open()
        val k = key()
        bank.service.deposit(Deposit(k, a.number, sgd("10.00")))

        assertEquals(
            BankResult.Failure(BankError.IdempotencyConflict(k)),
            bank.service.withdraw(Withdraw(k, a.number, sgd("10.00"))),
        )
        assertEquals(sgd("110.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `exception before any write releases the key, retry succeeds once`() {
        val transactionIdGenerator = ThrowingOnceTransactionIdGenerator()
        val bank = TestBank(transactionIdGenerator)
        val a = bank.open()
        transactionIdGenerator.arm()
        val cmd = Withdraw(key(), a.number, sgd("10.00"))

        assertFailsWith<IllegalStateException> { bank.service.withdraw(cmd) }
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
        bank.service.withdraw(cmd).getOrFail()

        assertEquals(sgd("90.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `duplicate while the first is running gets RequestInProgress, then replay`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val transactionIdGenerator = BlockingOnceTransactionIdGenerator(entered, release)
        val bank = TestBank(transactionIdGenerator)
        val a = bank.open()
        transactionIdGenerator.arm()
        val cmd = Withdraw(key(), a.number, sgd("10.00"))
        val first = CompletableFuture.supplyAsync { bank.service.withdraw(cmd) }

        assertTrue(entered.await(5, SECONDS))
        assertEquals(BankResult.Failure(BankError.RequestInProgress(cmd.key)), bank.service.withdraw(cmd))
        release.countDown()
        val result = first.get(5, SECONDS)

        assertIs<BankResult.Success<Transaction>>(result)
        assertEquals(result, bank.service.withdraw(cmd))
        assertEquals(sgd("90.00"), bank.service.balanceOf(a.number).getOrFail())
    }
}
