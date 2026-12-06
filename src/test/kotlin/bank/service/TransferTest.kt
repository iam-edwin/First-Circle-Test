package bank.service

import bank.domain.AccountNumber
import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Money
import bank.domain.Transaction
import bank.domain.TransactionId
import bank.domain.TransactionType.TRANSFER
import bank.domain.Transfer
import bank.domain.Withdraw
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TransferTest {
    private val bank = TestBank()

    @Test fun `moves money and records one TRANSFER in both histories`() {
        val a = bank.open(deposit = sgd("100.00"))
        val b = bank.open(deposit = sgd("10.00"))
        val k = key()
        val tx = bank.service.transfer(Transfer(k, a.number, b.number, sgd("40.00"))).getOrFail()

        assertEquals(Transaction(TransactionId(UUID(0, 3)), k, TRANSFER, a.number, b.number, sgd("40.00"), T0), tx)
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

    @Test fun `transferring the exact balance leaves the source at zero`() {
        val a = bank.open(deposit = sgd("30.00"))
        val b = bank.open(deposit = sgd("10.00"))

        bank.service.transfer(Transfer(key(), a.number, b.number, sgd("30.00"))).getOrFail()

        assertEquals(sgd("0.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("40.00"), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `transferring one cent more than the balance returns InsufficientFunds and changes nothing`() {
        val a = bank.open(deposit = sgd("30.00"))
        val b = bank.open(deposit = sgd("10.00"))

        assertEquals(
            BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("30.00"), sgd("30.01"))),
            bank.service.transfer(Transfer(key(), a.number, b.number, sgd("30.01"))),
        )

        assertEquals(sgd("30.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("10.00"), bank.service.balanceOf(b.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
    }

    @Test fun `transfer past the receiver's balance limit returns BalanceLimitExceeded and changes neither account`() {
        val a = bank.open(deposit = sgd("1.00"))
        val b = bank.open(deposit = Money(Long.MAX_VALUE - 5, SGD))

        assertEquals(
            BankResult.Failure(
                BankError.BalanceLimitExceeded(b.number, Money(Long.MAX_VALUE - 5, SGD), Money(10, SGD)),
            ),
            bank.service.transfer(Transfer(key(), a.number, b.number, Money(10, SGD))),
        )

        assertEquals(sgd("1.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(Money(Long.MAX_VALUE - 5, SGD), bank.service.balanceOf(b.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
        assertEquals(1, bank.service.transactionsOf(b.number).getOrFail().size)
    }

    @Test fun `a transfer's balance-limit failure replays as itself even after the receiver makes room`() {
        val a = bank.open(deposit = sgd("1.00"))
        val b = bank.open(deposit = Money(Long.MAX_VALUE - 5, SGD))
        val cmd = Transfer(key(), a.number, b.number, Money(10, SGD))
        val first = bank.service.transfer(cmd)
        bank.service.withdraw(Withdraw(key(), b.number, Money(100, SGD))).getOrFail()

        assertEquals(
            BankResult.Failure(
                BankError.BalanceLimitExceeded(b.number, Money(Long.MAX_VALUE - 5, SGD), Money(10, SGD)),
            ),
            first,
        )
        assertEquals(first, bank.service.transfer(cmd))
        assertEquals(sgd("1.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(Money(Long.MAX_VALUE - 105, SGD), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `transfer that brings the receiver exactly to the balance limit succeeds`() {
        val a = bank.open(deposit = sgd("1.00"))
        val b = bank.open(deposit = Money(Long.MAX_VALUE - 5, SGD))

        bank.service.transfer(Transfer(key(), a.number, b.number, Money(5, SGD))).getOrFail()

        assertEquals(Money(95, SGD), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(Money(Long.MAX_VALUE, SGD), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `insufficient funds is reported before the receiver's balance limit`() {
        val a = bank.open(deposit = Money(5, SGD))
        val b = bank.open(deposit = Money(Long.MAX_VALUE - 5, SGD))

        assertEquals(
            BankResult.Failure(BankError.InsufficientFunds(a.number, Money(5, SGD), Money(10, SGD))),
            bank.service.transfer(Transfer(key(), a.number, b.number, Money(10, SGD))),
        )
    }

    @Test fun `same account`() {
        val a = bank.open()

        assertEquals(
            BankResult.Failure(BankError.SameAccountTransfer),
            bank.service.transfer(Transfer(key(), a.number, a.number, sgd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `transfer to a missing account leaves the source unchanged`() {
        val a = bank.open()
        val missing = AccountNumber.fromSequence(999)

        assertEquals(
            BankResult.Failure(BankError.AccountNotFound(missing)),
            bank.service.transfer(Transfer(key(), a.number, missing, sgd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `transfer from a missing account`() {
        val b = bank.open()
        val missing = AccountNumber.fromSequence(999)

        assertEquals(
            BankResult.Failure(BankError.AccountNotFound(missing)),
            bank.service.transfer(Transfer(key(), missing, b.number, sgd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `accounts in different currencies`() {
        val a = bank.open(deposit = sgd("100.00"))
        val b = bank.open(deposit = usd("10.00"))

        assertEquals(
            BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)),
            bank.service.transfer(Transfer(key(), a.number, b.number, sgd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(usd("10.00"), bank.service.balanceOf(b.number).getOrFail())
    }

    @Test fun `amount in a different currency`() {
        val a = bank.open(deposit = sgd("100.00"))
        val b = bank.open(deposit = sgd("10.00"))

        assertEquals(
            BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)),
            bank.service.transfer(Transfer(key(), a.number, b.number, usd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(sgd("10.00"), bank.service.balanceOf(b.number).getOrFail())
    }
}
