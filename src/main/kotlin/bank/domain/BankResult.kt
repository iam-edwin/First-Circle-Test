package bank.domain

import java.util.Currency

sealed interface BankResult<out T> {
    data class Success<T>(val value: T) : BankResult<T>
    data class Failure(val error: BankError) : BankResult<Nothing>
}

sealed interface BankError {
    data class AccountNotFound(val number: AccountNumber) : BankError
    data class InsufficientFunds(val number: AccountNumber, val balance: Money, val requested: Money) : BankError

    /** Crediting [requested] would push [balance] past [Long.MAX_VALUE] minor units. */
    data class BalanceLimitExceeded(val number: AccountNumber, val balance: Money, val requested: Money) : BankError
    data class CurrencyMismatch(val expected: Currency, val actual: Currency) : BankError
    data object SameAccountTransfer : BankError
    data class IdempotencyConflict(val key: IdempotencyKey) : BankError
    data class RequestInProgress(val key: IdempotencyKey) : BankError
}
