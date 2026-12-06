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

class InMemoryAccountRepositoryTest {
    private val SGD = Currency.getInstance("SGD")
    private val A = AccountNumber.fromSequence(1)
    private val B = AccountNumber.fromSequence(2)
    private val unitOfWork = InMemoryUnitOfWork()
    private val accountRepository = InMemoryAccountRepository(unitOfWork)

    private fun acc(n: AccountNumber, balance: Money = Money(0, SGD)) =
        Account(n, "Ann", balance, Instant.parse("2026-01-01T00:00:00Z"))

    @Test fun `insert then find`() {
        accountRepository.insert(acc(A))

        assertEquals(acc(A), accountRepository.find(A))
    }
    @Test fun `find unknown returns null`() = assertNull(accountRepository.find(A))
    @Test fun `duplicate insert throws`() {
        accountRepository.insert(acc(A))

        assertFailsWith<IllegalStateException> { accountRepository.insert(acc(A)) }
    }
    @Test fun `update replaces snapshot`() {
        accountRepository.insert(acc(A))
        accountRepository.update(acc(A, Money(5, SGD)))

        assertEquals(Money(5, SGD), accountRepository.find(A)!!.balance)
    }
    @Test fun `update unknown throws`() { assertFailsWith<IllegalStateException> { accountRepository.update(acc(A)) } }
    @Test fun `findAllForUpdate outside a unit of work throws`() {
        assertFailsWith<IllegalStateException> { accountRepository.findAllForUpdate(listOf(A)) }
    }
    @Test fun `findAllForUpdate returns only existing accounts`() {
        accountRepository.insert(acc(A))

        assertEquals(mapOf(A to acc(A)), unitOfWork.execute { accountRepository.findAllForUpdate(listOf(A, B)) })
    }
    @Test fun `lock is held during the unit of work and released after`() {
        accountRepository.insert(acc(A))
        unitOfWork.execute {
            accountRepository.findAllForUpdate(listOf(A))
            assertTrue(accountRepository.isLocked(A))
        }

        assertFalse(accountRepository.isLocked(A))
    }
    @Test fun `lock is released when work throws`() {
        accountRepository.insert(acc(A))

        assertFailsWith<IllegalStateException> {
            unitOfWork.execute {
                accountRepository.findAllForUpdate(listOf(A))
                error("boom")
            }
        }

        assertFalse(accountRepository.isLocked(A))
    }
    @Test fun `locking twice in one unit of work does not leak a hold`() {
        accountRepository.insert(acc(A))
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
