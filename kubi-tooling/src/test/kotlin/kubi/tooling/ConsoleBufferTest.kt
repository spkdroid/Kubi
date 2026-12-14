package kubi.tooling

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConsoleBufferTest {

    @Test
    fun `keeps only the newest output and says so`() {
        val buffer = ConsoleBuffer(limit = 10)

        buffer.append("abcde")
        assertFalse(buffer.snapshot().truncated)

        buffer.append("fghijklm")

        assertEquals("defghijklm", buffer.snapshot().text)
        assertTrue(buffer.snapshot().truncated)
    }

    @Test
    fun `one oversized piece is cut to the limit`() {
        val buffer = ConsoleBuffer(limit = 4)

        buffer.append("0123456789")

        assertEquals("6789", buffer.snapshot().text)
        assertTrue(buffer.snapshot().truncated)
    }

    @Test
    fun `clearing starts again`() {
        val buffer = ConsoleBuffer(limit = 4)
        buffer.append("0123456789")
        val version = buffer.version

        buffer.clear()

        assertEquals(ConsoleSnapshot("", false), buffer.snapshot())
        assertTrue(buffer.version > version)
    }
}
