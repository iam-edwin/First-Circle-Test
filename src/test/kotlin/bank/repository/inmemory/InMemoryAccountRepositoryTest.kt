package bank.repository.inmemory

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.Money
import java.time.Instant
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val SGD = Currency.getInstance("SGD")
private val A = AccountNumber.fromSequence(1)
private val B = AccountNumber.fromSequence(2)

class InMemoryAccountRepositoryTest {
    private val unitOfWork = InMemoryUnitOfWork()
    private val accountRepository = InMemoryAccountRepository(unitOfWork)

    private fun acc(n: AccountNumber, balance: Money = Money(0, SGD)) =
        Account(n, "Ann", balance, Instant.parse("2026-01-01T00:00:00Z"))

    private fun seed(account: Account) = unitOfWork.execute { accountRepository.insert(account) }

    @Test fun `insert then find`() {
        seed(acc(A))

        assertEquals(acc(A), accountRepository.find(A))
    }

    @Test fun `find unknown returns null`() = assertNull(accountRepository.find(A))

    @Test fun `duplicate insert throws and keeps the original`() {
        seed(acc(A))

        assertFailsWith<IllegalStateException> { seed(acc(A, Money(5, SGD))) }

        assertEquals(acc(A), accountRepository.find(A))
        assertFalse(accountRepository.isLocked(A))
    }

    @Test fun `insert outside a unit of work throws`() {
        assertFailsWith<IllegalStateException> { accountRepository.insert(acc(A)) }

        assertNull(accountRepository.find(A))
        assertFalse(accountRepository.isLocked(A))
    }

    @Test fun `insert locks the new account until the unit of work ends`() {
        unitOfWork.execute {
            accountRepository.insert(acc(A))
            assertTrue(accountRepository.isLocked(A))
        }

        assertFalse(accountRepository.isLocked(A))
    }

    @Test fun `update replaces snapshot of a locked account`() {
        seed(acc(A))

        unitOfWork.execute {
            accountRepository.findAllForUpdate(listOf(A))
            accountRepository.update(acc(A, Money(5, SGD)))
        }

        assertEquals(Money(5, SGD), accountRepository.find(A)!!.balance)
    }

    @Test fun `update unknown throws`() {
        assertFailsWith<IllegalStateException> { unitOfWork.execute { accountRepository.update(acc(A)) } }
    }

    @Test fun `update outside a unit of work throws`() {
        seed(acc(A))

        assertFailsWith<IllegalStateException> { accountRepository.update(acc(A, Money(5, SGD))) }

        assertEquals(acc(A), accountRepository.find(A))
    }

    @Test fun `update of an account this unit of work has not locked throws`() {
        seed(acc(A))

        assertFailsWith<IllegalStateException> {
            unitOfWork.execute { accountRepository.update(acc(A, Money(5, SGD))) }
        }

        assertEquals(acc(A), accountRepository.find(A))
    }

    @Test fun `findAllForUpdate outside a unit of work throws`() {
        assertFailsWith<IllegalStateException> { accountRepository.findAllForUpdate(listOf(A)) }
    }

    @Test fun `findAllForUpdate returns only existing accounts`() {
        seed(acc(A))

        assertEquals(mapOf(A to acc(A)), unitOfWork.execute { accountRepository.findAllForUpdate(listOf(A, B)) })
    }

    @Test fun `lock is held during the unit of work and released after`() {
        seed(acc(A))
        unitOfWork.execute {
            accountRepository.findAllForUpdate(listOf(A))
            assertTrue(accountRepository.isLocked(A))
        }

        assertFalse(accountRepository.isLocked(A))
    }

    @Test fun `lock is released when work throws`() {
        seed(acc(A))

        assertFailsWith<IllegalStateException> {
            unitOfWork.execute {
                accountRepository.findAllForUpdate(listOf(A))
                error("boom")
            }
        }

        assertFalse(accountRepository.isLocked(A))
    }

    @Test fun `locking twice in one unit of work does not leak a hold`() {
        seed(acc(A))
        unitOfWork.execute {
            accountRepository.findAllForUpdate(listOf(A))
            accountRepository.findAllForUpdate(listOf(A))
        }

        assertFalse(accountRepository.isLocked(A))
    }

    @Test fun `missing account creates no lock entry`() {
        unitOfWork.execute { accountRepository.findAllForUpdate(listOf(A)) }

        assertEquals(0, accountRepository.lockCount())
    }
}
