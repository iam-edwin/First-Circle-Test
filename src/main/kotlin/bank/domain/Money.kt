package bank.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

data class Money(val amountInMinorUnits: Long, val currency: Currency) {
    init {
        require(amountInMinorUnits >= 0) { "Amount must not be negative: $amountInMinorUnits" }
        require(currency.defaultFractionDigits >= 0) { "Currency ${currency.currencyCode} has no minor units" }
    }

    val isPositive: Boolean get() = amountInMinorUnits > 0

    companion object {
        fun of(amount: BigDecimal, currency: Currency): Money {
            val minorUnits = try {
                amount.setScale(currency.defaultFractionDigits, RoundingMode.UNNECESSARY).unscaledValue().longValueExact()
            } catch (e: ArithmeticException) {
                throw IllegalArgumentException(
                    "Amount $amount cannot be represented exactly in ${currency.currencyCode} minor units", e,
                )
            }
            return Money(minorUnits, currency)
        }

        fun zero(currency: Currency): Money = Money(0, currency)
    }
}
