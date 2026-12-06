package bank.service

import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Money
import bank.domain.Transaction
import bank.domain.Transfer
import bank.domain.Withdraw
import org.junit.jupiter.api.RepeatedTest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class ConcurrencyTest {
    @RepeatedTest(20)
    fun `concurrent withdrawals never overdraw`() {
        val bank = TestBank()
        val a = bank.open(deposit = sgd("100.00"))
        val successes = AtomicInteger()
        runConcurrently(50) {
            if (bank.service.withdraw(
                    Withdraw(key(), a.number, sgd("10.00")),
                ) is BankResult.Success
            ) {
                successes.incrementAndGet()
            }
        }

        assertEquals(10, successes.get())
        assertEquals(sgd("0.00"), bank.service.balanceOf(a.number).getOrFail())
        bank.assertBalanceMatchesHistory(a.number)
    }

    @Test fun `random concurrent transfers conserve total money`() {
        val bank = TestBank()
        val accs = List(5) { bank.open(deposit = sgd("1000.00")) }.map { it.number }
        val successes = AtomicInteger()
        runConcurrently(16) {
            repeat(500) {
                val (f, t) = accs.shuffled().take(2)
                if (bank.service.transfer(
                        Transfer(key(), f, t, Money((1L..5000L).random(), SGD)),
                    ) is BankResult.Success
                ) {
                    successes.incrementAndGet()
                }
            }
        }

        assertTrue(successes.get() > 0, "conservation is only meaningful if money actually moved")
        assertEquals(sgd("5000.00"), accs.map { bank.service.balanceOf(it).getOrFail() }.reduce(Money::plus))
        accs.forEach { bank.assertBalanceMatchesHistory(it) }
    }

    @RepeatedTest(20)
    fun `same key submitted concurrently moves money once`() {
        val bank = TestBank()
        val a = bank.open()
        val cmd = Withdraw(key(), a.number, sgd("10.00"))
        val results = ConcurrentLinkedQueue<BankResult<Transaction>>()
        runConcurrently(20) { results += bank.service.withdraw(cmd) }
        val success = results.filterIsInstance<BankResult.Success<Transaction>>().distinct().single()

        assertTrue(results.all { it == success || it == BankResult.Failure(BankError.RequestInProgress(cmd.key)) })
        assertEquals(sgd("90.00"), bank.service.balanceOf(a.number).getOrFail())
        bank.assertBalanceMatchesHistory(a.number)
    }

    @Test fun `opposing transfers do not deadlock`() {
        val bank = TestBank()
        val a = bank.open(deposit = sgd("1000000.00")).number
        val b = bank.open(deposit = sgd("1000000.00")).number
        val successes = AtomicInteger()
        runConcurrently(16, timeoutSeconds = 10) { i ->
            repeat(1000) {
                val transfer = if (i % 2 ==
                    0
                ) {
                    Transfer(key(), a, b, sgd("0.01"))
                } else {
                    Transfer(key(), b, a, sgd("0.01"))
                }
                if (bank.service.transfer(transfer) is BankResult.Success) successes.incrementAndGet()
            }
        }

        assertEquals(16_000, successes.get())
        assertEquals(sgd("2000000.00"), bank.service.balanceOf(a).getOrFail() + bank.service.balanceOf(b).getOrFail())
        bank.assertBalanceMatchesHistory(a)
        bank.assertBalanceMatchesHistory(b)
    }

    /**
     * Runs [task] on [threads] daemon threads that all start together on one latch.
     * Fails if they don't all finish within [timeoutSeconds]; rethrows the first task exception.
     */
    private fun runConcurrently(threads: Int, timeoutSeconds: Long = 10, task: (threadIndex: Int) -> Unit) {
        val pool = Executors.newFixedThreadPool(threads) { r -> Thread(r).apply { isDaemon = true } }
        try {
            val start = CountDownLatch(1)
            val done = CountDownLatch(threads)
            val firstError = AtomicReference<Throwable?>()
            repeat(threads) { i ->
                pool.execute {
                    try {
                        start.await()
                        task(i)
                    } catch (t: Throwable) {
                        firstError.compareAndSet(null, t)
                    } finally {
                        done.countDown()
                    }
                }
            }
            start.countDown()
            if (!done.await(timeoutSeconds, TimeUnit.SECONDS)) {
                fail("Concurrent tasks did not finish within $timeoutSeconds s (deadlock?)")
            }
            firstError.get()?.let { throw it }
        } finally {
            pool.shutdownNow()
        }
    }
}
