// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — app/src/main/java/com/androidharness/app/data/env/RootFileOperations.kt
// Adaptations: package renamed; kotlinx-serialization replaced by hand-rolled
// JSON encoding (NEXCODE has no kotlinx-serialization dependency) with the
// exact same field names and shapes (RootDirectory{path,entries,nextOffset},
// RootFileEntry{name,path,directory,size}, RootText{path,text,hash}) so any
// client parsing the harness format keeps working. The root-only guard and
// the 64 KB limit are unchanged.

package com.x4r.nexcode.feature.shizuku

import java.io.File
import java.nio.charset.CodingErrorAction
import java.nio.file.Files

/** Runs in the privileged service. This API is deliberately unavailable to the ADB shell UID.
 *
 * Privilege model (M-04, 0.9.9): these operations require UID 0 — the service
 * must have been started via Sui/root. On a plain shell-UID (2000) service
 * every call here fails with "Root is required"; the UI learns that from
 * getUid() (0 = root available, 2000 = shell only). [requireRoot] is the
 * only root gate in this file; exec() in the same service does NOT bypass it.
 */
internal object RootFileOperations {
    private const val LIMIT = 64 * 1024

    private fun requireRoot() { check(android.os.Process.myUid() == 0) { "Root is required to browse protected files." } }

    private fun target(path: String): File {
        requireRoot()
        require(path.startsWith('/') && !path.contains('\u0000')) { "An absolute device path is required." }
        return File(path).canonicalFile
    }

    private fun hash(bytes: ByteArray) =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun jsonString(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '' -> out.append("\\f")
                else -> if (ch < ' ') out.append("\\u%04x".format(ch.code)) else out.append(ch)
            }
        }
        out.append('"')
        return out.toString()
    }

    /**
     * L-23: pages by streaming. The directory is walked once per page with a
     * DirectoryStream; only the requested window (offset..offset+count) is
     * ever held in memory, plus one extra entry to learn whether a next page
     * exists. The old implementation materialized and sorted the whole
     * directory first, which OOMs the server process on a giant directory.
     *
     * Trade-off, documented: the page is sorted (directories first, then
     * name) but pages are NOT globally sorted — the window is taken in
     * readdir order and sorted afterwards, so a later page can show
     * directories again. The hash check on write() and the C-02 caller
     * verification are unchanged.
     */
    fun list(path: String, offset: Int): String {
        val dir = target(path)
        require(dir.isDirectory) { "Not a directory: $path" }
        val start = offset.coerceAtLeast(0)
        var count = 200
        while (true) {
            val page = ArrayList<File>()
            var hasMore = false
            Files.newDirectoryStream(dir.toPath()).use { stream ->
                var skipped = 0
                for (entry in stream) {
                    if (skipped < start) {
                        skipped++
                        continue
                    }
                    if (page.size < count) {
                        page += entry.toFile()
                    } else {
                        hasMore = true
                        break
                    }
                }
            }
            page.sortWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            val nextOffset = if (hasMore) (start + page.size) else null
            val encoded = buildString {
                append("{\"path\":").append(jsonString(dir.path)).append(",\"entries\":[")
                page.forEachIndexed { index, file ->
                    if (index > 0) append(',')
                    append("{\"name\":").append(jsonString(file.name))
                    append(",\"path\":").append(jsonString(file.path))
                    append(",\"directory\":").append(file.isDirectory)
                    append(",\"size\":").append(file.length())
                    append('}')
                }
                append("],\"nextOffset\":")
                if (nextOffset == null) append("null") else append(nextOffset)
                append('}')
            }
            if (encoded.length < 300_000 || count <= 1) return encoded
            count /= 2
        }
    }

    fun read(path: String): String {
        val file = target(path)
        require(file.isFile) { "Only regular text files can be opened." }
        require(file.length() <= LIMIT) { "This file is larger than the 64 KB editor limit." }
        val bytes = file.inputStream().use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (out.size() <= LIMIT) {
                val count = input.read(buffer, 0, minOf(buffer.size, LIMIT + 1 - out.size()))
                if (count < 0) break
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        require(bytes.size <= LIMIT && !bytes.contains(0)) { "This file is binary or too large for the text editor." }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        return "{\"path\":${jsonString(file.path)},\"text\":${jsonString(text)},\"hash\":${jsonString(hash(bytes))}}"
    }

    fun write(path: String, expectedHash: String, text: String): String {
        val file = target(path)
        require(file.isFile) { "Only an existing regular text file can be edited." }
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= LIMIT && !bytes.contains(0)) { "Text must be UTF-8 and at most 64 KB." }
        java.io.RandomAccessFile(file, "rw").use { handle ->
            handle.channel.lock().use {
                require(handle.length() <= LIMIT) { "The file changed; reopen it before saving." }
                val before = ByteArray(handle.length().toInt())
                handle.readFully(before)
                require(hash(before) == expectedHash) { "The file changed outside the editor. Reopen it before saving." }
                // Write the existing inode so its ownership, permissions and labels survive.
                handle.seek(0)
                handle.write(bytes)
                handle.setLength(bytes.size.toLong())
                handle.fd.sync()
            }
        }
        return "{\"path\":${jsonString(file.path)},\"text\":${jsonString(text)},\"hash\":${jsonString(hash(bytes))}}"
    }
}
