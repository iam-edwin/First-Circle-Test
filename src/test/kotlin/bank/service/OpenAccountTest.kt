package bank.service

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.OpenAccount
import bank.domain.Transaction
import bank.domain.TransactionId
import bank.domain.TransactionType.DEPOSIT
import bank.repository.inmemory.InMemoryIdempotencyStore
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

class OpenAccountTest {
    private val bank = TestBank()

    @Test fun `opens with initial deposit as balance`() {
        val k = key()
        val acc = bank.service.openAccount(OpenAccount(k, "Ann", sgd("100.00"))).getOrFail()
        assertEquals(Account(AccountNumber.fromSequence(1), "Ann", sgd("100.00"), T0), acc)
    }

    @Test fun `records the initial deposit as a DEPOSIT transaction`() {
        val k = key()
        val acc = bank.service.openAccount(OpenAccount(k, "Ann", sgd("100.00"))).getOrFail()
        assertEquals(
            listOf(Transaction(TransactionId(UUID(0, 1)), k, DEPOSIT, null, acc.number, sgd("100.00"), T0)),
            bank.service.transactionsOf(acc.number).getOrFail(),
        )
        bank.assertBalanceMatchesHistory(acc.number)
    }

    @Test fun `each account gets a distinct number`() = assertNotEquals(bank.open().number, bank.open().number)

    @Test fun `duplicate account number fails before any write`() {
        val second = BankService(
            bank.unitOfWork,
            bank.accountRepository,
            bank.transactionRepository,
            InMemoryIdempotencyStore(),
            SequentialAccountNumberGenerator(),
            SequentialTransactionIdGenerator(),
            Clock.fixed(T0, ZoneOffset.UTC),
        )
        val first = bank.open(deposit = sgd("100.00"))

        assertFailsWith<IllegalStateException> {
            second.openAccount(OpenAccount(key(), "Bob", sgd("50.00")))
        }

        assertEquals(sgd("100.00"), bank.service.balanceOf(first.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(first.number).getOrFail().size)
    }

    // SEPARATE_THREAD: a leaked lock parks the reader in ReentrantLock.lock(), which ignores the
    // interrupt that the default same-thread timeout sends, so only a separate thread can fail it.
    @Test
    @Timeout(value = 30, threadMode = SEPARATE_THREAD)
    fun `two services racing for one account number write one opening deposit`() {
        // Both services hand out number 1. The barrier holds both requests after planning and before
        // the first write, so they reach the write phase together on every run. Different owners
        // make an overwrite by the losing request visible.
        val barrier = CyclicBarrier(2)
        val delegate = SequentialTransactionIdGenerator()
        val transactionIdGenerator = object : TransactionIdGenerator {
            override fun next(): TransactionId = delegate.next().also { barrier.await(5, SECONDS) }
        }
        val services = List(2) {
            BankService(
                bank.unitOfWork,
                bank.accountRepository,
                bank.transactionRepository,
                InMemoryIdempotencyStore(),
                SequentialAccountNumberGenerator(),
                transactionIdGenerator,
                Clock.fixed(T0, ZoneOffset.UTC),
            )
        }

        val outcomes = services
            .zip(listOf("Ann", "Bob"))
            .map { (service, owner) ->
                CompletableFuture.supplyAsync {
                    runCatching { service.openAccount(OpenAccount(key(), owner, sgd("100.00"))) }
                }
            }
            .map { it.get(10, SECONDS) }

        val winner = outcomes.single { it.isSuccess }.getOrThrow().getOrFail()
        assertIs<IllegalStateException>(outcomes.single { it.isFailure }.exceptionOrNull())
        val number = AccountNumber.fromSequence(1)
        assertFalse(bank.accountRepository.isLocked(number), "the losing insert must release its lock")
        assertEquals(winner, bank.accountRepository.find(number))
        assertEquals(1, bank.service.transactionsOf(number).getOrFail().size)
        bank.assertBalanceMatchesHistory(number)
    }
}
