package bank.service

import bank.domain.AccountNumber
import bank.domain.BankError
import bank.domain.BankResult
import kotlin.test.Test
import kotlin.test.assertEquals

class BalanceQueryTest {
    private val bank = TestBank()

    @Test fun `balanceOf returns the balance`() {
        val a = bank.open(deposit = sgd("42.00"))
        assertEquals(BankResult.Success(sgd("42.00")), bank.service.balanceOf(a.number))
    }

    @Test fun `unknown account returns AccountNotFound`() {
        val n = AccountNumber.fromSequence(999)
        assertEquals(BankResult.Failure(BankError.AccountNotFound(n)), bank.service.balanceOf(n))
        assertEquals(BankResult.Failure(BankError.AccountNotFound(n)), bank.service.transactionsOf(n))
    }
}
