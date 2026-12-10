package com.x4r.nexcode.core.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDiagnosticsTest {

    @Test
    fun unclosedBraceReportsItsLine() {
        val text = "fun main() {\n    val x = 1\n"
        val diags = EditorDiagnostics.analyze(text)
        val brace = diags.firstOrNull { it.message.contains("Unclosed '{'") }
        assertTrue("expected an unclosed-brace error", brace != null)
        assertEquals(DiagnosticSeverity.ERROR, brace!!.severity)
        assertEquals(1, brace.line)
    }

    @Test
    fun mismatchedCloserReportsItsLine() {
        val text = "fun f() {\n    val a = listOf(1, 2]\n}\n"
        val diags = EditorDiagnostics.analyze(text)
        val mismatch = diags.firstOrNull { it.message.contains("Mismatched closing ']'") }
        assertTrue("expected a mismatched-closer error", mismatch != null)
        assertEquals(2, mismatch!!.line)
    }

    @Test
    fun bracketsInsideStringsAndCommentsAreIgnored() {
        val text = "val s = \"( unbalanced [ here\"\n// } comment with brace\nfun f() { }\n"
        val diags = EditorDiagnostics.analyze(text)
        assertTrue(
            "no bracket errors expected, got: $diags",
            diags.none { it.severity == DiagnosticSeverity.ERROR }
        )
    }

    @Test
    fun balancedCodeProducesNoBracketErrors() {
        val text = "fun f(a: Int): Int {\n    return (a + 1) * listOf(1)[0]\n}\n"
        val diags = EditorDiagnostics.analyze(text)
        assertTrue("expected no diagnostics, got: $diags", diags.isEmpty())
    }

    @Test
    fun longLineTrailingWhitespaceAndMissingNewline() {
        val longLine = "x".repeat(201)
        val text = "$longLine \nshort\nno-newline"
        val diags = EditorDiagnostics.analyze(text)
        val long = diags.firstOrNull { it.message.startsWith("Line exceeds 200") }
        assertTrue("long line warning", long != null)
        assertEquals(DiagnosticSeverity.WARNING, long!!.severity)
        assertEquals(1, long.line)
        val trailing = diags.firstOrNull { it.message == "Trailing whitespace" }
        assertTrue("trailing whitespace warning", trailing != null)
        assertEquals(1, trailing!!.line)
        val newline = diags.firstOrNull { it.message.contains("does not end with a newline") }
        assertTrue("missing final newline info", newline != null)
        assertEquals(DiagnosticSeverity.INFO, newline!!.severity)
        assertEquals(3, newline.line)
    }

    @Test
    fun emptyTextHasNoDiagnostics() {
        assertTrue(EditorDiagnostics.analyze("").isEmpty())
        assertTrue(EditorDiagnostics.analyze("clean\ntext\n").isEmpty())
    }

    @Test
    fun unmatchedCloserWithEmptyStack() {
        val text = "val x = 1)\n"
        val diags = EditorDiagnostics.analyze(text)
        assertEquals(1, diags.size)
        assertEquals(DiagnosticSeverity.ERROR, diags[0].severity)
        assertEquals(1, diags[0].line)
        assertTrue(diags[0].message.contains("Unmatched closing ')'"))
    }
}
