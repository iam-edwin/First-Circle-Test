package bank.repository.inmemory

import bank.domain.AccountNumber
import bank.domain.BankResult
import bank.domain.Deposit
import bank.domain.IdempotencyKey
import bank.domain.Money
import bank.repository.Reservation
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class InMemoryIdempotencyStoreTest {
    private val SGD = Currency.getInstance("SGD")
    private val A = AccountNumber.fromSequence(1)
    private val K = IdempotencyKey("k")
    private val idempotencyStore = InMemoryIdempotencyStore()
    private val cmd = Deposit(K, A, Money(100, SGD))
    private val other = Deposit(K, A, Money(200, SGD))
    private val ok = BankResult.Success("done")

    @Test fun `first reservation is Reserved`() = assertEquals(Reservation.Reserved, idempotencyStore.reserve(K, cmd))
    @Test fun `same command while in progress is InProgress`() {
        idempotencyStore.reserve(K, cmd)

        assertEquals(Reservation.InProgress, idempotencyStore.reserve(K, cmd))
    }
    @Test fun `different command while in progress is Conflict`() {
        idempotencyStore.reserve(K, cmd)

        assertEquals(Reservation.Conflict, idempotencyStore.reserve(K, other))
    }
    @Test fun `after complete same command replays`() {
        idempotencyStore.reserve(K, cmd)
        idempotencyStore.complete(K, ok)

        assertEquals(Reservation.Replay(ok), idempotencyStore.reserve(K, cmd))
    }
    @Test fun `after complete different command conflicts`() {
        idempotencyStore.reserve(K, cmd)
        idempotencyStore.complete(K, ok)

        assertEquals(Reservation.Conflict, idempotencyStore.reserve(K, other))
    }
    @Test fun `release allows a fresh reservation`() {
        idempotencyStore.reserve(K, cmd)
        idempotencyStore.release(K)

        assertEquals(Reservation.Reserved, idempotencyStore.reserve(K, cmd))
    }
    @Test fun `complete without reservation throws`() {
        assertFailsWith<IllegalStateException> { idempotencyStore.complete(K, ok) }
    }

    @Test fun `release after complete keeps the recorded answer`() {
        idempotencyStore.reserve(K, cmd)
        idempotencyStore.complete(K, ok)

        idempotencyStore.release(K)

        assertEquals(Reservation.Replay(ok), idempotencyStore.reserve(K, cmd))
    }
}
