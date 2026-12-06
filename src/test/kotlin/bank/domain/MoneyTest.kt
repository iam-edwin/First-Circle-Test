package bank.domain

import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Duration
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MoneyTest {
    private val sgd = Currency.getInstance("SGD")
    private val jpy = Currency.getInstance("JPY")
    private val usd = Currency.getInstance("USD")
    private val kwd = Currency.getInstance("KWD")

    @Test fun `negative amount is rejected`() {
        assertFailsWith<IllegalArgumentException> { Money(-1, sgd) }
    }

    @Test fun `zero is allowed but not positive`() {
        assertFalse(Money(0, sgd).isPositive)
        assertTrue(Money(1, sgd).isPositive)
    }

    @Test fun `currency without minor units is rejected`() {
        assertFailsWith<IllegalArgumentException> { Money(1, Currency.getInstance("XAU")) }
    }

    @Test fun `converts SGD`() = assertEquals(Money(2345, sgd), Money.of(BigDecimal("23.45"), sgd))

    @Test fun `fewer decimals are padded`() = assertEquals(Money(2340, sgd), Money.of(BigDecimal("23.4"), sgd))

    @Test fun `trailing zeros are exact and accepted`() = assertEquals(
        Money(2345, sgd),
        Money.of(BigDecimal("23.450"), sgd),
    )

    @Test fun `scientific notation is just a value`() = assertEquals(
        Money(100000, sgd),
        Money.of(BigDecimal("1E+3"), sgd),
    )

    @Test fun `JPY has no decimals`() = assertEquals(Money(1500, jpy), Money.of(BigDecimal("1500"), jpy))

    @Test fun `JPY accepts Long MAX_VALUE yen, one more is rejected`() {
        assertEquals(Money(Long.MAX_VALUE, jpy), Money.of(BigDecimal("9223372036854775807"), jpy))
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("9223372036854775808"), jpy) }
    }

    @Test fun `KWD has three decimals`() = assertEquals(Money(1234, kwd), Money.of(BigDecimal("1.234"), kwd))

    @Test fun `amounts needing rounding are rejected, not rounded`() {
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("23.456"), sgd) }
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("100.5"), jpy) }
    }

    @Test fun `negative and out-of-range amounts are rejected`() {
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("-0.01"), sgd) }
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("99999999999999999999"), sgd) }
    }

    @Test fun `largest representable amount is accepted, one minor unit more is rejected`() {
        assertEquals(Money(Long.MAX_VALUE, usd), Money.of(BigDecimal("92233720368547758.07"), usd))
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("92233720368547758.08"), usd) }
    }

    @Test fun `KWD rejects a fourth decimal`() {
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("1.2345"), kwd) }
    }

    @Test fun `zero`() = assertEquals(Money(0, sgd), Money.zero(sgd))

    @Test fun `adds and subtracts`() {
        assertEquals(Money(300, sgd), Money(100, sgd) + Money(200, sgd))
        assertEquals(Money(50, sgd), Money(100, sgd) - Money(50, sgd))
    }

    @Test fun `mixing currencies throws`() {
        assertFailsWith<IllegalArgumentException> { Money(1, sgd) + Money(1, usd) }
    }

    @Test fun `overflow throws ArithmeticException`() {
        assertFailsWith<ArithmeticException> { Money(Long.MAX_VALUE, sgd) + Money(1, sgd) }
    }

    @Test fun `plusOrNull returns the sum, or null when it would overflow`() {
        assertEquals(Money(Long.MAX_VALUE, sgd), Money(Long.MAX_VALUE - 1, sgd).plusOrNull(Money(1, sgd)))
        assertNull(Money(Long.MAX_VALUE, sgd).plusOrNull(Money(1, sgd)))
    }

    @Test fun `negative result throws`() {
        assertFailsWith<IllegalArgumentException> { Money(1, sgd) - Money(2, sgd) }
    }

    @Test fun `compares same currency`() {
        assertTrue(Money(1, sgd) < Money(2, sgd))
        assertFailsWith<IllegalArgumentException> { Money(1, sgd).compareTo(Money(1, usd)) }
    }

    @Test fun `formats`() {
        assertEquals("SGD 23.45", Money(2345, sgd).toString())
        assertEquals("SGD 0.05", Money(5, sgd).toString())
        assertEquals("JPY 1500", Money(1500, jpy).toString())
        assertEquals("KWD 1.234", Money(1234, kwd).toString())
    }

    @Test fun `huge positive exponent is rejected quickly`() {
        assertTimeoutPreemptively(Duration.ofSeconds(1)) {
            assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("1E+100000000"), sgd) }
        }
    }

    @Test fun `huge negative exponent is rejected quickly`() {
        assertTimeoutPreemptively(Duration.ofSeconds(1)) {
            assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("1E-100000000"), sgd) }
        }
    }

    @Test fun `exponents at the edge of the int range are rejected as bad input`() {
        // stripTrailingZeros() overflows the scale for the first two; the third would overflow
        // precision - scale in Int arithmetic. All must surface as IllegalArgumentException, never as
        // ArithmeticException.
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("100E+2147483647"), sgd) }
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal(BigInteger.TEN, Int.MIN_VALUE), sgd) }
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal(BigInteger.ONE, Int.MIN_VALUE + 1), sgd) }
    }
}
