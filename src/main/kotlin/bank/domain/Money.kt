package bank.domain

import java.util.Currency

data class Money(val amountInMinorUnits: Long, val currency: Currency) {
    init {
        require(amountInMinorUnits >= 0) { "Amount must not be negative: $amountInMinorUnits" }
        require(currency.defaultFractionDigits >= 0) { "Currency ${currency.currencyCode} has no minor units" }
    }

    val isPositive: Boolean get() = amountInMinorUnits > 0
}
