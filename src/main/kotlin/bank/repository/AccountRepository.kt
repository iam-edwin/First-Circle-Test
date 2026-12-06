package bank.repository

import bank.domain.Account
import bank.domain.AccountNumber

/**
 * Accounts are only read through [findAllForUpdate], which locks them. There is deliberately no
 * unlocked read: every reader waits for the unit of work that last wrote the account.
 */
interface AccountRepository {
    /**
     * Locks the existing accounts among [numbers] in ascending order, held until the current unit
     * of work ends. Missing numbers are absent from the result (not locked). Throws if called
     * outside a unit of work.
     *
     * Load every account a unit of work needs in ONE call: ordering is only guaranteed within a
     * call, so two calls (or composed service calls inside one unit of work) can deadlock.
     */
    fun findAllForUpdate(numbers: Collection<AccountNumber>): Map<AccountNumber, Account>

    /**
     * Inserts [account] and locks it until the current unit of work ends, like a MySQL INSERT holding
     * its new row lock until commit, so no reader can see the account before the rest of the unit of
     * work is written. Claiming the number is atomic: if it already exists this throws and writes
     * nothing. Throws if called outside a unit of work.
     */
    fun insert(account: Account)

    /** Replaces the stored snapshot of an existing account. Throws if the number does not exist. */
    fun update(account: Account)
}
