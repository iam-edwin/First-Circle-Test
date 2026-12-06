package bank.repository.inmemory

import bank.domain.BankCommand
import bank.domain.BankResult
import bank.domain.IdempotencyKey
import bank.repository.IdempotencyStore
import bank.repository.Reservation
import java.util.concurrent.ConcurrentHashMap

class InMemoryIdempotencyStore : IdempotencyStore {
    private sealed interface Entry {
        val command: BankCommand
    }

    private data class InProgress(override val command: BankCommand) : Entry
    private data class Completed(override val command: BankCommand, val result: BankResult<*>) : Entry

    private val entries = ConcurrentHashMap<IdempotencyKey, Entry>()

    override fun reserve(key: IdempotencyKey, command: BankCommand): Reservation {
        var outcome: Reservation = Reservation.Reserved
        entries.compute(key) { _, existing ->
            when {
                existing == null -> {
                    outcome = Reservation.Reserved
                    InProgress(command)
                }

                existing.command != command -> {
                    outcome = Reservation.Conflict
                    existing
                }

                existing is Completed -> {
                    outcome = Reservation.Replay(existing.result)
                    existing
                }

                else -> {
                    outcome = Reservation.InProgress
                    existing
                }
            }
        }
        return outcome
    }

    override fun complete(key: IdempotencyKey, result: BankResult<*>) {
        entries.compute(key) { _, existing ->
            check(existing is InProgress) { "No reservation in progress for key $key" }
            Completed(existing.command, result)
        }
    }

    override fun release(key: IdempotencyKey) {
        entries.computeIfPresent(key) { _, existing -> if (existing is InProgress) null else existing }
    }
}
