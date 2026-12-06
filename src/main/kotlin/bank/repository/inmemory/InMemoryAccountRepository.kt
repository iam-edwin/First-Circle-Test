package bank.repository.inmemory

import bank.domain.Account
import bank.domain.AccountNumber
import bank.repository.AccountRepository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

class InMemoryAccountRepository(private val unitOfWork: InMemoryUnitOfWork) : AccountRepository {
    private val accounts = ConcurrentHashMap<AccountNumber, Account>()
    private val locks = ConcurrentHashMap<AccountNumber, ReentrantLock>()

    /** Unlocked peek for tests; not part of [AccountRepository], which only reads under a lock. */
    internal fun find(number: AccountNumber): Account? = accounts[number]

    /**
     * Locks each existing account, in sorted order to prevent deadlock, for the rest of the unit
     * of work and returns fresh snapshots.
     * Locks are released only by [InMemoryUnitOfWork]; missing accounts get no lock entry.
     */
    override fun findAllForUpdate(numbers: Collection<AccountNumber>): Map<AccountNumber, Account> {
        check(unitOfWork.isActive) { "findAllForUpdate must run inside a unit of work" }
        val found = LinkedHashMap<AccountNumber, Account>()
        for (number in numbers.distinct().sorted()) {
            if (!accounts.containsKey(number)) continue
            val lock = locks.computeIfAbsent(number) { ReentrantLock() }
            if (!lock.isHeldByCurrentThread) {
                lock.lock()
                unitOfWork.registerLock(lock)
            }
            accounts[number]?.let { found[number] = it }
        }
        return found
    }

    /**
     * Takes the new number's lock first, then claims the number with `putIfAbsent`, which is the only
     * duplicate check: there is deliberately no unlocked "exists?" pre-check, so every duplicate goes
     * through the same locked path. A locking reader ([findAllForUpdate]) can only find the account
     * after the claim, and then waits on the lock this unit of work already holds.
     */
    override fun insert(account: Account) {
        check(unitOfWork.isActive) { "insert must run inside a unit of work" }
        val lock = locks.computeIfAbsent(account.number) { ReentrantLock() }
        if (!lock.isHeldByCurrentThread) {
            lock.lock()
            unitOfWork.registerLock(lock)
        }
        check(accounts.putIfAbsent(account.number, account) == null) { "Account already exists: ${account.number}" }
    }

    override fun update(account: Account) {
        check(unitOfWork.isActive) { "update must run inside a unit of work" }
        check(accounts.containsKey(account.number)) { "Account does not exist: ${account.number}" }
        check(locks[account.number]?.isHeldByCurrentThread == true) {
            "update requires ${account.number} to be locked by this unit of work (findAllForUpdate or insert)"
        }
        accounts[account.number] = account
    }

    internal fun isLocked(number: AccountNumber): Boolean = locks[number]?.isLocked ?: false

    internal fun lockCount(): Int = locks.size
}
