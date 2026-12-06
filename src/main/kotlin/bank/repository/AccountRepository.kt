package bank.repository

import bank.domain.Account
import bank.domain.AccountNumber

interface AccountRepository {
    fun find(number: AccountNumber): Account?                    // no lock
    /** Locks the existing accounts among [numbers] in ascending order, held until the
     *  current unit of work ends. Missing numbers are absent from the result (not locked).
     *  Throws if called outside a unit of work. */
    fun findAllForUpdate(numbers: Collection<AccountNumber>): Map<AccountNumber, Account>
    fun insert(account: Account)          // throws if number already exists
    fun update(account: Account)          // throws if number does not exist
}
