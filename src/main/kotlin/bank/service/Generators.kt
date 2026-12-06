package bank.service

import bank.domain.AccountNumber
import java.util.concurrent.atomic.AtomicLong

fun interface AccountNumberGenerator {
    fun next(): AccountNumber
}

class SequentialAccountNumberGenerator(start: Long = 1) : AccountNumberGenerator {
    private val counter = AtomicLong(start)

    override fun next(): AccountNumber = AccountNumber.fromSequence(counter.getAndIncrement())
}
