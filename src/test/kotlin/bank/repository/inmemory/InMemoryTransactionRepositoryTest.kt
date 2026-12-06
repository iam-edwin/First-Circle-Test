package bank.repository.inmemory

import bank.domain.AccountNumber
import bank.domain.IdempotencyKey
import bank.domain.Money
import bank.domain.Transaction
import bank.domain.TransactionId
import bank.domain.TransactionType
import java.time.Instant
import java.util.Currency
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class InMemoryTransactionRepositoryTest {
    private val SGD = Currency.getInstance("SGD")
    private val A = AccountNumber.fromSequence(1)
    private val B = AccountNumber.fromSequence(2)
    private val transactionRepository = InMemoryTransactionRepository()
    private var seq = 0L

    private fun tx(type: TransactionType, from: AccountNumber?, to: AccountNumber?) =
        Transaction(
            TransactionId(UUID(0, ++seq)),
            IdempotencyKey("k$seq"),
            type,
            from,
            to,
            Money(100, SGD),
            Instant.parse("2026-01-01T00:00:00Z"),
        )

    private fun transfer(from: AccountNumber, to: AccountNumber) = tx(TransactionType.TRANSFER, from, to)
    private fun deposit(to: AccountNumber) = tx(TransactionType.DEPOSIT, null, to)
    private fun withdrawal(from: AccountNumber) = tx(TransactionType.WITHDRAWAL, from, null)

    @Test fun `transfer appears in both histories`() {
        transactionRepository.append(transfer(A, B))

        assertEquals(1, transactionRepository.findByAccount(A).size)
        assertEquals(1, transactionRepository.findByAccount(B).size)
    }
    @Test fun `history is in append order`() {
        val t1 = deposit(A)
        val t2 = withdrawal(A)
        transactionRepository.append(t1)
        transactionRepository.append(t2)

        assertEquals(listOf(t1, t2), transactionRepository.findByAccount(A))
    }
    @Test fun `unknown account has empty history`() = assertEquals(emptyList(), transactionRepository.findByAccount(A))
}
