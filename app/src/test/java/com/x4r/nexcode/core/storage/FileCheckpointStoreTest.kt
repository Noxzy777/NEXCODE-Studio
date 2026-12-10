package com.x4r.nexcode.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class FileCheckpointStoreTest {

    private fun newStore(): Pair<FileCheckpointStore, java.io.File> {
        val root = Files.createTempDirectory("nexcode-checkpoints").toFile()
        return FileCheckpointStore(root) to root
    }

    @Test fun `create and restore round-trips contents`() {
        val (store, root) = newStore()
        val checkpoint = store.create("s1", "antes de aplicar", mapOf("Main.kt" to "fun a() {}", "sub/Util.kt" to "object U"))
        val restored = store.restore(checkpoint.id)!!
        assertEquals("fun a() {}", restored["Main.kt"])
        assertEquals("object U", restored["sub/Util.kt"])
        root.deleteRecursively()
    }

    @Test fun `list returns only the session checkpoints newest first`() {
        val (store, root) = newStore()
        store.create("s1", "primeiro", mapOf("A.kt" to "1"))
        Thread.sleep(5)
        store.create("s1", "segundo", mapOf("A.kt" to "2"))
        store.create("s2", "outra sessão", mapOf("A.kt" to "9"))
        val listed = store.list("s1")
        assertEquals(2, listed.size)
        assertEquals("segundo", listed[0].label)
        root.deleteRecursively()
    }

    @Test fun `delete removes the checkpoint`() {
        val (store, root) = newStore()
        val checkpoint = store.create("s1", "x", mapOf("A.kt" to "1"))
        assertTrue(store.delete(checkpoint.id))
        assertNull(store.restore(checkpoint.id))
        root.deleteRecursively()
    }

    @Test fun `restore of a missing checkpoint is null`() {
        val (store, root) = newStore()
        assertNull(store.restore("cp-does-not-exist"))
        root.deleteRecursively()
    }

    @Test fun `unsafe paths are rejected`() {
        val (store, root) = newStore()
        var rejected = false
        try {
            store.create("s1", "x", mapOf("../evil.txt" to "x"))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        root.deleteRecursively()
    }

    @Test fun `restore rejects a snapshot whose content hash changed`() {
        val (store, root) = newStore()
        val checkpoint = store.create("s1", "x", mapOf("src/Main.kt" to "original"))
        val snapshot = root.resolve(checkpoint.id).resolve("files/src/Main.kt")
        snapshot.writeText("tampered")

        assertNull(store.restore(checkpoint.id))
        assertTrue(store.list("s1").isEmpty())
        root.deleteRecursively()
    }

    @Test fun `restore refuses symlinked nested snapshot directories`() {
        val (store, root) = newStore()
        val outside = Files.createTempDirectory("nexcode-checkpoint-outside-child")
        val checkpoint = store.create("s1", "x", mapOf("src/Main.kt" to "original"))
        val filesDir = root.resolve(checkpoint.id).toPath().resolve("files")
        val originalDir = filesDir.resolve("src")
        val movedDir = root.resolve(checkpoint.id).toPath().resolve("src-original")
        Files.move(originalDir, movedDir)
        Files.createSymbolicLink(originalDir, outside)
        assertNull(store.restore(checkpoint.id))
        assertTrue(outside.toFile().listFiles().orEmpty().isEmpty())
        root.deleteRecursively()
        outside.toFile().deleteRecursively()
    }

    @Test fun `symlinked checkpoint root is refused`() {
        val temp = Files.createTempDirectory("nexcode-checkpoint-link")
        val outside = Files.createTempDirectory("nexcode-checkpoint-outside")
        val link = temp.resolve("linked-root")
        Files.createSymbolicLink(link, outside)
        val store = FileCheckpointStore(link.toFile())
        var rejected = false
        try {
            store.create("s1", "x", mapOf("Main.kt" to "secret"))
        } catch (_: IllegalArgumentException) {
            rejected = true
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue(rejected)
        assertTrue(outside.toFile().listFiles().orEmpty().isEmpty())
        temp.toFile().deleteRecursively()
        outside.toFile().deleteRecursively()
    }
}
