package bank.repository

import bank.domain.AccountNumber
import bank.domain.Transaction

interface TransactionRepository {
    fun append(tx: Transaction)
    fun findByAccount(number: AccountNumber): List<Transaction>
}
