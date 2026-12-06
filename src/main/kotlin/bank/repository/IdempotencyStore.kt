package bank.repository

import bank.domain.BankCommand
import bank.domain.BankResult
import bank.domain.IdempotencyKey

interface IdempotencyStore {
    fun reserve(key: IdempotencyKey, command: BankCommand): Reservation   // atomic
    fun complete(key: IdempotencyKey, result: BankResult<*>)
    fun release(key: IdempotencyKey)
}

sealed interface Reservation {
    data object Reserved : Reservation
    data class Replay(val result: BankResult<*>) : Reservation
    data object Conflict : Reservation
    data object InProgress : Reservation
}
