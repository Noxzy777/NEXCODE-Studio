package com.x4r.nexcode.core.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class GutterWindowTest {

    @Test fun `top of file shows from line one`() {
        val range = GutterWindow.visibleRange(scrollPx = 0, lineHeightPx = 20, viewportPx = 400, totalLines = 100)
        assertEquals(1, range.firstLine)
        assertEquals(0, range.offsetPx)
        assertTrue(range.lastLine > 1)
    }

    @Test fun `scrolled range starts at the right line`() {
        // 100px scrolled at 20px/line -> line 6 is first, offset 0.
        val range = GutterWindow.visibleRange(scrollPx = 100, lineHeightPx = 20, viewportPx = 400, totalLines = 100)
        assertEquals(6, range.firstLine)
        assertEquals(0, range.offsetPx)
    }

    @Test fun `partial scroll keeps the pixel offset`() {
        val range = GutterWindow.visibleRange(scrollPx = 110, lineHeightPx = 20, viewportPx = 400, totalLines = 100)
        assertEquals(6, range.firstLine)
        assertEquals(10, range.offsetPx)
    }

    @Test fun `last line is clamped to the file end`() {
        val range = GutterWindow.visibleRange(scrollPx = 1900, lineHeightPx = 20, viewportPx = 400, totalLines = 100)
        assertEquals(100, range.lastLine)
    }

    @Test fun `lineForOffset finds the right line by binary search`() {
        val starts = GutterWindow.lineStarts("a\nbb\nccc\nd")
        assertEquals(listOf(0, 2, 5, 9), starts)
        assertEquals(1, GutterWindow.lineForOffset(starts, 0))
        assertEquals(2, GutterWindow.lineForOffset(starts, 3))
        assertEquals(3, GutterWindow.lineForOffset(starts, 5))
        assertEquals(4, GutterWindow.lineForOffset(starts, 10))
    }

    private fun assertTrue(value: Boolean) = org.junit.Assert.assertTrue(value)
}
