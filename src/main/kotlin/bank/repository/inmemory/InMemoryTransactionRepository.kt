package bank.repository.inmemory

import bank.domain.AccountNumber
import bank.domain.Transaction
import bank.repository.TransactionRepository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class InMemoryTransactionRepository : TransactionRepository {
    private val byAccount = ConcurrentHashMap<AccountNumber, CopyOnWriteArrayList<Transaction>>()

    override fun append(tx: Transaction) {
        listOfNotNull(tx.from, tx.to).forEach { number ->
            byAccount.computeIfAbsent(number) { CopyOnWriteArrayList() }.add(tx)
        }
    }

    override fun findByAccount(number: AccountNumber): List<Transaction> = byAccount[number]?.toList() ?: emptyList()
}
