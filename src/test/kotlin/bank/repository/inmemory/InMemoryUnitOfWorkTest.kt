package bank.repository.inmemory

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InMemoryUnitOfWorkTest {
    @Test fun `returns the work's result and is active only inside`() {
        val unitOfWork = InMemoryUnitOfWork()

        assertFalse(unitOfWork.isActive)
        assertEquals(
            42,
            unitOfWork.execute {
                assertTrue(unitOfWork.isActive)
                42
            },
        )

        assertFalse(unitOfWork.isActive)
    }

    @Test fun `nested execute joins the outer unit of work`() {
        val unitOfWork = InMemoryUnitOfWork()
        unitOfWork.execute {
            unitOfWork.execute { }
            assertTrue(unitOfWork.isActive)
        }

        assertFalse(unitOfWork.isActive)
    }

    @Test fun `exception propagates and context is cleared`() {
        val unitOfWork = InMemoryUnitOfWork()

        assertFailsWith<IllegalStateException> { unitOfWork.execute { error("boom") } }
        assertFalse(unitOfWork.isActive)
    }
}
