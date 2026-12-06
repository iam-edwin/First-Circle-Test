package bank.repository

import bank.domain.Account
import bank.domain.AccountNumber

/**
 * Accounts are only read through [findAllForUpdate], which locks them, and only written by a unit
 * of work that holds the account's lock ([insert] or [update]). There is deliberately no unlocked
 * read: a reader waits while another unit of work holds the account, so it never sees a unit of
 * work half-applied.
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

    /**
     * Replaces the stored snapshot of an account that the current unit of work has locked with
     * [findAllForUpdate] or [insert]. Throws if the number does not exist, if the account is not
     * locked by this unit of work, or if called outside a unit of work.
     */
    fun update(account: Account)
}
