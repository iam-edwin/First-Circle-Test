package bank.domain

import java.math.BigDecimal
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoneyTest {
    private val sgd = Currency.getInstance("SGD")
    private val jpy = Currency.getInstance("JPY")
    private val kwd = Currency.getInstance("KWD")

    @Test fun `negative amount is rejected`() { assertFailsWith<IllegalArgumentException> { Money(-1, sgd) } }

    @Test fun `zero is allowed but not positive`() {
        assertFalse(Money(0, sgd).isPositive)
        assertTrue(Money(1, sgd).isPositive)
    }

    @Test fun `currency without minor units is rejected`() {
        assertFailsWith<IllegalArgumentException> { Money(1, Currency.getInstance("XAU")) }
    }

    @Test fun `converts SGD`() = assertEquals(Money(2345, sgd), Money.of(BigDecimal("23.45"), sgd))
    @Test fun `fewer decimals are padded`() = assertEquals(Money(2340, sgd), Money.of(BigDecimal("23.4"), sgd))
    @Test fun `trailing zeros are exact and accepted`() = assertEquals(Money(2345, sgd), Money.of(BigDecimal("23.450"), sgd))
    @Test fun `scientific notation is just a value`() = assertEquals(Money(100000, sgd), Money.of(BigDecimal("1E+3"), sgd))
    @Test fun `JPY has no decimals`() = assertEquals(Money(1500, jpy), Money.of(BigDecimal("1500"), jpy))
    @Test fun `KWD has three decimals`() = assertEquals(Money(1234, kwd), Money.of(BigDecimal("1.234"), kwd))

    @Test fun `amounts needing rounding are rejected, not rounded`() {
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("23.456"), sgd) }
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("100.5"), jpy) }
    }

    @Test fun `negative and out-of-range amounts are rejected`() {
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("-0.01"), sgd) }
        assertFailsWith<IllegalArgumentException> { Money.of(BigDecimal("99999999999999999999"), sgd) }
    }

    @Test fun `zero`() = assertEquals(Money(0, sgd), Money.zero(sgd))
}
