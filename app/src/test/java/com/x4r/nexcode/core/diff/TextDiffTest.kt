package com.x4r.nexcode.core.diff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextDiffTest {

    @Test fun `identical texts produce no hunks`() {
        assertTrue(TextDiff.computeDiff("a\nb\n", "a\nb\n").isEmpty())
    }

    @Test fun `single line change produces one hunk with context`() {
        val hunks = TextDiff.computeDiff("a\nb\nc\nd\ne\nf\ng\n", "a\nb\nc\nD\ne\nf\ng\n")
        assertEquals(1, hunks.size)
        val hunk = hunks[0]
        assertEquals(1, hunk.oldStart) // hunk starts at line 1: 3 context lines before the change
        assertTrue(hunk.lines.any { it.kind == DiffKind.REMOVED && it.text == "d" })
        assertTrue(hunk.lines.any { it.kind == DiffKind.ADDED && it.text == "D" })
        assertEquals(6, hunk.lines.count { it.kind == DiffKind.CONTEXT }) // 3 before + 3 after
    }

    @Test fun `applyAll reproduces the new text`() {
        val old = "package demo\n\nfun main() {\n    println(1)\n}\n"
        val new = "package demo\n\nfun main() {\n    println(2)\n    println(3)\n}\n"
        val hunks = TextDiff.computeDiff(old, new)
        assertEquals(new, TextDiff.applyAll(old, hunks))
    }

    @Test fun `applyHunk applies only that hunk`() {
        val old = "one\ntwo\nthree\nfour\nfive\nsix\nseven\neight\nnine\nten\n"
        val new = "ONE\ntwo\nthree\nfour\nfive\nsix\nseven\neight\nnine\nTEN\n"
        val hunks = TextDiff.computeDiff(old, new)
        assertEquals(2, hunks.size)
        val onlyFirst = TextDiff.applyHunk(old, hunks[0])
        assertTrue(onlyFirst.startsWith("ONE\ntwo\n"))
        assertTrue(onlyFirst.endsWith("ten\n"))
        val onlySecond = TextDiff.applyHunk(old, hunks[1])
        assertTrue(onlySecond.startsWith("one\ntwo\n"))
        assertTrue(onlySecond.endsWith("TEN\n"))
    }

    @Test fun `pure addition hunk inserts at the right place`() {
        val old = "a\nc\n"
        val new = "a\nb\nc\n"
        val hunks = TextDiff.computeDiff(old, new)
        assertEquals(1, hunks.size)
        assertEquals(new, TextDiff.applyAll(old, hunks))
    }

    @Test fun `pure deletion removes the lines`() {
        val old = "a\nb\nc\n"
        val new = "a\nc\n"
        assertEquals(new, TextDiff.applyAll(old, TextDiff.computeDiff(old, new)))
    }

    @Test fun `huge inputs collapse to a single whole-file hunk`() {
        val old = (1..3000).joinToString("\n") { "line $it" } + "\n"
        val new = old.replace("line 1500", "line 1500 changed")
        val hunks = TextDiff.computeDiff(old, new)
        assertEquals(1, hunks.size)
        assertEquals(new, TextDiff.applyAll(old, hunks))
    }
}
