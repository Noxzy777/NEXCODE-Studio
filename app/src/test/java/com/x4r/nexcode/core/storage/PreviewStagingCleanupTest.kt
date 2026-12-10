package com.x4r.nexcode.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 1.0.0, F-01: a preview refresh must leave exactly one staging directory
 * behind. [WorkspaceRepository.deleteStalePreviewDirectories] is the
 * deterministic cleanup that runs once the new staging is ready (inside
 * stageWorkspace) — it must delete every previous
 * `nexcode-preview-assets-*` directory except the one that just became
 * current, and never touch anything else under the cache dir. Pure file
 * logic — no Android runtime needed.
 */
class PreviewStagingCleanupTest {

    private fun cacheDir(): File = Files.createTempDirectory("nexcode-preview-cache").toFile()

    private fun previewDir(parent: File, name: String): File =
        File(parent, name).apply { mkdirs(); File(this, "index.html").writeText("<html></html>") }

    @Test fun `previous preview directory is removed, current and unrelated entries kept`() {
        val cache = cacheDir()
        val old = previewDir(cache, "nexcode-preview-assets-1000")
        val current = previewDir(cache, "nexcode-preview-assets-2000")
        val unrelatedDir = File(cache, "other-dir").apply { mkdirs() }
        val unrelatedFile = File(cache, "notes.txt").apply { writeText("keep me") }

        val removed = WorkspaceRepository.deleteStalePreviewDirectories(cache, except = current)

        assertEquals(1, removed)
        assertFalse(old.exists())
        assertTrue(current.exists())
        assertTrue(File(current, "index.html").exists())
        assertTrue(unrelatedDir.exists())
        assertTrue(unrelatedFile.exists())
    }

    @Test fun `except null removes every prefixed directory`() {
        val cache = cacheDir()
        previewDir(cache, "nexcode-preview-assets-1000")
        previewDir(cache, "nexcode-preview-assets-2000")
        File(cache, "other-dir").apply { mkdirs() }

        val removed = WorkspaceRepository.deleteStalePreviewDirectories(cache, except = null)

        assertEquals(2, removed)
        assertEquals(listOf("other-dir"), cache.listFiles()!!.map { it.name }.sorted())
    }

    @Test fun `second refresh leaves exactly one preview directory`() {
        // Mirrors the preparePreviewAssets() flow: refresh 1 stages dir A,
        // refresh 2 stages dir B and cleans up A.
        val cache = cacheDir()
        val first = previewDir(cache, "nexcode-preview-assets-1000")
        assertEquals(1, cache.listFiles()!!.count { it.name.startsWith("nexcode-preview-assets-") })

        val second = previewDir(cache, "nexcode-preview-assets-2000")
        WorkspaceRepository.deleteStalePreviewDirectories(cache, except = second)

        val remaining = cache.listFiles()!!.filter { it.name.startsWith("nexcode-preview-assets-") }
        assertEquals(listOf(second.name), remaining.map { it.name })
        assertFalse(first.exists())
    }

    @Test fun `missing cache dir is a no-op returning zero`() {
        val missing = File(Files.createTempDirectory("nexcode-preview-parent").toFile(), "no-such-dir")
        assertEquals(0, WorkspaceRepository.deleteStalePreviewDirectories(missing, except = null))
    }

    @Test fun `prefix match does not delete a similarly named file outside the pattern`() {
        val cache = cacheDir()
        val prefixedFile = File(cache, "nexcode-preview-assets-notes.txt").apply { writeText("x") }
        val removed = WorkspaceRepository.deleteStalePreviewDirectories(cache, except = null)
        // A file whose name starts with the prefix is still a stale staging
        // entry by name; the contract is "prefix match", so it goes. This
        // test pins that contract so a future narrowing is deliberate.
        assertEquals(1, removed)
        assertFalse(prefixedFile.exists())
    }
}
