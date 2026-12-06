package bank.service

import bank.domain.AccountNumber
import bank.domain.TransactionId
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

fun interface AccountNumberGenerator {
    fun next(): AccountNumber
}

class SequentialAccountNumberGenerator(start: Long = 1) : AccountNumberGenerator {
    private val counter = AtomicLong(start)

    override fun next(): AccountNumber = AccountNumber.fromSequence(counter.getAndIncrement())
}

fun interface TransactionIdGenerator {
    fun next(): TransactionId
}

class RandomTransactionIdGenerator : TransactionIdGenerator {
    override fun next(): TransactionId = TransactionId(UUID.randomUUID())
}
