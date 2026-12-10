package com.x4r.nexcode.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * 0.9.9, Equipe D (M-06): staging must never copy credential-bearing files
 * into the app-private staging area, preview staging must be prunable, and
 * stale staging must expire. Pure file logic — no Android runtime needed.
 */
class WorkspaceStagingFilterTest {

    // ---- isExcludedFromStaging ----

    @Test fun `ordinary source files are staged`() {
        assertFalse(WorkspaceRepository.isExcludedFromStaging("Main.kt", false))
        assertFalse(WorkspaceRepository.isExcludedFromStaging("src/util/Helper.kt", false))
        assertFalse(WorkspaceRepository.isExcludedFromStaging("index.html", false))
        assertFalse(WorkspaceRepository.isExcludedFromStaging("styles/main.css", false))
    }

    @Test fun `env files are excluded at any depth`() {
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".env", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".env.production", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("src/.env", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".env.local", false))
    }

    @Test fun `credential directories and their contents are excluded`() {
        assertTrue(WorkspaceRepository.isExcludedFromStaging("secrets", true))
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".ssh", true))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("credentials", true))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("secrets/api.json", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".ssh/id_rsa", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("nested/credentials/token.txt", false))
    }

    @Test fun `key material and service account files are excluded`() {
        assertTrue(WorkspaceRepository.isExcludedFromStaging("cert.pem", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("app.keystore", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("release.jks", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("service-account.json", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("google-services.json", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("src/credentials.json", false))
    }

    @Test fun `generated directories stay excluded by name at any depth`() {
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".git", true))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("build", true))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("sub/.git", true))
        assertTrue(WorkspaceRepository.isExcludedFromStaging(".gradle", true))
        assertFalse(WorkspaceRepository.isExcludedFromStaging("src/build.gradle.kts", false))
    }

    @Test fun `unsafe paths fail closed`() {
        assertTrue(WorkspaceRepository.isExcludedFromStaging("../evil.txt", false))
        assertTrue(WorkspaceRepository.isExcludedFromStaging("/abs/path.txt", false))
    }

    @Test fun `node_modules is still staged (existing behaviour, out of scope)`() {
        // M-06 only adds the sensitive-file filter; generated-directory policy
        // for dependency trees is unchanged.
        assertFalse(WorkspaceRepository.isExcludedFromStaging("node_modules", true))
    }

    // ---- deleteStalePreviewDirectories ----

    @Test fun `stale preview dirs are deleted except the current one`() {
        val cacheDir = Files.createTempDirectory("nexcode-cache").toFile()
        try {
            val old1 = java.io.File(cacheDir, "nexcode-preview-assets-1").apply { mkdirs() }
            java.io.File(cacheDir, "nexcode-preview-assets-2").apply { mkdirs() }
            val keep = java.io.File(cacheDir, "nexcode-preview-assets-3").apply { mkdirs() }
            val other = java.io.File(cacheDir, "something-else").apply { mkdirs() }
            val deleted = WorkspaceRepository.deleteStalePreviewDirectories(cacheDir, except = keep)
            assertEquals(2, deleted)
            assertFalse(old1.exists())
            assertTrue(keep.exists())
            assertTrue(other.exists())
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test fun `null except deletes every preview dir`() {
        val cacheDir = Files.createTempDirectory("nexcode-cache").toFile()
        try {
            java.io.File(cacheDir, "nexcode-preview-assets-1").apply { mkdirs() }
            java.io.File(cacheDir, "nexcode-preview-assets-2").apply { mkdirs() }
            val deleted = WorkspaceRepository.deleteStalePreviewDirectories(cacheDir, except = null)
            assertEquals(2, deleted)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    // ---- purgeStaleStaging ----

    @Test fun `expiry sweep removes only stale entries`() {
        val cacheDir = Files.createTempDirectory("nexcode-cache").toFile()
        val filesDir = Files.createTempDirectory("nexcode-files").toFile()
        try {
            val hour = 60L * 60 * 1000
            val oldPreview = java.io.File(cacheDir, "nexcode-preview-assets-old").apply { mkdirs() }
            val freshPreview = java.io.File(cacheDir, "nexcode-preview-assets-fresh").apply { mkdirs() }
            val oldBuild = java.io.File(cacheDir, "nexcode-build-staging").apply { mkdirs() }
            oldPreview.setLastModified(System.currentTimeMillis() - 25 * hour)
            oldBuild.setLastModified(System.currentTimeMillis() - 25 * hour)
            val backupDir = java.io.File(filesDir, "saf-write-backups").apply { mkdirs() }
            val oldBackup = java.io.File(backupDir, "saf-aaa.bak").apply { writeText("old") }
            val freshBackup = java.io.File(backupDir, "saf-bbb.bak").apply { writeText("fresh") }
            oldBackup.setLastModified(System.currentTimeMillis() - 25 * hour)
            val store = FileCheckpointStore(java.io.File(filesDir, "checkpoints"))
            val oldCheckpoint = store.create("s1", "old", mapOf("A.kt" to "1"))
            val freshCheckpoint = store.create("s1", "fresh", mapOf("A.kt" to "2"))
            backdateCheckpoint(java.io.File(filesDir, "checkpoints/${oldCheckpoint.id}"), 25 * hour)

            val removed = WorkspaceRepository.purgeStaleStaging(cacheDir, filesDir, 24 * hour)
            assertEquals(4, removed)
            assertFalse(oldPreview.exists())
            assertTrue(freshPreview.exists())
            assertFalse(oldBuild.exists())
            assertFalse(oldBackup.exists())
            assertTrue(freshBackup.exists())
            assertEquals(null, store.restore(oldCheckpoint.id))
            assertEquals("2", store.restore(freshCheckpoint.id)?.get("A.kt"))
        } finally {
            cacheDir.deleteRecursively()
            filesDir.deleteRecursively()
        }
    }

    private fun backdateCheckpoint(dir: java.io.File, ageMillis: Long) {
        val manifest = java.io.File(dir, "manifest.txt")
        val rewritten = manifest.readLines(Charsets.UTF_8).joinToString("\n") { line ->
            if (line.startsWith("created=")) "created=${System.currentTimeMillis() - ageMillis}" else line
        }
        manifest.writeText(rewritten + "\n")
    }
}
