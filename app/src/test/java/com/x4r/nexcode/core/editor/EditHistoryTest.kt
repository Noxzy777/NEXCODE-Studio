package com.x4r.nexcode.core.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditHistoryTest {

    /** Controllable clock: tests advance it manually. */
    private class FakeClock(var now: Long = 0L) {
        fun tick(ms: Long) {
            now += ms
        }
    }

    private fun history(maxEntries: Int = 100, clock: FakeClock = FakeClock()): EditHistory =
        EditHistory(maxEntries = maxEntries, clock = { clock.now })

    @Test
    fun undoAndRedoWalkThroughStates() {
        // Ticks > 1500 ms between pushes so fast-append coalescing does not
        // merge these into one entry.
        val clock = FakeClock()
        val h = history(clock = clock)
        h.push("a", 1, 1)
        clock.tick(2000)
        h.push("ab", 2, 2)
        clock.tick(2000)
        h.push("abc", 3, 3)
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)
        assertEquals("ab", h.undo()?.text)
        assertEquals("a", h.undo()?.text)
        assertNull("nothing left to undo", h.undo())
        assertEquals("ab", h.redo()?.text)
        assertEquals("abc", h.redo()?.text)
        assertNull("nothing left to redo", h.redo())
    }

    @Test
    fun pushAfterUndoClearsRedoStack() {
        val clock = FakeClock()
        val h = history(clock = clock)
        h.push("a", 1, 1)
        clock.tick(2000)
        h.push("ab", 2, 2)
        h.undo()
        clock.tick(2000) // past the coalesce window, so this is a new entry
        h.push("ax", 2, 2) // different edit, not an append of "a"
        assertFalse("redo must be cleared by a new push", h.canRedo)
        assertNull(h.redo())
        assertEquals("a", h.undo()?.text)
    }

    @Test
    fun fastAppendsCoalesceIntoOneEntry() {
        val clock = FakeClock()
        val h = history(clock = clock)
        h.push("h", 1, 1)
        clock.tick(200)
        h.push("he", 2, 2)
        clock.tick(200)
        h.push("hel", 3, 3)
        clock.tick(200)
        h.push("hell", 4, 4)
        assertEquals("typing run is one entry", 1, h.size)
        assertFalse("single entry cannot undo", h.canUndo)
        assertEquals("hell", h.current?.text)
        assertEquals(4, h.current?.selectionStart)
    }

    @Test
    fun pauseBreaksCoalescingAndDeletionStartsNewEntry() {
        val clock = FakeClock()
        val h = history(clock = clock)
        h.push("hello", 5, 5)
        clock.tick(2000) // past the 1500 ms window
        h.push("hello!", 6, 6)
        assertEquals("pause starts a new entry", 2, h.size)
        clock.tick(100)
        h.push("hell", 4, 4) // deletion, not an append
        assertEquals("deletion starts a new entry", 3, h.size)
        // undo() returns the entry stepped back TO, not the one left behind.
        assertEquals("hello!", h.undo()?.text)
        assertEquals("hello", h.undo()?.text)
        assertNull(h.undo())
    }

    @Test
    fun maxEntriesDropsOldest() {
        val clock = FakeClock()
        val h = history(maxEntries = 3, clock = clock)
        h.push("1", 1, 1)
        clock.tick(2000)
        h.push("12", 2, 2)
        clock.tick(2000)
        h.push("123", 3, 3)
        clock.tick(2000)
        h.push("1234", 4, 4)
        assertEquals(3, h.size)
        assertEquals("1234", h.current?.text)
        assertEquals("123", h.undo()?.text)
        assertEquals("12", h.undo()?.text)
        assertNull("oldest entry '1' was dropped", h.undo())
    }

    @Test
    fun clearEmptiesHistoryAndSelectionIsRestored() {
        val clock = FakeClock()
        val h = history(clock = clock)
        h.push("abc", 3, 3)
        clock.tick(2000)
        h.push("abcd", 4, 4)
        val back = h.undo()
        assertEquals(3, back?.selectionStart)
        assertEquals(3, back?.selectionEnd)
        h.clear()
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertNull(h.current)
        assertNull(h.undo())
    }

    @Test
    fun emptyHistoryHasNoUndoOrRedo() {
        val h = history()
        assertFalse(h.canUndo)
        assertFalse(h.canRedo)
        assertNull(h.undo())
        assertNull(h.redo())
    }
}
