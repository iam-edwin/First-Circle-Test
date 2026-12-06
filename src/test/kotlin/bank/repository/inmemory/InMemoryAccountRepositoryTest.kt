package bank.repository.inmemory

import bank.domain.Account
import bank.domain.AccountNumber
import bank.domain.Money
import java.time.Instant
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InMemoryAccountRepositoryTest {
    private val SGD = Currency.getInstance("SGD")
    private val A = AccountNumber.fromSequence(1)
    private val B = AccountNumber.fromSequence(2)
    private val uow = InMemoryUnitOfWork()
    private val repo = InMemoryAccountRepository(uow)

    private fun acc(n: AccountNumber, balance: Money = Money(0, SGD)) =
        Account(n, "Ann", balance, Instant.parse("2026-01-01T00:00:00Z"))

    @Test fun `insert then find`() { repo.insert(acc(A)); assertEquals(acc(A), repo.find(A)) }
    @Test fun `find unknown returns null`() = assertNull(repo.find(A))
    @Test fun `duplicate insert throws`() { repo.insert(acc(A)); assertFailsWith<IllegalStateException> { repo.insert(acc(A)) } }
    @Test fun `update replaces snapshot`() { repo.insert(acc(A)); repo.update(acc(A, Money(5, SGD))); assertEquals(Money(5, SGD), repo.find(A)!!.balance) }
    @Test fun `update unknown throws`() { assertFailsWith<IllegalStateException> { repo.update(acc(A)) } }
    @Test fun `findAllForUpdate outside a unit of work throws`() { assertFailsWith<IllegalStateException> { repo.findAllForUpdate(listOf(A)) } }
    @Test fun `findAllForUpdate returns only existing accounts`() {
        repo.insert(acc(A))
        assertEquals(mapOf(A to acc(A)), uow.execute { repo.findAllForUpdate(listOf(A, B)) })
    }
}
