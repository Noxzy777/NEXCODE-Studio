package com.x4r.nexcode.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the chat/build error-output redaction rules
 * (Equipe A, 0.9.9): H-03 (prompt redacted before it is stored/shown),
 * L-12 (generic error + redacted detail, never an absolute path) and L-14
 * (build output redacted before display). The ViewModel itself needs an
 * Android Application and is not unit-testable here — the pure helpers it
 * calls are tested instead.
 */
class ChatSessionRedactionTest {

    // ---- H-03: prompt redacted before storage ----

    @Test fun `user prompt with a pasted key is redacted before storing`() {
        val key = "sk-abcdefghij1234567890abcdefghij1234567890abcd"
        val result = redactUserPrompt("por que minha chave $key dá 401?")
        assertTrue(result.wasRedacted)
        assertFalse(result.text.contains(key))
        assertTrue(result.text.contains("[redacted]"))
    }

    @Test fun `clean user prompt passes through unchanged`() {
        val result = redactUserPrompt("explique este arquivo MainActivity.kt")
        assertFalse(result.wasRedacted)
        assertEquals("explique este arquivo MainActivity.kt", result.text)
    }

    @Test fun `user prompt with a pasted Groq key is redacted`() {
        val key = "gsk_abcdefghijklmnop1234567890"
        val result = redactUserPrompt("minha chave é $key")
        assertTrue(result.wasRedacted)
        assertFalse(result.text.contains(key))
    }

    // ---- L-12: generic error + redacted detail, no absolute paths ----

    @Test fun `error detail strips absolute paths`() {
        val detail = errorDetailFor(
            RuntimeException("open failed: /data/data/com.x4r.nexcode/files/linux/proot.sh: No such file")
        )
        assertTrue(detail != null)
        assertFalse(detail!!.contains("/data/data/com.x4r.nexcode"))
        assertTrue(detail.contains("[caminho]"))
    }

    @Test fun `error detail redacts a leaked key`() {
        val key = "sk-abcdefghij1234567890abcdefghij1234567890abcd"
        val detail = errorDetailFor(RuntimeException("auth failed for $key"))
        assertTrue(detail != null)
        assertFalse(detail!!.contains(key))
    }

    @Test fun `error detail keeps a plain message`() {
        assertEquals("Connection refused", errorDetailFor(RuntimeException("Connection refused")))
    }

    @Test fun `error detail is null without a message`() {
        assertNull(errorDetailFor(null))
        assertNull(errorDetailFor(RuntimeException("   ")))
    }

    // ---- L-14: build output redaction ----

    @Test fun `build output line is redacted when redaction is on`() {
        val key = "gsk_abcdefghijklmnop1234567890"
        val line = redactOutputLine("export GROQ_API_KEY=$key", redactionEnabled = true)
        assertFalse(line.contains(key))
        assertTrue(line.contains("[redacted]"))
    }

    @Test fun `build output line passes through when redaction is off`() {
        val key = "gsk_abcdefghijklmnop1234567890"
        val line = redactOutputLine("export GROQ_API_KEY=$key", redactionEnabled = false)
        assertTrue(line.contains(key))
    }

    @Test fun `clean build output is unchanged either way`() {
        val line = "BUILD SUCCESSFUL in 42s"
        assertEquals(line, redactOutputLine(line, redactionEnabled = true))
        assertEquals(line, redactOutputLine(line, redactionEnabled = false))
    }
}
