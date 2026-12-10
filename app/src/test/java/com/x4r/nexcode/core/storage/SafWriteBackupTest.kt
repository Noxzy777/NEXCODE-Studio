package com.x4r.nexcode.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.9, Equipe D (M-08): SAF write backups are named from the document id
 * alone — deterministic, distinct per document, and always filesystem-safe
 * (document ids contain ':' and '/' on path-based providers).
 */
class SafWriteBackupTest {

    @Test fun `backup name is deterministic for the same document`() {
        val first = WorkspaceRepository.safBackupFileName("primary:Download/App.kt")
        val second = WorkspaceRepository.safBackupFileName("primary:Download/App.kt")
        assertEquals(first, second)
    }

    @Test fun `backup names differ between documents`() {
        val a = WorkspaceRepository.safBackupFileName("primary:Download/A.kt")
        val b = WorkspaceRepository.safBackupFileName("primary:Download/B.kt")
        assertNotEquals(a, b)
    }

    @Test fun `backup name is filesystem-safe`() {
        val name = WorkspaceRepository.safBackupFileName("primary:Download/sub/App.kt")
        assertTrue(name.startsWith("saf-"))
        assertTrue(name.endsWith(".bak"))
        assertTrue(name.none { it == '/' || it == '\\' || it == ':' || it == '\u0000' })
    }

    @Test fun `backup name is stable across equivalent ids`() {
        // The same document id string always maps to the same backup file,
        // so a later save overwrites the previous backup instead of piling up.
        val names = (1..3).map { WorkspaceRepository.safBackupFileName("tree:doc-123") }.toSet()
        assertEquals(1, names.size)
    }
}
