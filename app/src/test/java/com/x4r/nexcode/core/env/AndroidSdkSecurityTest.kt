package com.x4r.nexcode.core.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * L-04 + L-15 (0.9.9): the SDK listing prefers SHA-256 when Google
 * publishes one (falling back to the SHA-1 it publishes today), and every
 * path component of an extraction is verified with NOFOLLOW semantics.
 */
class AndroidSdkSecurityTest {

    private fun listingWith(checksumLines: String): String = """
        <repository><remotePackage path="platforms;android-36">
        <archives><archive><complete>
        <size>12345678</size>
        $checksumLines
        <url>android-36_r01.zip</url>
        </complete></archive></archives>
        </remotePackage></repository>
    """.trimIndent()

    @Test fun `platformArchive prefers SHA-256 when published`() {
        val archive = AndroidSdkRepository.platformArchive(
            listingWith(
                "<checksum type=\"sha1\">0123456789abcdef0123456789abcdef01234567</checksum>\n" +
                    "<checksum type=\"sha256\">${"ab".repeat(32)}</checksum>"
            ),
            36
        )!!
        assertEquals("android-36_r01.zip", archive.file)
        assertEquals("0123456789abcdef0123456789abcdef01234567", archive.sha1)
        assertEquals("ab".repeat(32), archive.sha256)
        assertEquals("SHA-256", AndroidSdkRepository.checksumAlgorithm(archive))
        assertEquals("ab".repeat(32), AndroidSdkRepository.expectedChecksum(archive))
    }

    @Test fun `platformArchive falls back to SHA-1 when no SHA-256 is published`() {
        // This is the live repository2-3.xml as of 2026-12-09: it publishes
        // only SHA-1 (916 occurrences, zero SHA-256). The fallback is the
        // documented, accepted TLS dependence — not a silent downgrade.
        val archive = AndroidSdkRepository.platformArchive(
            listingWith("<checksum type=\"sha1\">0123456789abcdef0123456789abcdef01234567</checksum>"),
            36
        )!!
        assertNull(archive.sha256)
        assertEquals("SHA-1", AndroidSdkRepository.checksumAlgorithm(archive))
        assertEquals("0123456789abcdef0123456789abcdef01234567", AndroidSdkRepository.expectedChecksum(archive))
    }

    @Test fun `verifyNoSymlinkParents rejects a symlinked intermediate component`() {
        val root = Files.createTempDirectory("nexcode-sdk-nofollow").toFile()
        try {
            val real = File(root, "real").apply { mkdirs() }
            val dir = File(root, "a").apply { mkdirs() }
            Files.createSymbolicLink(File(dir, "link").toPath(), real.toPath())
            val installer = AndroidSdkInstaller(root, File(root, "work"))
            // Normal path: passes.
            installer.verifyNoSymlinkParents(root.toPath(), File(dir, "plain").toPath())
            // Through the symlink: fails.
            assertTrue(
                runCatching {
                    installer.verifyNoSymlinkParents(root.toPath(), File(dir, "link/file.txt").parentFile.toPath())
                }.isFailure
            )
            // The link itself as a target component: fails.
            assertTrue(
                runCatching {
                    installer.verifyNoSymlinkParents(root.toPath(), File(dir, "link").toPath())
                }.isFailure
            )
            // Outside the root: fails.
            assertTrue(
                runCatching {
                    installer.verifyNoSymlinkParents(root.toPath(), File("/tmp").toPath())
                }.isFailure
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
