package com.x4r.nexcode.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * VERIFY step (s5) diagnostics (1.0.0, spec §2 / Apêndice A — observation
 * checked, NOT a bug).
 *
 * The spec asked to verify whether `resolveAgentReview()` diagnoses the OLD
 * content. It does not: by the time the review runs, `ProposedDiff.oldContent`
 * already holds the content just written to disk — `applyProposedDiff`
 * reassigns it (`oldContent = newContent`) before calling the review, while
 * `checkpointContent` keeps the pre-apply original. These tests pin that
 * invariant through the pure helper the review calls: a diff whose
 * `oldContent` is the new (fixed) content must yield its errors, and an
 * unchanged diff (`oldContent == checkpointContent`) is never diagnosed,
 * even if its content is broken.
 *
 * The ViewModel itself needs an Android Application and is not unit-testable
 * here — the pure helper it calls is tested instead (same pattern as
 * ChatSessionRedactionTest).
 */
class AgentVerifyDiagnosticsTest {

    private fun diff(oldContent: String, checkpointContent: String, newContent: String = oldContent) =
        ProposedDiff(
            id = "d1",
            path = "a.kt",
            oldContent = oldContent,
            newContent = newContent,
            hunks = emptyList(),
            documentId = "doc1",
            workspaceTreeUri = "content://tree",
            workspaceRootDocumentId = "root",
            baseSha256 = "abc",
            baseLastModifiedMillis = null,
            baseSizeBytes = null,
            mimeType = "text/plain",
            canDelete = false,
            checkpointContent = checkpointContent
        )

    @Test fun `clean applied content yields no errors`() {
        // oldContent is the content just written (balanced, ends with \n).
        val applied = diff(oldContent = "fun foo() {}\n", checkpointContent = "fun foo() {\n")
        assertEquals(0, countVerifyDiagnosticsErrors(listOf(applied)))
    }

    @Test fun `error in the applied content fails VERIFY`() {
        // The applied content has an unclosed brace: VERIFY must see it.
        // This is the behaviour the spec asked to verify — the diagnosis
        // runs over the NEW content, not the pre-apply text.
        val applied = diff(oldContent = "fun foo() {\n", checkpointContent = "fun foo() {}\n")
        assertTrue(countVerifyDiagnosticsErrors(listOf(applied)) >= 1)
    }

    @Test fun `unchanged diff is never diagnosed even when broken`() {
        // Nothing was applied (oldContent == checkpointContent), so the file
        // is not the agent's change — its pre-existing error must not fail
        // the step.
        val untouched = diff(oldContent = "fun foo() {\n", checkpointContent = "fun foo() {\n")
        assertEquals(0, countVerifyDiagnosticsErrors(listOf(untouched)))
    }

    @Test fun `warning-only applied content does not fail VERIFY`() {
        // Trailing whitespace is a WARNING; only ERROR counts.
        val applied = diff(oldContent = "fun foo() {} \n", checkpointContent = "fun foo() {}\n")
        assertEquals(0, countVerifyDiagnosticsErrors(listOf(applied)))
    }

    @Test fun `mixed changed-clean and unchanged-broken yields no errors`() {
        val changedClean = diff(oldContent = "fun a() {}\n", checkpointContent = "fun a() {\n")
        val unchangedBroken = diff(oldContent = "fun b() {\n", checkpointContent = "fun b() {\n")
        assertEquals(0, countVerifyDiagnosticsErrors(listOf(changedClean, unchangedBroken)))
    }

    @Test fun `errors from several changed files are all counted`() {
        val first = diff(oldContent = "fun a() {\n", checkpointContent = "fun a() {}\n")
        val second = diff(oldContent = "fun b() {\n", checkpointContent = "fun b() {}\n")
        assertEquals(2, countVerifyDiagnosticsErrors(listOf(first, second)))
    }
}
