package bank.repository.inmemory

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InMemoryUnitOfWorkTest {
    @Test fun `returns the work's result and is active only inside`() {
        val uow = InMemoryUnitOfWork()

        assertFalse(uow.isActive)
        assertEquals(42, uow.execute {
            assertTrue(uow.isActive)
            42
        })

        assertFalse(uow.isActive)
    }

    @Test fun `nested execute joins the outer unit of work`() {
        val uow = InMemoryUnitOfWork()
        uow.execute {
            uow.execute { }
            assertTrue(uow.isActive)
        }

        assertFalse(uow.isActive)
    }

    @Test fun `exception propagates and context is cleared`() {
        val uow = InMemoryUnitOfWork()

        assertFailsWith<IllegalStateException> { uow.execute { error("boom") } }
        assertFalse(uow.isActive)
    }
}
