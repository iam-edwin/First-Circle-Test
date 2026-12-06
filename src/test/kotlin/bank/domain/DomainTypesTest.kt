package bank.domain

import java.time.Instant
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DomainTypesTest {
    private val SGD = Currency.getInstance("SGD")
    private val T0 = Instant.parse("2026-01-01T00:00:00Z")

    @Test fun `idempotency key must be non-blank and at most 255 chars`() {
        assertFailsWith<IllegalArgumentException> { IdempotencyKey("  ") }
        assertFailsWith<IllegalArgumentException> { IdempotencyKey("k".repeat(256)) }
        assertEquals("k".repeat(255), IdempotencyKey("k".repeat(255)).value)
    }

    @Test fun `account currency comes from its balance`() =
        assertEquals(SGD, Account(AccountNumber.fromSequence(1), "Ann", Money(0, SGD), T0).currency)

    @Test fun `account owner name must be non-blank`() {
        assertFailsWith<IllegalArgumentException> { Account(AccountNumber.fromSequence(1), " ", Money(0, SGD), T0) }
    }
}
