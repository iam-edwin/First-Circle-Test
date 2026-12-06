package bank.repository.inmemory

import bank.repository.UnitOfWork
import java.util.concurrent.locks.ReentrantLock

class InMemoryUnitOfWork : UnitOfWork {
    internal class Context {
        val locks: MutableList<ReentrantLock> = mutableListOf()
    }

    private val current = ThreadLocal<Context?>()

    internal val isActive: Boolean get() = current.get() != null

    override fun <T> execute(work: () -> T): T {
        if (current.get() != null) return work()
        current.set(Context())
        try {
            return work()
        } finally {
            current.remove()
        }
    }
}
