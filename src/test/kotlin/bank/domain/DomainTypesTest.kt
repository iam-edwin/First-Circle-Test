package bank.domain

import java.time.Instant
import java.util.Currency
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import bank.domain.TransactionType.DEPOSIT
import bank.domain.TransactionType.TRANSFER
import bank.domain.TransactionType.WITHDRAWAL

class DomainTypesTest {
    private val SGD = Currency.getInstance("SGD")
    private val T0 = Instant.parse("2026-01-01T00:00:00Z")
    private val A = AccountNumber.fromSequence(1)
    private val B = AccountNumber.fromSequence(2)
    private val K = IdempotencyKey("k")

    @Test fun `idempotency key must be non-blank and at most 255 chars`() {
        assertFailsWith<IllegalArgumentException> { IdempotencyKey("") }
        assertFailsWith<IllegalArgumentException> { IdempotencyKey("  ") }
        assertFailsWith<IllegalArgumentException> { IdempotencyKey("k".repeat(256)) }
        assertEquals("k".repeat(255), IdempotencyKey("k".repeat(255)).value)
    }

    @Test fun `account currency comes from its balance`() =
        assertEquals(SGD, Account(AccountNumber.fromSequence(1), "Ann", Money(0, SGD), T0).currency)

    @Test fun `account owner name must be non-blank`() {
        assertFailsWith<IllegalArgumentException> { Account(AccountNumber.fromSequence(1), " ", Money(0, SGD), T0) }
    }

    private fun tx(type: TransactionType, from: AccountNumber?, to: AccountNumber?, amount: Money = Money(100, SGD)) =
        Transaction(TransactionId(UUID(0, 1)), IdempotencyKey("k"), type, from, to, amount, T0)

    @Test fun `deposit has only to, withdrawal only from, transfer both and distinct`() {
        assertEquals(A, tx(DEPOSIT, from = null, to = A).to)
        assertEquals(A, tx(WITHDRAWAL, from = A, to = null).from)
        val transfer = tx(TRANSFER, from = A, to = B)
        assertEquals(A to B, transfer.from to transfer.to)
        assertFailsWith<IllegalArgumentException> { tx(DEPOSIT, from = A, to = A) }
        assertFailsWith<IllegalArgumentException> { tx(WITHDRAWAL, from = null, to = A) }
        assertFailsWith<IllegalArgumentException> { tx(TRANSFER, from = A, to = null) }
        assertFailsWith<IllegalArgumentException> { tx(TRANSFER, from = A, to = A) }
    }

    @Test fun `transaction amount must be positive`() {
        assertFailsWith<IllegalArgumentException> { tx(DEPOSIT, null, A, amount = Money(0, SGD)) }
    }

    @Test fun `commands require positive amounts`() {
        val zero = Money(0, SGD)
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, "Ann", zero) }
        assertFailsWith<IllegalArgumentException> { Deposit(K, A, zero) }
        assertFailsWith<IllegalArgumentException> { Withdraw(K, A, zero) }
        assertFailsWith<IllegalArgumentException> { Transfer(K, A, B, zero) }
    }

    @Test fun `open account requires a non-blank owner`() {
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, "   ", Money(100, SGD)) }
    }

    @Test fun `owner name is at most 140 characters`() {
        assertEquals("A".repeat(140), OpenAccount(K, "A".repeat(140), Money(100, SGD)).ownerName)
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, "A".repeat(141), Money(100, SGD)) }
        assertFailsWith<IllegalArgumentException> { Account(A, "A".repeat(141), Money(0, SGD), T0) }
    }

    @Test fun `owner name rejects control characters`() {
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, "Ann\u0000", Money(100, SGD)) }
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, "Ann\nLee", Money(100, SGD)) }
        assertFailsWith<IllegalArgumentException> { Account(A, "Ann\tLee", Money(0, SGD), T0) }
    }

    @Test fun `owner name rejects leading or trailing whitespace`() {
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, " Ann", Money(100, SGD)) }
        assertFailsWith<IllegalArgumentException> { OpenAccount(K, "Ann ", Money(100, SGD)) }
        assertEquals("Ann Lee", OpenAccount(K, "Ann Lee", Money(100, SGD)).ownerName)
    }

    @Test fun `transfer to same account is constructible (rejected later as a business error)`() {
        val t = Transfer(K, A, A, Money(1, SGD))
        assertEquals(t.from, t.to)
    }

    @Test fun `commands with equal fields are equal (they are the idempotency fingerprint)`() =
        assertEquals(Deposit(K, A, Money(1, SGD)), Deposit(K, A, Money(1, SGD)))
}
