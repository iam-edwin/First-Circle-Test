package bank.domain

import java.util.UUID

@JvmInline
value class TransactionId(val value: UUID)

@JvmInline
value class IdempotencyKey(val value: String) {
    init {
        require(value.isNotBlank()) { "Idempotency key must not be blank" }
        require(value.length <= 255) { "Idempotency key must be at most 255 chars: ${value.length}" }
    }
}
