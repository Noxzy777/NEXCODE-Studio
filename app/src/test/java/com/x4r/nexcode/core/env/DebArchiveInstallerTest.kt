package com.x4r.nexcode.core.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

/**
 * M-09 + L-16 (0.9.9): regression tests for the .deb extractor — permission
 * masking and symlink redirection. The .deb files are built by hand here
 * (ar + tar + xz) so the tests do not depend on any fixture package.
 */
class DebArchiveInstallerTest {

    private val usrPrefix = "data/data/com.termux/files/usr/"

    private fun tarHeader(name: String, mode: Int, type: Char, size: Long, linkName: String = ""): ByteArray {
        val header = ByteArray(512)
        fun put(offset: Int, value: String) {
            value.toByteArray(Charsets.US_ASCII).copyInto(header, offset)
        }
        put(0, name)
        put(100, "%07o\u0000".format(mode))
        put(108, "0000000\u0000")
        put(116, "0000000\u0000")
        put(124, "%011o\u0000".format(size))
        put(136, "00000000000\u0000")
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        header[156] = type.code.toByte()
        if (linkName.isNotEmpty()) put(157, linkName)
        put(257, "ustar\u0000")
        put(263, "00")
        var checksum = 0L
        for (b in header) checksum += b.toInt() and 0xFF
        put(148, "%06o\u0000 ".format(checksum))
        return header
    }

    private fun tarEntry(name: String, mode: Int, type: Char, content: ByteArray = ByteArray(0), linkName: String = ""): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tarHeader(name, mode, type, content.size.toLong(), linkName))
        if (content.isNotEmpty()) {
            out.write(content)
            val padding = (512 - (content.size % 512)) % 512
            if (padding > 0) out.write(ByteArray(padding))
        }
        return out.toByteArray()
    }

    private fun buildDeb(vararg entries: ByteArray): File {
        val tar = ByteArrayOutputStream()
        entries.forEach { tar.write(it) }
        tar.write(ByteArray(1024)) // two zero blocks: end of tar
        val xz = ByteArrayOutputStream()
        XZOutputStream(xz, LZMA2Options()).use { it.write(tar.toByteArray()) }
        val dataTarXz = xz.toByteArray()
        val ar = ByteArrayOutputStream()
        ar.write("!<arch>\n".toByteArray(Charsets.US_ASCII))
        fun member(name: String, content: ByteArray) {
            val header = ByteArray(60)
            fun put(offset: Int, value: String, length: Int) {
                val bytes = value.toByteArray(Charsets.US_ASCII)
                bytes.copyInto(header, offset, 0, minOf(bytes.size, length))
                for (i in offset + bytes.size until offset + length) header[i] = ' '.code.toByte()
            }
            put(0, name, 16)
            put(16, "0", 12)
            put(28, "0", 6)
            put(34, "0", 6)
            put(40, "100644  ", 8)
            put(48, content.size.toString(), 10)
            header[58] = '`'.code.toByte()
            header[59] = '\n'.code.toByte()
            ar.write(header)
            ar.write(content)
            if (content.size % 2 != 0) ar.write('\n'.code)
        }
        member("debian-binary", "2.0\n".toByteArray(Charsets.US_ASCII))
        member("data.tar.xz", dataTarXz)
        val file = Files.createTempFile("test-package", ".deb").toFile()
        file.writeBytes(ar.toByteArray())
        return file
    }

    private fun perms(file: File): Set<PosixFilePermission> =
        Files.getPosixFilePermissions(file.toPath())

    @Test fun `masks group and other write and execute bits`() {
        val deb = buildDeb(
            tarEntry("${usrPrefix}bin/", 0x1ED, '5'),
            tarEntry("${usrPrefix}bin/tool", 0x1FF, '0', "tool".toByteArray()),
            tarEntry("${usrPrefix}bin/run", 0x1ED, '0', "run".toByteArray()),
            tarEntry("${usrPrefix}lib/", 0x1ED, '5'),
            tarEntry("${usrPrefix}lib/libx.so", 0x1A4, '0', "lib".toByteArray())
        )
        val prefix = Files.createTempDirectory("nexcode-deb-masked").toFile()
        try {
            DebArchiveInstaller().extract(deb, prefix)
            // 0777 -> owner rwx + group/other read only (0744).
            assertEquals(
                setOf(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_READ,
                    PosixFilePermission.OTHERS_READ
                ),
                perms(File(prefix, "bin/tool"))
            )
            assertEquals(
                setOf(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_READ,
                    PosixFilePermission.OTHERS_READ
                ),
                perms(File(prefix, "bin/run"))
            )
            // 0644 stays 0644.
            assertEquals(
                setOf(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.GROUP_READ, PosixFilePermission.OTHERS_READ
                ),
                perms(File(prefix, "lib/libx.so"))
            )
        } finally {
            deb.delete()
            prefix.deleteRecursively()
        }
    }

    @Test fun `refuses a file written through a package-owned directory symlink`() {
        val deb = buildDeb(
            tarEntry("${usrPrefix}bin/", 0x1ED, '5'),
            tarEntry("${usrPrefix}lib/", 0x1ED, '5'),
            tarEntry("${usrPrefix}bin/real", 0x1FF, '2', linkName = "../lib"),
            tarEntry("${usrPrefix}bin/real/planted.txt", 0x1A4, '0', "pwned".toByteArray())
        )
        val prefix = Files.createTempDirectory("nexcode-deb-symlink-parent").toFile()
        try {
            val error = runCatching { DebArchiveInstaller().extract(deb, prefix) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException || error is java.io.IOException)
            assertFalse(File(prefix, "lib/planted.txt").exists())
        } finally {
            deb.delete()
            prefix.deleteRecursively()
        }
    }

    @Test fun `does not write through a symlink at the destination itself`() {
        val deb = buildDeb(
            tarEntry("${usrPrefix}bin/", 0x1ED, '5'),
            tarEntry("${usrPrefix}lib/", 0x1ED, '5'),
            tarEntry("${usrPrefix}lib/target", 0x1A4, '0', "original".toByteArray()),
            tarEntry("${usrPrefix}bin/tool", 0x1FF, '2', linkName = "../lib/target"),
            tarEntry("${usrPrefix}bin/tool", 0x1A4, '0', "replacement".toByteArray())
        )
        val prefix = Files.createTempDirectory("nexcode-deb-symlink-dest").toFile()
        try {
            DebArchiveInstaller().extract(deb, prefix)
            val tool = File(prefix, "bin/tool")
            assertFalse(Files.isSymbolicLink(tool.toPath()))
            assertEquals("replacement", tool.readText())
            assertEquals("original", File(prefix, "lib/target").readText())
        } finally {
            deb.delete()
            prefix.deleteRecursively()
        }
    }

    @Test fun `rejects a symlink escaping the prefix`() {
        val deb = buildDeb(
            tarEntry("${usrPrefix}bin/", 0x1ED, '5'),
            tarEntry("${usrPrefix}bin/evil", 0x1FF, '2', linkName = "../../..")
        )
        val prefix = Files.createTempDirectory("nexcode-deb-symlink-escape").toFile()
        try {
            assertTrue(runCatching { DebArchiveInstaller().extract(deb, prefix) }.isFailure)
        } finally {
            deb.delete()
            prefix.deleteRecursively()
        }
    }
}
