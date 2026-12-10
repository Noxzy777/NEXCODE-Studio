package com.x4r.nexcode.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedPatchTest {

    private val base = "line1\nline2\nline3\nline4\n"

    @Test fun `applies a simple hunk`() {
        val patch = "--- a/Main.kt\n+++ b/Main.kt\n@@ -2,2 +2,2 @@\n line2\n-line3\n+line3 changed\n"
        val result = UnifiedPatch.applyPatch(mapOf("Main.kt" to base), patch)
        assertTrue(result is PatchApplyResult.Applied)
        val applied = result as PatchApplyResult.Applied
        assertEquals("line1\nline2\nline3 changed\nline4\n", applied.newContents["Main.kt"])
    }

    @Test fun `creates a new file from dev null`() {
        val patch = "--- /dev/null\n+++ b/New.kt\n@@ -0,0 +1,2 @@\n+package demo\n+fun main() {}\n"
        val result = UnifiedPatch.applyPatch(emptyMap(), patch)
        assertTrue(result is PatchApplyResult.Applied)
        assertEquals("package demo\nfun main() {}\n", (result as PatchApplyResult.Applied).newContents["New.kt"])
    }

    @Test fun `deletes a file`() {
        val patch = "--- a/Old.kt\n+++ /dev/null\n@@ -1,1 +0,0 @@\n-old\n"
        val result = UnifiedPatch.applyPatch(mapOf("Old.kt" to "old\n"), patch)
        assertTrue(result is PatchApplyResult.Applied)
        val applied = result as PatchApplyResult.Applied
        assertTrue("Old.kt" in applied.deleted)
        assertTrue("Old.kt" !in applied.newContents)
    }

    @Test fun `mismatched context fails atomically`() {
        val patch = "--- a/Main.kt\n+++ b/Main.kt\n@@ -2,2 +2,2 @@\n line2\n-lineX\n+line3 changed\n"
        val result = UnifiedPatch.applyPatch(mapOf("Main.kt" to base), patch)
        assertTrue(result is PatchApplyResult.Failed)
        assertTrue((result as PatchApplyResult.Failed).failures.isNotEmpty())
    }

    @Test fun `whitespace drift in context still matches`() {
        val drifted = "line1\nline2   \nline3\nline4\n"
        val patch = "--- a/Main.kt\n+++ b/Main.kt\n@@ -2,2 +2,2 @@\n line2\n-line3\n+line3 changed\n"
        val result = UnifiedPatch.applyPatch(mapOf("Main.kt" to drifted), patch)
        assertTrue(result is PatchApplyResult.Applied)
    }

    @Test fun `repeated file sections fail`() {
        val patch = "--- a/Main.kt\n+++ b/Main.kt\n@@ -1,1 +1,1 @@\n-line1\n+line1b\n--- a/Main.kt\n+++ b/Main.kt\n@@ -2,1 +2,1 @@\n-line2\n+line2b\n"
        assertTrue(UnifiedPatch.applyPatch(mapOf("Main.kt" to base), patch) is PatchApplyResult.Failed)
    }

    @Test fun `empty patch fails`() {
        assertTrue(UnifiedPatch.applyPatch(mapOf("Main.kt" to base), "nothing here\n") is PatchApplyResult.Failed)
    }

    @Test fun `path traversal in patch is rejected during parsing`() {
        val patch = "--- a/../../outside.txt\n+++ b/../../outside.txt\n@@ -1 +1 @@\n-old\n+new\n"
        org.junit.Assert.assertThrows(PatchException::class.java) { UnifiedPatch.parsePatch(patch) }
    }

    @Test fun `absolute windows and empty path segments are rejected`() {
        listOf("/etc/passwd", "C:/outside.txt", "src\\Main.kt", "src//Main.kt", "./Main.kt")
            .forEach { path ->
                val patch = "--- a/$path\n+++ b/$path\n@@ -1 +1 @@\n-old\n+new\n"
                org.junit.Assert.assertThrows("must reject $path", PatchException::class.java) {
                    UnifiedPatch.parsePatch(patch)
                }
            }
    }

    @Test fun `multi-edit via FuzzyEdit applies in order`() {
        val text = "val a = 1\nval b = 2\n"
        val r1 = FuzzyEdit.replace(text, "val a = 1", "val a = 10", false) as FuzzyEdit.Result.Ok
        val r2 = FuzzyEdit.replace(r1.newText, "val b = 2", "val b = 20", false) as FuzzyEdit.Result.Ok
        assertEquals("val a = 10\nval b = 20\n", r2.newText)
    }
}
