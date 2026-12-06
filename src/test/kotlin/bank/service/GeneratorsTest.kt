package bank.service

import bank.domain.AccountNumber
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class GeneratorsTest {
    @Test fun `generates consecutive valid numbers`() {
        val accountNumberGenerator = SequentialAccountNumberGenerator()
        assertEquals(
            listOf(AccountNumber.fromSequence(1), AccountNumber.fromSequence(2)),
            listOf(accountNumberGenerator.next(), accountNumberGenerator.next()),
        )
    }

    @Test fun `is unique across threads`() {
        val accountNumberGenerator = SequentialAccountNumberGenerator()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val numbers = (1..1000).map { pool.submit(Callable { accountNumberGenerator.next() }) }.map { it.get() }
            assertEquals(1000, numbers.toSet().size)
        } finally {
            pool.shutdown()
        }
    }

    @Test fun `random transaction ids are distinct`() {
        val transactionIdGenerator = RandomTransactionIdGenerator()
        assertNotEquals(transactionIdGenerator.next(), transactionIdGenerator.next())
    }
}
