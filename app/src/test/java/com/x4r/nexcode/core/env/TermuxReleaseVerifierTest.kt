package com.x4r.nexcode.core.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature

/**
 * H-04 (0.9.9): regression tests for the GPG authentication of the Termux
 * repository index. The Release / Release.gpg fixtures under
 * src/test/resources/termux are the real files served by
 * packages.termux.dev on 2026-12-09 (Release dated 2026-12-09 18:04:16 UTC);
 * the signature on them was independently confirmed with GnuPG ("Good
 * signature from Termux Releases (Termux automatic builds)") and with a
 * standalone RSA/SHA-256 check before they were frozen as fixtures.
 */
class TermuxReleaseVerifierTest {

    private fun resourceBytes(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("termux/$name")!!.readBytes()

    @Test fun `real Termux Release and Release_gpg verify`() {
        assertTrue(
            TermuxReleaseVerifier.verifyRelease(resourceBytes("Release"), resourceBytes("Release.gpg"))
        )
    }

    @Test fun `raw binary signature verifies without armor`() {
        val armored = resourceBytes("Release.gpg").toString(Charsets.US_ASCII)
        val base64 = armored.lines()
            .filter { it.isNotBlank() && !it.startsWith("-----") && !it.startsWith("=") }
            .joinToString("")
        val raw = java.util.Base64.getMimeDecoder().decode(base64)
        assertTrue(TermuxReleaseVerifier.verifyRelease(resourceBytes("Release"), raw))
    }

    @Test fun `tampered Release is refused`() {
        val release = resourceBytes("Release")
        release[release.size - 1] = (release.last().toInt() xor 1).toByte()
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, resourceBytes("Release.gpg")))
    }

    @Test fun `tampered signature is refused`() {
        val release = resourceBytes("Release")
        val signature = resourceBytes("Release.gpg")
        // Flip a byte inside the armored body (not the header/footer).
        val index = signature.indexOfFirst { it == 'A'.code.toByte() }.takeIf { it > 40 } ?: 100
        signature[index] = if (signature[index] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte()
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, signature))
    }

    @Test fun `malformed signatures are refused`() {
        val release = resourceBytes("Release")
        val signature = resourceBytes("Release.gpg")
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, ByteArray(0)))
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, "not a signature".toByteArray()))
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, release))
        assertFalse(TermuxReleaseVerifier.verifyRelease(ByteArray(0), signature))
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, ByteArray(600) { 0x41 }))
    }

    @Test fun `signature from another key is refused`() {
        val release = "Origin: termux-main stable\nSuite: stable\n".toByteArray(Charsets.UTF_8)
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        val signature = buildDetachedSignature(release, keyPair.private)
        assertFalse(TermuxReleaseVerifier.verifyRelease(release, signature))
    }

    @Test fun `indexSha256 extracts the signed Packages hash per architecture`() {
        val text = resourceBytes("Release").toString(Charsets.UTF_8)
        assertEquals(
            "f76c3518d955c62b80be5381239cca5ae281de980810748ed966471a967ce30b",
            TermuxReleaseVerifier.indexSha256(text, "aarch64")
        )
        assertEquals(
            "dab47e5f819f46d0708d728579883f0fb1909b9d2631cb093c6543d7ac36ad44",
            TermuxReleaseVerifier.indexSha256(text, "x86_64")
        )
        assertNull(TermuxReleaseVerifier.indexSha256(text, "mips"))
        assertNull(TermuxReleaseVerifier.indexSha256("no sections here", "aarch64"))
        assertNull(TermuxReleaseVerifier.indexSha256("SHA256:\n  ${"a".repeat(64)} 1 other/path\n", "aarch64"))
    }

    /**
     * Builds a well-formed v4 detached OpenPGP signature packet (old-format
     * header, RSA/SHA-256) for [release] with the given key — structurally
     * identical to what Termux publishes, but signed by a different key, so
     * the verifier must refuse it. This exercises the packet parser on a
     * second, independent input rather than only on the pinned fixture.
     */
    private fun buildDetachedSignature(release: ByteArray, privateKey: java.security.PrivateKey): ByteArray {
        // Hashed subpackets: issuer fingerprint (33) + creation time (2).
        val fingerprint = ByteArray(20) { 0xAB.toByte() }
        val hashed = ByteArray(29)
        hashed[0] = 0x16 // length 22
        hashed[1] = 0x21 // type 33
        hashed[2] = 0x04 // key version 4
        fingerprint.copyInto(hashed, 3)
        hashed[23] = 0x05 // length 5
        hashed[24] = 0x02 // type 2
        val now = (System.currentTimeMillis() / 1000).toInt()
        hashed[25] = (now ushr 24).toByte()
        hashed[26] = (now ushr 16).toByte()
        hashed[27] = (now ushr 8).toByte()
        hashed[28] = now.toByte()
        val hashedLen = hashed.size
        val bodyWithoutSig = ByteArray(6 + hashedLen + 2)
        bodyWithoutSig[0] = 0x04 // version
        bodyWithoutSig[1] = 0x00 // binary document
        bodyWithoutSig[2] = 0x01 // RSA
        bodyWithoutSig[3] = 0x08 // SHA-256
        bodyWithoutSig[4] = (hashedLen ushr 8).toByte()
        bodyWithoutSig[5] = hashedLen.toByte()
        hashed.copyInto(bodyWithoutSig, 6)
        // unhashed length = 0 at [6 + hashedLen .. 6 + hashedLen + 2)
        val hashedAreaLen = 6 + hashedLen
        val trailer = byteArrayOf(
            0x04, 0xFF.toByte(),
            (hashedAreaLen ushr 24).toByte(), (hashedAreaLen ushr 16).toByte(),
            (hashedAreaLen ushr 8).toByte(), hashedAreaLen.toByte()
        )
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(release)
        digest.update(bodyWithoutSig, 0, hashedAreaLen)
        digest.update(trailer)
        val computed = digest.digest()
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(release)
        signer.update(bodyWithoutSig, 0, hashedAreaLen)
        signer.update(trailer)
        val rawSig = signer.sign()
        // MPI: strip leading zero bytes, prefix the bit length.
        val stripped = rawSig.dropWhile { it == 0.toByte() }.toByteArray()
        val firstBits = 32 - Integer.numberOfLeadingZeros(stripped[0].toInt() and 0xFF)
        val bits = (stripped.size - 1) * 8 + firstBits
        // Layout: hashed area | unhashed length (0) | hash-left (2) | MPI length (2) | MPI.
        val body = ByteArray(hashedAreaLen + 2 + 2 + 2 + stripped.size)
        bodyWithoutSig.copyInto(body, 0, 0, hashedAreaLen)
        body[hashedAreaLen + 2] = computed[0]
        body[hashedAreaLen + 3] = computed[1]
        body[hashedAreaLen + 4] = (bits ushr 8).toByte()
        body[hashedAreaLen + 5] = bits.toByte()
        stripped.copyInto(body, hashedAreaLen + 6)
        // Old-format packet header: tag 2, two-byte length.
        val packet = ByteArray(3 + body.size)
        packet[0] = 0x89.toByte()
        packet[1] = (body.size ushr 8).toByte()
        packet[2] = body.size.toByte()
        body.copyInto(packet, 3)
        return packet
    }
}
