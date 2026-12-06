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
    private val store = InMemoryIdempotencyStore()
    private val cmd = Deposit(K, A, Money(100, SGD))
    private val other = Deposit(K, A, Money(200, SGD))
    private val ok = BankResult.Success("done")

    @Test fun `first reservation is Reserved`() = assertEquals(Reservation.Reserved, store.reserve(K, cmd))
    @Test fun `same command while in progress is InProgress`() {
        store.reserve(K, cmd)

        assertEquals(Reservation.InProgress, store.reserve(K, cmd))
    }
    @Test fun `different command while in progress is Conflict`() {
        store.reserve(K, cmd)

        assertEquals(Reservation.Conflict, store.reserve(K, other))
    }
    @Test fun `after complete same command replays`() {
        store.reserve(K, cmd)
        store.complete(K, ok)

        assertEquals(Reservation.Replay(ok), store.reserve(K, cmd))
    }
    @Test fun `after complete different command conflicts`() {
        store.reserve(K, cmd)
        store.complete(K, ok)

        assertEquals(Reservation.Conflict, store.reserve(K, other))
    }
    @Test fun `release allows a fresh reservation`() {
        store.reserve(K, cmd)
        store.release(K)

        assertEquals(Reservation.Reserved, store.reserve(K, cmd))
    }
    @Test fun `complete without reservation throws`() { assertFailsWith<IllegalStateException> { store.complete(K, ok) } }

    @Test fun `release after complete keeps the recorded answer`() {
        store.reserve(K, cmd)
        store.complete(K, ok)

        store.release(K)

        assertEquals(Reservation.Replay(ok), store.reserve(K, cmd))
    }
}
