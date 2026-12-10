package com.x4r.nexcode.core.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentTabsTest {
    private fun document(content: String = "before") = OpenDocument(
        documentId = "doc-1",
        name = "Main.kt",
        content = content,
        savedContent = content,
        contentSha256 = OpenDocument.sha256Hex(content),
        canWrite = true,
        lastModifiedMillis = 1L,
        sizeBytes = content.toByteArray().size.toLong()
    )

    @Test fun `markSaved records provider metadata and clears dirty state`() {
        val tabs = DocumentTabs()
        tabs.open(document())
        tabs.updateContent("doc-1", "saved content")
        assertTrue(tabs.isDirty("doc-1"))
        tabs.markSaved("doc-1", lastModifiedMillis = 99L, sizeBytes = 42L)
        assertFalse(tabs.isDirty("doc-1"))

        val saved = tabs.get("doc-1")!!
        assertFalse(saved.isDirty)
        assertEquals("saved content", saved.savedContent)
        assertEquals(OpenDocument.sha256Hex("saved content"), saved.contentSha256)
        assertEquals(99L, saved.lastModifiedMillis)
        assertEquals(42L, saved.sizeBytes)
    }

    @Test fun `markSaved on missing tab is harmless`() {
        val tabs = DocumentTabs()
        tabs.markSaved("missing", lastModifiedMillis = 2L, sizeBytes = 3L)
        assertTrue(tabs.tabs.isEmpty())
    }
}
