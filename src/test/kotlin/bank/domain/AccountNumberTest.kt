package bank.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AccountNumberTest {
    @Test fun `valid Luhn number is accepted`() {
        assertEquals("1234567897", AccountNumber("1234567897").value)
        assertEquals("0000000018", AccountNumber("0000000018").value)
    }

    @Test fun `wrong check digit is rejected`() {
        assertFailsWith<IllegalArgumentException> { AccountNumber("1234567890") }
    }

    @Test fun `wrong length or non-digits are rejected`() {
        listOf("", "123456789", "12345678970", "12345678a7").forEach {
            assertFailsWith<IllegalArgumentException>(it) { AccountNumber(it) }
        }
    }

    @Test fun `fromSequence pads and appends check digit`() {
        assertEquals(AccountNumber("0000000018"), AccountNumber.fromSequence(1))
        assertEquals(AccountNumber("1234567897"), AccountNumber.fromSequence(123_456_789))
    }

    @Test fun `fromSequence rejects out of range`() {
        listOf(0L, 1_000_000_000L).forEach {
            assertFailsWith<IllegalArgumentException> { AccountNumber.fromSequence(it) }
        }
    }

    @Test fun `orders by value`() = assertTrue(AccountNumber.fromSequence(1) < AccountNumber.fromSequence(2))
}
