package com.x4r.nexcode.core.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindReplaceTest {

    @Test
    fun findAllCountsAndPositions() {
        val ranges = FindReplace.findAll("banana bandana", "ana", matchCase = true)
        assertEquals(2, ranges.size)
        assertEquals(1, ranges[0].first)
        assertEquals(3, ranges[0].last)
        assertEquals(11, ranges[1].first)
        assertEquals(13, ranges[1].last)
        val result = FindReplace.find("banana bandana", "ana", matchCase = true)
        assertEquals(FindResult(count = 2, positions = listOf(1, 11)), result)
    }

    @Test
    fun matchCaseDistinguishesCase() {
        val text = "Val val VAL"
        assertEquals(1, FindReplace.findAll(text, "val", matchCase = true).size)
        assertEquals(3, FindReplace.findAll(text, "val", matchCase = false).size)
        assertEquals(1, FindReplace.findAll(text, "VAL", matchCase = true).size)
    }

    @Test
    fun wholeWordSkipsSubstrings() {
        val text = "val value val"
        assertEquals(3, FindReplace.findAll(text, "val", matchCase = true).size)
        assertEquals(2, FindReplace.findAll(text, "val", matchCase = true, wholeWord = true).size)
        assertEquals(0, FindReplace.findAll(text, "alu", matchCase = true, wholeWord = true).size)
    }

    @Test
    fun replaceAllReplacesAndCounts() {
        val (replaced, count) = FindReplace.replaceAll("aAaA", "a", "b", matchCase = false)
        assertEquals("bbbb", replaced)
        assertEquals(4, count)
        val (same, zero) = FindReplace.replaceAll("hello", "z", "b", matchCase = true)
        assertEquals("hello", same)
        assertEquals(0, zero)
        val (caseKept, one) = FindReplace.replaceAll("Val val", "val", "x", matchCase = true)
        assertEquals("Val x", caseKept)
        assertEquals(1, one)
    }

    @Test
    fun nextPositionFindsNextAndWraps() {
        val positions = FindReplace.findAll("one two one three one", "one", matchCase = true)
        assertEquals(listOf(0, 8, 18), positions.map { it.first })
        assertEquals(8, FindReplace.nextPosition(positions, cursor = 1))
        assertEquals(0, FindReplace.nextPosition(positions, cursor = 0))
        assertEquals(0, FindReplace.nextPosition(positions, cursor = 20, wrap = true))
        assertNull(FindReplace.nextPosition(positions, cursor = 20, wrap = false))
        assertNull(FindReplace.nextPosition(emptyList(), cursor = 0))
    }

    @Test
    fun emptyQueryFindsNothingAndOverlappingMatchesDoNotDoubleCount() {
        assertTrue(FindReplace.findAll("hello", "", matchCase = true).isEmpty())
        assertEquals(1, FindReplace.findAll("aaa", "aa", matchCase = true).size)
        assertEquals(0, FindReplace.findAll("hi", "hello", matchCase = true).size)
    }
}
