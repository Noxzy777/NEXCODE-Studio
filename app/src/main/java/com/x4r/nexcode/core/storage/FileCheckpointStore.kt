package com.x4r.nexcode.core.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

data class Checkpoint(
    val id: String,
    val sessionId: String,
    val label: String,
    val createdAtMillis: Long,
    /** workspace-relative path -> content captured before the change. */
    val snapshots: Map<String, String>
)

/**
 * File-backed checkpoint store. Each checkpoint is created in a fresh private
 * directory; both the root and every path component are checked without
 * following symbolic links. The manifest is the authoritative file list and
 * every restored snapshot is SHA-256 verified before it is returned.
 */
class FileCheckpointStore(private val root: File) {

    fun create(sessionId: String, label: String, snapshots: Map<String, String>): Checkpoint {
        require(sessionId.isNotBlank()) { "Checkpoint session ID must not be blank." }
        ensureSafeRoot(create = true)
        val id = "cp-${System.currentTimeMillis()}-${(0..9999).random()}"
        val dir = File(root, id)
        Files.createDirectory(dir.toPath())
        try {
            val filesDir = File(dir, "files")
            Files.createDirectory(filesDir.toPath())
            val manifest = StringBuilder()
            val createdAt = System.currentTimeMillis()
            manifest.append("session=${sessionId.replace("\\n", " ").replace("\\r", " ")}\n")
            manifest.append("label=${label.replace("\\n", " ").replace("\\r", " ")}\n")
            manifest.append("created=$createdAt\n")
            for ((rawPath, content) in snapshots) {
                val safe = requireSafePath(rawPath)
                val target = resolveSnapshotTarget(filesDir, safe, createParents = true)
                Files.newOutputStream(target.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                manifest.append("${WorkspaceFileRules.sha256(content)}  $safe\n")
            }
            val manifestFile = File(dir, "manifest.txt")
            Files.newOutputStream(manifestFile.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { out ->
                out.write(manifest.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
            return Checkpoint(id, sessionId, label, createdAt, snapshots)
        } catch (error: Exception) {
            dir.deleteRecursively()
            throw error
        }
    }

    fun list(sessionId: String): List<Checkpoint> {
        if (!runCatching { ensureSafeRoot(create = false) }.getOrDefault(false)) return emptyList()
        return root.listFiles().orEmpty()
            .filter { child ->
                !Files.isSymbolicLink(child.toPath()) && Files.isDirectory(child.toPath(), LinkOption.NOFOLLOW_LINKS)
            }
            .mapNotNull { dir -> readCheckpoint(dir, sessionId) }
            .sortedByDescending { it.createdAtMillis }
    }

    /** Returns verified snapshot contents, or null if the checkpoint is absent/corrupt. */
    fun restore(checkpointId: String): Map<String, String>? {
        if (!isValidCheckpointId(checkpointId)) return null
        if (!runCatching { ensureSafeRoot(create = false) }.getOrDefault(false)) return null
        val dir = File(root, checkpointId)
        if (Files.isSymbolicLink(dir.toPath()) || !Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        val manifestFile = File(dir, "manifest.txt")
        if (Files.isSymbolicLink(manifestFile.toPath()) || !Files.isRegularFile(manifestFile.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        val lines = runCatching { manifestFile.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
        val filesDir = File(dir, "files")
        if (Files.isSymbolicLink(filesDir.toPath()) || !Files.isDirectory(filesDir.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        val result = linkedMapOf<String, String>()
        val entries = lines.dropWhile { !it.matches(Regex("^[0-9a-f]{64}  .+$")) }
            .filter { it.matches(Regex("^[0-9a-f]{64}  .+$")) }
        for (entry in entries) {
            val expectedHash = entry.substringBefore("  ")
            val path = entry.substringAfter("  ")
            val safe = runCatching { requireSafePath(path) }.getOrNull() ?: return null
            if (safe in result) return null
            val target = runCatching { resolveSnapshotTarget(filesDir, safe, createParents = false) }.getOrNull() ?: return null
            if (Files.isSymbolicLink(target.toPath()) || !Files.isRegularFile(target.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
            val content = runCatching { target.readText(Charsets.UTF_8) }.getOrNull() ?: return null
            if (!WorkspaceFileRules.sha256(content).equals(expectedHash, ignoreCase = true)) return null
            result[safe] = content
        }
        return result
    }

    fun delete(checkpointId: String): Boolean {
        if (!isValidCheckpointId(checkpointId)) return false
        if (!runCatching { ensureSafeRoot(create = false) }.getOrDefault(false)) return false
        val dir = File(root, checkpointId)
        if (Files.isSymbolicLink(dir.toPath())) return false
        return dir.deleteRecursively()
    }

    fun deleteSession(sessionId: String) {
        list(sessionId).forEach { delete(it.id) }
    }

    /**
     * Deletes every checkpoint directory under the root, whatever the session.
     * Used when a workspace is forgotten (M-06): checkpoints hold pre-change
     * snapshots of that workspace's files and must not outlive it. Only
     * directories with a valid checkpoint id are removed; anything else
     * (including symlinks) is left untouched. Returns the number deleted.
     */
    fun deleteAll(): Int {
        if (!runCatching { ensureSafeRoot(create = false) }.getOrDefault(false)) return 0
        var deleted = 0
        for (child in root.listFiles().orEmpty()) {
            if (!isValidCheckpointId(child.name)) continue
            if (Files.isSymbolicLink(child.toPath())) continue
            if (!Files.isDirectory(child.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            if (child.deleteRecursively()) deleted++
        }
        return deleted
    }

    /**
     * Deletes checkpoints older than [maxAgeMillis] (stale-staging sweep,
     * M-06). A checkpoint created by an active agent run is minutes old, so
     * a 24h default never deletes work in progress. Returns the number deleted.
     */
    fun purgeExpired(maxAgeMillis: Long): Int {
        require(maxAgeMillis > 0) { "maxAgeMillis must be positive." }
        if (!runCatching { ensureSafeRoot(create = false) }.getOrDefault(false)) return 0
        val cutoff = System.currentTimeMillis() - maxAgeMillis
        var deleted = 0
        for (child in root.listFiles().orEmpty()) {
            if (!isValidCheckpointId(child.name)) continue
            if (Files.isSymbolicLink(child.toPath())) continue
            if (!Files.isDirectory(child.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            val createdAt = readCreatedAtMillis(child) ?: continue
            if (createdAt < cutoff && child.deleteRecursively()) deleted++
        }
        return deleted
    }

    /** Reads the "created=" line of a checkpoint manifest without restoring it. */
    private fun readCreatedAtMillis(dir: File): Long? {
        val manifest = File(dir, "manifest.txt")
        if (Files.isSymbolicLink(manifest.toPath()) || !Files.isRegularFile(manifest.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        val lines = runCatching { manifest.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
        return lines.firstOrNull { it.startsWith("created=") }?.removePrefix("created=")?.toLongOrNull()
    }

    private fun readCheckpoint(dir: File, sessionId: String): Checkpoint? {
        if (Files.isSymbolicLink(dir.toPath())) return null
        val manifest = File(dir, "manifest.txt")
        if (Files.isSymbolicLink(manifest.toPath()) || !Files.isRegularFile(manifest.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        val lines = runCatching { manifest.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
        val session = lines.firstOrNull { it.startsWith("session=") }?.removePrefix("session=") ?: return null
        if (session != sessionId) return null
        val label = lines.firstOrNull { it.startsWith("label=") }?.removePrefix("label=") ?: ""
        val created = lines.firstOrNull { it.startsWith("created=") }?.removePrefix("created=")?.toLongOrNull() ?: 0L
        val snapshots = restore(dir.name) ?: return null
        return Checkpoint(dir.name, session, label, created, snapshots)
    }

    private fun requireSafePath(path: String): String = WorkspaceFileRules.normalizeRelativePath(path)

    private fun ensureSafeRoot(create: Boolean): Boolean {
        val absolute = root.absoluteFile.toPath().normalize()
        val filesystemRoot = absolute.root ?: throw IllegalArgumentException("Checkpoint root must be absolute.")
        var current = filesystemRoot
        for (part in absolute) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current)) { "Symbolic links are not allowed in checkpoint storage: $current" }
                require(Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) { "Checkpoint path component is not a directory: $current" }
            } else if (create) {
                Files.createDirectory(current)
            } else {
                return false
            }
        }
        return true
    }

    private fun resolveSnapshotTarget(filesDir: File, relativePath: String, createParents: Boolean): File {
        val safe = requireSafePath(relativePath)
        val rootPath = filesDir.absoluteFile.toPath().normalize()
        require(Files.exists(rootPath, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(rootPath)) {
            "Checkpoint files directory is missing or unsafe."
        }
        var current = rootPath
        val segments = safe.split('/')
        for (segment in segments.dropLast(1)) {
            current = current.resolve(segment)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSymbolicLink(current) && Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    "Unsafe checkpoint path component: $current"
                }
            } else if (createParents) {
                Files.createDirectory(current)
            } else {
                throw IllegalArgumentException("Checkpoint path component is missing: $current")
            }
        }
        val target = current.resolve(segments.last())
        require(!Files.isSymbolicLink(target)) { "Symbolic links are not allowed in checkpoint files." }
        require(target.normalize().startsWith(rootPath)) { "Checkpoint path escapes its storage root." }
        return target.toFile()
    }

    private fun isValidCheckpointId(id: String): Boolean = id.matches(Regex("^cp-[0-9]{1,20}-[0-9]{1,5}$"))
}
