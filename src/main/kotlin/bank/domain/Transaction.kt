package bank.domain

import java.time.Instant

enum class TransactionType { DEPOSIT, WITHDRAWAL, TRANSFER }

data class Transaction(
    val id: TransactionId,
    val idempotencyKey: IdempotencyKey,
    val type: TransactionType,
    val from: AccountNumber?,
    val to: AccountNumber?,
    val amount: Money,
    val occurredAt: Instant,
) {
    init {
        require(amount.isPositive) { "Transaction amount must be positive: $amount" }
        when (type) {
            TransactionType.DEPOSIT -> require(from == null && to != null) { "DEPOSIT requires only 'to'" }

            TransactionType.WITHDRAWAL -> require(from != null && to == null) { "WITHDRAWAL requires only 'from'" }

            TransactionType.TRANSFER -> {
                require(from != null && to != null) { "TRANSFER requires 'from' and 'to'" }
                require(from != to) { "TRANSFER requires distinct accounts" }
            }
        }
    }
}
