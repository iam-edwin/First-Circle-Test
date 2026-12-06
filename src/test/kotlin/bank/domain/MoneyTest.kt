package bank.domain

import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoneyTest {
    private val sgd = Currency.getInstance("SGD")

    @Test fun `negative amount is rejected`() { assertFailsWith<IllegalArgumentException> { Money(-1, sgd) } }

    @Test fun `zero is allowed but not positive`() {
        assertFalse(Money(0, sgd).isPositive)
        assertTrue(Money(1, sgd).isPositive)
    }

    @Test fun `currency without minor units is rejected`() {
        assertFailsWith<IllegalArgumentException> { Money(1, Currency.getInstance("XAU")) }
    }
}
