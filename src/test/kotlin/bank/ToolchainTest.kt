package bank

import kotlin.test.Test
import kotlin.test.assertEquals

class ToolchainTest {
    @Test fun `tests run on JDK 25`() = assertEquals(25, Runtime.version().feature())
}
