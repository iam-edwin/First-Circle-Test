package bank.repository

import bank.domain.AccountNumber
import bank.domain.Transaction

interface TransactionRepository {
    /** Adds [tx] to the history of every account it touches. Call it while those accounts are locked. */
    fun append(tx: Transaction)

    /**
     * The account's history, oldest first, as a copy. Not locked by itself: for a history consistent
     * with the account's balance, call it in a unit of work after locking the account with
     * [AccountRepository.findAllForUpdate].
     */
    fun findByAccount(number: AccountNumber): List<Transaction>
}
