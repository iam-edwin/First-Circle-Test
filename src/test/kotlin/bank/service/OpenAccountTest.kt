package bank.service

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.OpenAccount
import bank.domain.Transaction
import bank.domain.TransactionId
import bank.domain.TransactionType.DEPOSIT
import bank.repository.inmemory.InMemoryIdempotencyStore
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class OpenAccountTest {
    private val bank = TestBank()

    @Test fun `opens with initial deposit as balance`() {
        val k = key()
        val acc = bank.service.openAccount(OpenAccount(k, "Ann", sgd("100.00"))).getOrFail()
        assertEquals(Account(AccountNumber.fromSequence(1), "Ann", sgd("100.00"), T0), acc)
    }

    @Test fun `records the initial deposit as a DEPOSIT transaction`() {
        val k = key()
        val acc = bank.service.openAccount(OpenAccount(k, "Ann", sgd("100.00"))).getOrFail()
        assertEquals(
            listOf(Transaction(TransactionId(UUID(0, 1)), k, DEPOSIT, null, acc.number, sgd("100.00"), T0)),
            bank.service.transactionsOf(acc.number).getOrFail(),
        )
        bank.assertBalanceMatchesHistory(acc.number)
    }

    @Test fun `each account gets a distinct number`() = assertNotEquals(bank.open().number, bank.open().number)

    @Test fun `duplicate account number fails before any write`() {
        val second = BankService(
            bank.unitOfWork, bank.accountRepository, bank.transactionRepository, InMemoryIdempotencyStore(),
            SequentialAccountNumberGenerator(), SequentialTransactionIdGenerator(), Clock.fixed(T0, ZoneOffset.UTC),
        )
        val first = bank.open(deposit = sgd("100.00"))

        assertFailsWith<IllegalStateException> {
            second.openAccount(OpenAccount(key(), "Bob", sgd("50.00")))
        }

        assertEquals(sgd("100.00"), bank.service.balanceOf(first.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(first.number).getOrFail().size)
    }
}
