package bank.service

import bank.domain.AccountNumber
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class GeneratorsTest {
    @Test fun `generates consecutive valid numbers`() {
        val gen = SequentialAccountNumberGenerator()
        assertEquals(listOf(AccountNumber.fromSequence(1), AccountNumber.fromSequence(2)), listOf(gen.next(), gen.next()))
    }

    @Test fun `is unique across threads`() {
        val gen = SequentialAccountNumberGenerator()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val numbers = (1..1000).map { pool.submit(Callable { gen.next() }) }.map { it.get() }
            assertEquals(1000, numbers.toSet().size)
        } finally {
            pool.shutdown()
        }
    }

    @Test fun `random transaction ids are distinct`() {
        val g = RandomTransactionIdGenerator()
        assertNotEquals(g.next(), g.next())
    }
}
