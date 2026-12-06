package bank.repository.inmemory

import bank.repository.UnitOfWork
import java.util.concurrent.locks.ReentrantLock

class InMemoryUnitOfWork : UnitOfWork {
    internal class Context {
        val locks: MutableList<ReentrantLock> = mutableListOf()
    }

    private val current = ThreadLocal<Context?>()

    internal val isActive: Boolean get() = current.get() != null

    /** Records a lock the current thread has acquired; it is released when the outer [execute] ends. */
    internal fun registerLock(lock: ReentrantLock) {
        check(isActive) { "registerLock must run inside a unit of work" }
        current.get()!!.locks += lock
    }

    override fun <T> execute(work: () -> T): T {
        if (current.get() != null) return work()
        val context = Context()
        current.set(context)
        try {
            return work()
        } finally {
            context.locks.asReversed().forEach { it.unlock() }
            current.remove()
        }
    }
}
