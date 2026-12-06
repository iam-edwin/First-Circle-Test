package bank.repository.inmemory

import bank.domain.Account
import bank.domain.AccountNumber
import bank.repository.AccountRepository
import java.util.concurrent.ConcurrentHashMap

class InMemoryAccountRepository(private val unitOfWork: InMemoryUnitOfWork) : AccountRepository {
    private val accounts = ConcurrentHashMap<AccountNumber, Account>()

    override fun find(number: AccountNumber): Account? = accounts[number]

    override fun findAllForUpdate(numbers: Collection<AccountNumber>): Map<AccountNumber, Account> {
        check(unitOfWork.isActive) { "findAllForUpdate must run inside a unit of work" }
        val found = LinkedHashMap<AccountNumber, Account>()
        for (number in numbers.toSortedSet()) {
            accounts[number]?.let { found[number] = it }
        }
        return found
    }

    override fun insert(account: Account) {
        check(accounts.putIfAbsent(account.number, account) == null) { "Account already exists: ${account.number}" }
    }

    override fun update(account: Account) {
        check(accounts.replace(account.number, account) != null) { "Account does not exist: ${account.number}" }
    }
}
