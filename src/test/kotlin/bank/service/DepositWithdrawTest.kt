package bank.service

import bank.domain.AccountNumber
import bank.domain.BankError
import bank.domain.BankResult
import bank.domain.Deposit
import bank.domain.Money
import bank.domain.Transaction
import bank.domain.TransactionId
import bank.domain.TransactionType.DEPOSIT
import bank.domain.TransactionType.WITHDRAWAL
import bank.domain.Withdraw
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class DepositWithdrawTest {
    private val bank = TestBank()

    @Test fun `deposit increases balance and records DEPOSIT`() {
        val a = bank.open(deposit = sgd("100.00"))
        val k = key()
        val tx = bank.service.deposit(Deposit(k, a.number, sgd("25.50"))).getOrFail()

        assertEquals(Transaction(TransactionId(UUID(0, 2)), k, DEPOSIT, null, a.number, sgd("25.50"), T0), tx)
        assertEquals(sgd("125.50"), bank.service.balanceOf(a.number).getOrFail())
        bank.assertBalanceMatchesHistory(a.number)
    }

    @Test fun `deposit to unknown account`() {
        val n = AccountNumber.fromSequence(999)

        assertEquals(
            BankResult.Failure(BankError.AccountNotFound(n)),
            bank.service.deposit(Deposit(key(), n, sgd("1.00"))),
        )
    }

    @Test fun `deposit in another currency is rejected`() {
        val a = bank.open()

        assertEquals(
            BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)),
            bank.service.deposit(Deposit(key(), a.number, usd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `deposit past the balance limit returns BalanceLimitExceeded, changes nothing and replays`() {
        val a = bank.open(deposit = Money(Long.MAX_VALUE - 10, SGD))
        val cmd = Deposit(key(), a.number, Money(11, SGD))
        val expected = BankResult.Failure(
            BankError.BalanceLimitExceeded(a.number, Money(Long.MAX_VALUE - 10, SGD), Money(11, SGD)),
        )

        assertEquals(expected, bank.service.deposit(cmd))
        assertEquals(expected, bank.service.deposit(cmd))
        assertEquals(Money(Long.MAX_VALUE - 10, SGD), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
    }

    @Test fun `a balance-limit failure replays as itself even after room is made`() {
        val a = bank.open(deposit = Money(Long.MAX_VALUE - 10, SGD))
        val cmd = Deposit(key(), a.number, Money(11, SGD))
        val first = bank.service.deposit(cmd)
        bank.service.withdraw(Withdraw(key(), a.number, Money(100, SGD))).getOrFail()

        assertEquals(
            BankResult.Failure(
                BankError.BalanceLimitExceeded(a.number, Money(Long.MAX_VALUE - 10, SGD), Money(11, SGD)),
            ),
            first,
        )
        assertEquals(first, bank.service.deposit(cmd))
        assertEquals(Money(Long.MAX_VALUE - 110, SGD), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `deposit up to exactly the balance limit succeeds`() {
        val a = bank.open(deposit = Money(Long.MAX_VALUE - 10, SGD))

        bank.service.deposit(Deposit(key(), a.number, Money(10, SGD))).getOrFail()

        assertEquals(Money(Long.MAX_VALUE, SGD), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `withdraw decreases balance and records WITHDRAWAL`() {
        val a = bank.open(deposit = sgd("100.00"))
        val k = key()
        val tx = bank.service.withdraw(Withdraw(k, a.number, sgd("30.00"))).getOrFail()

        assertEquals(Transaction(TransactionId(UUID(0, 2)), k, WITHDRAWAL, a.number, null, sgd("30.00"), T0), tx)
        assertEquals(sgd("70.00"), bank.service.balanceOf(a.number).getOrFail())
        bank.assertBalanceMatchesHistory(a.number)
    }

    @Test fun `withdrawal larger than balance returns InsufficientFunds and changes nothing`() {
        val a = bank.open(deposit = sgd("50.00"))

        assertEquals(
            BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("50.00"), sgd("80.00"))),
            bank.service.withdraw(Withdraw(key(), a.number, sgd("80.00"))),
        )

        assertEquals(sgd("50.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
    }

    @Test fun `withdrawing one cent more than the balance returns InsufficientFunds and changes nothing`() {
        val a = bank.open(deposit = sgd("50.00"))

        assertEquals(
            BankResult.Failure(BankError.InsufficientFunds(a.number, sgd("50.00"), sgd("50.01"))),
            bank.service.withdraw(Withdraw(key(), a.number, sgd("50.01"))),
        )

        assertEquals(sgd("50.00"), bank.service.balanceOf(a.number).getOrFail())
        assertEquals(1, bank.service.transactionsOf(a.number).getOrFail().size)
    }

    @Test fun `withdrawing exactly the full balance leaves zero`() {
        val a = bank.open(deposit = sgd("50.00"))
        bank.service.withdraw(Withdraw(key(), a.number, sgd("50.00"))).getOrFail()

        assertEquals(sgd("0.00"), bank.service.balanceOf(a.number).getOrFail())
    }

    @Test fun `withdraw from unknown account`() {
        val n = AccountNumber.fromSequence(999)

        assertEquals(
            BankResult.Failure(BankError.AccountNotFound(n)),
            bank.service.withdraw(Withdraw(key(), n, sgd("1.00"))),
        )
    }

    @Test fun `withdraw in another currency`() {
        val a = bank.open()

        assertEquals(
            BankResult.Failure(BankError.CurrencyMismatch(SGD, USD)),
            bank.service.withdraw(Withdraw(key(), a.number, usd("1.00"))),
        )
        assertEquals(sgd("100.00"), bank.service.balanceOf(a.number).getOrFail())
    }
}
