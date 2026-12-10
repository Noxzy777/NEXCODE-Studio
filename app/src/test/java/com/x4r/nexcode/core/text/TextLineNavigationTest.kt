package com.x4r.nexcode.core.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextLineNavigationTest {
    @Test fun `finds one based line offsets for LF text`() {
        val source = "first\nsecond\nthird"
        assertEquals(0, lineStartOffset(source, 1))
        assertEquals(6, lineStartOffset(source, 2))
        assertEquals(13, lineStartOffset(source, 3))
    }

    @Test fun `finds offsets without splitting CRLF pairs`() {
        val source = "first\r\nsecond\r\nthird"
        assertEquals(7, lineStartOffset(source, 2))
        assertEquals(15, lineStartOffset(source, 3))
    }

    @Test fun `keeps blank lines addressable`() {
        assertEquals(6, lineStartOffset("first\n\nthird", 2))
        assertEquals(7, lineStartOffset("first\n\nthird", 3))
        assertEquals(0, lineStartOffset("", 1))
    }

    @Test fun `rejects invalid or unreachable line numbers`() {
        assertNull(lineStartOffset("first\nsecond", 0))
        assertNull(lineStartOffset("first\nsecond", -1))
        assertNull(lineStartOffset("first\nsecond", 3))
    }
}
