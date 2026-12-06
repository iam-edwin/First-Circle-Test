package bank.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

data class Money(val amountInMinorUnits: Long, val currency: Currency) : Comparable<Money> {
    init {
        require(amountInMinorUnits >= 0) { "Amount must not be negative: $amountInMinorUnits" }
        require(currency.defaultFractionDigits >= 0) { "Currency ${currency.currencyCode} has no minor units" }
    }

    val isPositive: Boolean get() = amountInMinorUnits > 0

    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        return Money(Math.addExact(amountInMinorUnits, other.amountInMinorUnits), currency)
    }

    /** The sum, or null if it would exceed [Long.MAX_VALUE] minor units (a balance limit callers can react to). */
    fun plusOrNull(other: Money): Money? {
        requireSameCurrency(other)
        return if (amountInMinorUnits > Long.MAX_VALUE - other.amountInMinorUnits) null else plus(other)
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        return Money(Math.subtractExact(amountInMinorUnits, other.amountInMinorUnits), currency)
    }

    override fun compareTo(other: Money): Int {
        requireSameCurrency(other)
        return amountInMinorUnits.compareTo(other.amountInMinorUnits)
    }

    override fun toString(): String = "${currency.currencyCode} ${BigDecimal.valueOf(
        amountInMinorUnits,
        currency.defaultFractionDigits,
    ).toPlainString()}"

    private fun requireSameCurrency(other: Money) = require(currency == other.currency) {
        "Currency mismatch: ${currency.currencyCode} vs ${other.currency.currencyCode}"
    }

    companion object {
        private const val MAX_INTEGER_DIGITS = 19

        fun of(amount: BigDecimal, currency: Currency): Money {
            val minorUnits = try {
                // stripTrailingZeros() can itself overflow the scale (e.g. 100E+2147483647), so it runs
                // inside the try. The digit checks are cheap and run before setScale, which can take
                // seconds on an extreme exponent. precision - scale is computed in Long defensively;
                // inputs that would overflow Int are also rejected by setScale.
                val normalized = amount.stripTrailingZeros()
                require(normalized.scale() <= currency.defaultFractionDigits) {
                    "Amount $amount cannot be represented exactly in ${currency.currencyCode} minor units"
                }
                require(normalized.precision().toLong() - normalized.scale() <= MAX_INTEGER_DIGITS) {
                    "Amount $amount is too large for ${currency.currencyCode} minor units"
                }
                amount.setScale(
                    currency.defaultFractionDigits,
                    RoundingMode.UNNECESSARY,
                ).unscaledValue().longValueExact()
            } catch (e: ArithmeticException) {
                throw IllegalArgumentException(
                    "Amount $amount cannot be represented exactly in ${currency.currencyCode} minor units",
                    e,
                )
            }
            return Money(minorUnits, currency)
        }

        fun zero(currency: Currency): Money = Money(0, currency)
    }
}
