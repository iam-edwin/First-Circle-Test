package bank.service

import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Transfer
import bank.domain.TransactionType.TRANSFER
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransferTest {
    private val bank = TestBank()

    @Test fun `moves money and records one TRANSFER in both histories`() {
        val a = bank.open(deposit = sgd("100.00")); val b = bank.open(deposit = sgd("10.00"))
        val tx = bank.service.transfer(Transfer(key(), a.number, b.number, sgd("40.00"))).getOrFail()
        assertEquals(TRANSFER, tx.type)
        assertEquals(sgd("60.00"), bank.service.balanceOf(a.number).getOrFail()); assertEquals(sgd("50.00"), bank.service.balanceOf(b.number).getOrFail())
        assertTrue(tx in bank.service.transactionsOf(a.number).getOrFail()); assertTrue(tx in bank.service.transactionsOf(b.number).getOrFail())
        bank.assertBalanceMatchesHistory(a.number); bank.assertBalanceMatchesHistory(b.number)
    }

    @Test fun `insufficient funds changes neither account`() {
        val a = bank.open(deposit = sgd("30.00")); val b = bank.open(deposit = sgd("10.00"))
        assertEquals(
            BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("30.00"), sgd("40.00"))),
            bank.service.transfer(Transfer(key(), a.number, b.number, sgd("40.00"))),
        )
        assertEquals(sgd("30.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("10.00"), bank.service.balanceOf(b.number).getOrFail())
    }
}
