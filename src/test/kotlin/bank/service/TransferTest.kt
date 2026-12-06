package bank.service

import bank.domain.AccountNumber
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
        val a = bank.open(deposit = sgd("100.00"))
        val b = bank.open(deposit = sgd("10.00"))
        val tx = bank.service.transfer(Transfer(key(), a.number, b.number, sgd("40.00"))).getOrFail()

        assertEquals(TRANSFER, tx.type)
        assertEquals(sgd("60.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("50.00"), bank.service.balanceOf(b.number).getOrFail())
        assertTrue(tx in bank.service.transactionsOf(a.number).getOrFail())
        assertTrue(tx in bank.service.transactionsOf(b.number).getOrFail())
        bank.assertBalanceMatchesHistory(a.number)
        bank.assertBalanceMatchesHistory(b.number)
    }

    @Test fun `insufficient funds changes neither account`() {
        val a = bank.open(deposit = sgd("30.00"))
        val b = bank.open(deposit = sgd("10.00"))

        assertEquals(
            BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("30.00"), sgd("40.00"))),
            bank.service.transfer(Transfer(key(), a.number, b.number, sgd("40.00"))),
        )

        assertEquals(sgd("30.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("10.00"), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `same account`() {
        val a = bank.open()

        assertEquals(BankResult.Failure(BankError.SameAccountTransfer), bank.service.transfer(Transfer(key(), a.number, a.number, sgd("1.00"))))
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `transfer to a missing account leaves the source unchanged`() {
        val a = bank.open()
        val missing = AccountNumber.fromSequence(999)

        assertEquals(BankResult.Failure(BankError.AccountNotFound(missing)), bank.service.transfer(Transfer(key(), a.number, missing, sgd("1.00"))))
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `transfer from a missing account`() {
        val b = bank.open()
        val missing = AccountNumber.fromSequence(999)

        assertEquals(BankResult.Failure(BankError.AccountNotFound(missing)), bank.service.transfer(Transfer(key(), missing, b.number, sgd("1.00"))))
        assertEquals(sgd("100.00"), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `accounts in different currencies`() {
        val a = bank.open(deposit = sgd("100.00"))
        val b = bank.open(deposit = usd("10.00"))

        assertEquals(BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)), bank.service.transfer(Transfer(key(), a.number, b.number, sgd("1.00"))))
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(usd("10.00"), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `amount in a different currency`() {
        val a = bank.open(deposit = sgd("100.00"))
        val b = bank.open(deposit = sgd("10.00"))

        assertEquals(BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)), bank.service.transfer(Transfer(key(), a.number, b.number, usd("1.00"))))
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("10.00"), bank.service.balanceOf(b.number).getOrFail())
    }
}
