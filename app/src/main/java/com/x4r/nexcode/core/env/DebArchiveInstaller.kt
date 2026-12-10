package com.x4r.nexcode.core.env

import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.EnumSet

/**
 * Minimal, deliberately constrained Debian data archive extractor for Pocket Linux.
 * It accepts only .deb files whose SHA-256 was obtained from the repository index,
 * extracts only Termux-prefix entries, rejects special files and prevents path escape.
 * Package maintainer scripts are never executed.
 */
class DebArchiveInstaller(
    private val maxPackageBytes: Long = 256L * 1024 * 1024,
    private val maxExpandedBytes: Long = 1024L * 1024 * 1024,
    private val maxTarEntries: Int = 100_000
) {
    data class Result(val filesWritten: Int, val bytesWritten: Long)

    fun verifySha256(file: File, expected: String): Boolean {
        if (!expected.matches(Regex("(?i)[0-9a-f]{64}"))) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(expected, true)
    }

    fun extract(file: File, prefix: File): Result {
        require(file.isFile && file.length() in 1..maxPackageBytes) { "Pacote .deb ausente ou acima do limite." }
        val root = prefix.canonicalFile.toPath()
        Files.createDirectories(root)
        var files = 0
        var bytes = 0L
        BufferedInputStream(file.inputStream()).use { input ->
            val magic = ByteArray(8)
            readFully(input, magic)
            require(String(magic, Charsets.US_ASCII) == "!<arch>\n") { "Arquivo não é um pacote Debian ar válido." }
            var foundData = false
            while (true) {
                val header = ByteArray(60)
                val first = input.read()
                if (first < 0) break
                header[0] = first.toByte()
                readFully(input, header, 1, 59)
                require(String(header, 58, 2, Charsets.US_ASCII) == "`\n") { "Cabeçalho ar inválido." }
                val name = String(header, 0, 16, Charsets.US_ASCII).trim().removeSuffix("/")
                val size = String(header, 48, 10, Charsets.US_ASCII).trim().toLongOrNull()
                    ?: throw IOException("Tamanho de membro ar inválido.")
                require(size >= 0 && size <= maxPackageBytes) { "Membro ar excede o limite." }
                if (name == "data.tar.xz") {
                    foundData = true
                    val bounded = LimitedInputStream(input, size)
                    XZInputStream(bounded).use { xz ->
                        val result = extractTar(xz, root, maxExpandedBytes - bytes)
                        files += result.first
                        bytes += result.second
                        // Read to XZ EOF so the stream footer/checksum is validated.
                        val tail = ByteArray(8192)
                        while (xz.read(tail) >= 0) { /* drain and validate compressed stream */ }
                    }
                    bounded.drain()
                } else {
                    skipFully(input, size)
                }
                if (size % 2L != 0L) input.read()
            }
            require(foundData) { "Pacote Debian sem data.tar.xz. Somente pacotes xz são aceitos nesta versão." }
        }
        return Result(files, bytes)
    }

    private fun extractTar(input: InputStream, root: Path, remainingBudget: Long): Pair<Int, Long> {
        var files = 0
        var expanded = 0L
        var pendingLongName: String? = null
        var zeroBlocks = 0
        var entriesSeen = 0
        val header = ByteArray(512)
        while (true) {
            val count = readBlock(input, header)
            if (count == 0) {
                require(zeroBlocks >= 2) { "Arquivo TAR terminou sem os dois blocos de encerramento." }
                break
            }
            require(count == 512) { "Cabeçalho TAR truncado." }
            if (header.all { it == 0.toByte() }) {
                zeroBlocks++
                if (zeroBlocks >= 2) {
                    while (true) {
                        val trailing = input.read()
                        if (trailing < 0) break
                        require(trailing == 0) { "Dados não nulos após o encerramento TAR." }
                    }
                    break
                }
                continue
            }
            require(zeroBlocks == 0) { "Cabeçalho TAR encontrado após o início do encerramento." }
            entriesSeen++
            require(entriesSeen <= maxTarEntries) { "Pacote excede o limite de $maxTarEntries entradas TAR." }
            verifyTarHeaderChecksum(header)
            val name = readString(header, 0, 100)
            val prefix = readString(header, 345, 155)
            val rawName = pendingLongName ?: listOf(prefix, name).filter { it.isNotBlank() }.joinToString("/")
            pendingLongName = null
            val type = header[156].toInt().toChar()
            val size = parseOctal(header, 124, 12)
            val mode = parseOctal(header, 100, 8).toInt()
            if (type == 'L') {
                require(size in 1..4096) { "Nome TAR estendido inválido." }
                val data = ByteArray(size.toInt())
                readFully(input, data)
                pendingLongName = data.toString(Charsets.UTF_8).trimEnd('\u0000', '\n')
                skipPadding(input, size)
                continue
            }
            if (type == 'x' || type == 'g') {
                require(size <= 64 * 1024) { "Cabeçalho PAX excede o limite." }
                skipFully(input, size)
                skipPadding(input, size)
                continue
            }
            val relative = normalizeTermuxPath(rawName)
            if (relative == null) {
                // Metadata outside the Termux prefix is ignored; payload outside it is rejected.
                if (type == '5' || type == '0' || type == '\u0000' || type == '2') {
                    throw IOException("Entrada TAR fora do prefixo Termux: $rawName")
                }
                skipFully(input, size)
                skipPadding(input, size)
                continue
            }
            val destination = root.resolve(relative).normalize()
            require(destination.startsWith(root)) { "Caminho TAR escaparia do prefixo." }
            if (destination != root) ensureNoSymlinkParents(root, destination.parent)
            when (type) {
                '5' -> {
                    Files.createDirectories(destination)
                    files++
                }
                '0', '\u0000' -> {
                    require(size >= 0 && size <= remainingBudget - expanded) { "Extração excedeu o limite de espaço." }
                    Files.createDirectories(destination.parent)
                    ensureNoSymlinkParents(root, destination.parent)
                    // L-16 (0.9.9): a symlink planted at the destination itself
                    // (by an earlier entry of this same package) would make the
                    // stream below follow it. Remove the link instead of
                    // writing through it; the post-write revalidation then
                    // proves the bytes landed at the literal path.
                    if (Files.isSymbolicLink(destination)) Files.delete(destination)
                    verifyNoSymlinkParents(root, destination.parent)
                    Files.newOutputStream(destination).use { out ->
                        copyExactly(input, out, size)
                    }
                    applyMode(destination, mode)
                    verifyWrittenPath(root, destination)
                    expanded += size
                    files++
                }
                '2' -> {
                    require(size == 0L) { "Link simbólico com payload inesperado." }
                    val target = readString(header, 157, 100)
                    val rewritten = rewriteTermuxSymlink(target, relative)
                    val linkTarget = Paths.get(rewritten)
                    val resolved = destination.parent.resolve(linkTarget).normalize()
                    require(resolved.startsWith(root)) { "Link simbólico escaparia do prefixo." }
                    Files.createDirectories(destination.parent)
                    ensureNoSymlinkParents(root, destination.parent)
                    Files.deleteIfExists(destination)
                    Files.createSymbolicLink(destination, linkTarget)
                    files++
                }
                '1' -> {
                    require(size == 0L) { "Hard link com payload inesperado." }
                    val targetName = readString(header, 157, 100)
                    val targetRelative = normalizeTermuxPath(targetName)
                        ?: throw IOException("Hard link fora do prefixo Termux: $targetName")
                    val target = root.resolve(targetRelative).normalize()
                    require(target.startsWith(root) && Files.isRegularFile(target) && !Files.isSymbolicLink(target)) {
                        "Hard link aponta para arquivo inexistente ou inseguro: $targetName"
                    }
                    Files.createDirectories(destination.parent)
                    ensureNoSymlinkParents(root, destination.parent)
                    if (Files.isSymbolicLink(destination)) Files.delete(destination)
                    verifyNoSymlinkParents(root, destination.parent)
                    Files.deleteIfExists(destination)
                    Files.createLink(destination, target)
                    verifyWrittenPath(root, destination)
                    files++
                }
                else -> throw IOException("Tipo TAR não permitido: ${type.code} em $rawName")
            }
            if (type != '0' && type != '\u0000') skipFully(input, size)
            skipPadding(input, size)
        }
        return files to expanded
    }

    private fun normalizeTermuxPath(raw: String): String? {
        if (raw == "." || raw == "./") return "."
        require(!raw.startsWith("/")) { "Caminho absoluto não permitido no pacote Debian: $raw" }
        val cleaned = raw.removePrefix("./").removeSuffix("/")
        val prefix = "data/data/com.termux/files/usr/"
        if (cleaned == "data/data/com.termux/files/usr") return "."
        if (!cleaned.startsWith(prefix)) return null
        val relative = cleaned.removePrefix(prefix)
        require(relative.isNotBlank() && relative.split('/').none { it == ".." || it.isEmpty() }) {
            "Caminho inválido no pacote Debian: $raw"
        }
        return relative
    }

    private fun rewriteTermuxSymlink(target: String, linkPath: String): String {
        val absolutePrefix = "/data/data/com.termux/files/usr/"
        if (target.startsWith(absolutePrefix)) {
            val inside = target.removePrefix(absolutePrefix)
            val parent = Paths.get(linkPath).parent ?: Paths.get("")
            return parent.relativize(Paths.get(inside)).toString()
        }
        require(!target.startsWith("/")) { "Link absoluto fora do prefixo não permitido: $target" }
        val resolved = Paths.get(linkPath).parent.resolve(target).normalize()
        require(!resolved.startsWith("..")) { "Link relativo escaparia do prefixo: $target" }
        return target
    }

    private fun ensureNoSymlinkParents(root: Path, parent: Path?) {
        if (parent == null) return
        // Allow package-owned symlink directories only when the resolved parent
        // remains inside the extraction root. This supports normal Termux layouts
        // without permitting a link to redirect writes outside the private prefix.
        val canonicalParent = parent.toFile().canonicalFile.toPath()
        require(canonicalParent.startsWith(root)) {
            "Diretório pai escaparia do prefixo durante a extração: $parent"
        }
    }

    /**
     * L-16 (0.9.9): strict NOFOLLOW parent check for actual file writes. A
     * symlink directory created by an earlier entry of this same package must
     * never redirect a later file entry — even to another location inside the
     * prefix. Legitimate packages are unaffected: tar archives the directory
     * tree without descending into symlinked directories, so a well-formed
     * package never lists a regular file below a symlinked directory.
     */
    private fun verifyNoSymlinkParents(root: Path, parent: Path?) {
        if (parent == null) return
        require(parent.startsWith(root)) { "Diretório pai fora do prefixo: $parent" }
        var current = root
        for (part in root.relativize(parent)) {
            current = current.resolve(part)
            require(!Files.isSymbolicLink(current)) {
                "Diretório pai é um link simbólico: $current"
            }
        }
    }

    /**
     * L-16 (0.9.9): revalidates the canonical path AFTER the write. The file
     * must be exactly at the literal path the archive named, with no symlink
     * traversed on the way: the canonical path has to equal the normalized
     * literal path and stay inside the extraction root. A mismatch means the
     * write was redirected, and the extraction fails instead of reporting
     * success with the bytes in the wrong place.
     */
    private fun verifyWrittenPath(root: Path, destination: Path) {
        val literal = destination.toFile().absoluteFile.toPath().normalize()
        val canonical = destination.toFile().canonicalFile.toPath()
        require(canonical.startsWith(root) && canonical == literal) {
            "Arquivo extraído fora do caminho esperado: $destination"
        }
    }

    /**
     * M-09 (0.9.9): the tar mode is applied with group/other write and execute
     * bits masked off. The prefix is app-private and everything in it runs
     * under the app UID, so nothing needs group/other write or execute; only
     * owner execute (where the archive asked for it) plus the read bits the
     * archive specified are kept. A 0777 file from a package therefore lands
     * as 0744, never world-writable or world-executable.
     */
    private fun applyMode(path: Path, mode: Int) {
        runCatching {
            val permissions = EnumSet.noneOf(PosixFilePermission::class.java)
            if (mode and 0x40 != 0) permissions.add(PosixFilePermission.OWNER_EXECUTE)
            if (mode and 0x100 != 0) permissions.add(PosixFilePermission.OWNER_READ)
            if (mode and 0x20 != 0) permissions.add(PosixFilePermission.GROUP_READ)
            if (mode and 0x04 != 0) permissions.add(PosixFilePermission.OTHERS_READ)
            if (mode and 0x80 != 0) permissions.add(PosixFilePermission.OWNER_WRITE)
            Files.setPosixFilePermissions(path, permissions)
        }.onFailure { path.toFile().setExecutable(mode and 0x40 != 0, true) }
    }

    private fun readBlock(input: InputStream, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val n = input.read(buffer, offset, buffer.size - offset)
            if (n < 0) return offset
            if (n > 0) offset += n
        }
        return offset
    }

    private fun verifyTarHeaderChecksum(header: ByteArray) {
        val expected = parseOctal(header, 148, 8)
        var actual = 0L
        header.indices.forEach { index ->
            actual += if (index in 148..155) 32L else (header[index].toInt() and 0xff).toLong()
        }
        require(expected == actual) { "Checksum do cabeçalho TAR inválido." }
    }

    private fun readString(bytes: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && bytes[end] != 0.toByte()) end++
        return String(bytes, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseOctal(bytes: ByteArray, offset: Int, length: Int): Long {
        val value = String(bytes, offset, length, Charsets.US_ASCII).trim('\u0000', ' ')
        return if (value.isBlank()) 0L else value.toLong(8)
    }

    private fun readFully(input: InputStream, bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        var read = 0
        while (read < length) {
            val n = input.read(bytes, offset + read, length - read)
            if (n < 0) throw EOFException("Arquivo Debian truncado.")
            read += n
        }
    }

    private fun copyExactly(input: InputStream, output: java.io.OutputStream, size: Long) {
        var remaining = size
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("Conteúdo TAR truncado.")
            output.write(buffer, 0, n)
            remaining -= n
        }
    }

    private fun skipFully(input: InputStream, size: Long) {
        var remaining = size
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) remaining -= skipped else {
                if (input.read() < 0) throw EOFException("Membro TAR/ar truncado.")
                remaining--
            }
        }
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val padding = (512 - (size % 512)) % 512
        if (padding > 0) skipFully(input, padding)
    }

    private class LimitedInputStream(input: InputStream, private var remaining: Long) : FilterInputStream(input) {
        override fun close() = Unit
        override fun read(): Int {
            if (remaining <= 0) return -1
            val value = super.read()
            if (value >= 0) remaining--
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0) return -1
            val count = super.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (count > 0) remaining -= count
            return count
        }
        override fun skip(count: Long): Long {
            if (remaining <= 0) return 0
            val skipped = super.skip(minOf(count, remaining))
            remaining -= skipped
            return skipped
        }
        fun drain() { val buffer = ByteArray(8192); while (remaining > 0) { val n = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()); if (n < 0) break } }
    }
}
