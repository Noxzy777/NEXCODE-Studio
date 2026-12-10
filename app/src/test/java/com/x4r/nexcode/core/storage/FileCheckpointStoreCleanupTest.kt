package com.x4r.nexcode.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * 0.9.9, Equipe D (M-06): checkpoint cleanup used when a workspace is
 * forgotten (deleteAll) and by the stale-staging sweep (purgeExpired).
 */
class FileCheckpointStoreCleanupTest {

    private fun newStore(): Pair<FileCheckpointStore, java.io.File> {
        val root = Files.createTempDirectory("nexcode-checkpoints").toFile()
        return FileCheckpointStore(root) to root
    }

    @Test fun `deleteAll removes every checkpoint and nothing else`() {
        val (store, root) = newStore()
        try {
            store.create("s1", "one", mapOf("A.kt" to "1"))
            store.create("s2", "two", mapOf("B.kt" to "2"))
            val stray = java.io.File(root, "not-a-checkpoint").apply { mkdirs() }
            val deleted = store.deleteAll()
            assertEquals(2, deleted)
            assertTrue(stray.exists())
            assertTrue(store.list("s1").isEmpty())
            assertTrue(store.list("s2").isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `deleteAll on an empty store deletes nothing`() {
        val (store, root) = newStore()
        try {
            assertEquals(0, store.deleteAll())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `purgeExpired deletes only checkpoints older than the cutoff`() {
        val (store, root) = newStore()
        try {
            val hour = 60L * 60 * 1000
            val old = store.create("s1", "old", mapOf("A.kt" to "1"))
            val fresh = store.create("s1", "fresh", mapOf("A.kt" to "2"))
            backdateCheckpoint(java.io.File(root, old.id), 25 * hour)
            val deleted = store.purgeExpired(24 * hour)
            assertEquals(1, deleted)
            assertNull(store.restore(old.id))
            assertEquals("2", store.restore(fresh.id)?.get("A.kt"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `purgeExpired keeps a checkpoint newer than the cutoff`() {
        val (store, root) = newStore()
        try {
            val hour = 60L * 60 * 1000
            store.create("s1", "fresh", mapOf("A.kt" to "1"))
            assertEquals(0, store.purgeExpired(24 * hour))
            assertEquals(1, store.list("s1").size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `purgeExpired ignores a stray symlink-looking entry`() {
        val (store, root) = newStore()
        try {
            val hour = 60L * 60 * 1000
            val target = java.io.File(root, "real-target").apply { mkdirs() }
            // A directory whose name is not a valid checkpoint id is never
            // touched, even if it is old.
            target.setLastModified(System.currentTimeMillis() - 25 * hour)
            assertEquals(0, store.purgeExpired(24 * hour))
            assertTrue(target.exists())
        } finally {
            root.deleteRecursively()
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
