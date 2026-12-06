package bank.domain

import java.time.Instant
import java.util.Currency

data class Account(val number: AccountNumber, val ownerName: String, val balance: Money, val openedAt: Instant) {
    init {
        require(ownerName.isNotBlank()) { "Owner name must not be blank" }
    }

    val currency: Currency get() = balance.currency
}
