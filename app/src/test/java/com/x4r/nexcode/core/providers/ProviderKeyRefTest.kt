package com.x4r.nexcode.core.providers

import com.x4r.nexcode.core.storage.findOrphanedKeyRefs
import com.x4r.nexcode.core.storage.parseProviderConfigsJson
import com.x4r.nexcode.core.storage.providerConfigFromFields
import com.x4r.nexcode.ui.state.resolveSavedKeyRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the provider vault lifecycle (Equipe A, 0.9.9).
 *
 * Covers H-01 (keyRef preserved on edit + orphan sweep), M-02 (known hosts),
 * M-17 (centralised, redacted provider error formatting), L-06 (one bad
 * config item does not wipe the others) and L-11 (HTTP exception is
 * Ollama-only). Android Keystore / SharedPreferences behaviour itself
 * (put/get/delete/prune on device) is not unit-testable on the JVM — the
 * pure decision functions are tested here instead.
 */
class ProviderKeyRefTest {

    private fun groqConfig(id: String = "prov-1", keyRef: String? = "key-prov-1") =
        ProviderConfig(
            id = id,
            kind = ProviderKind.OPENAI_COMPATIBLE,
            displayName = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            model = "openai/gpt-oss-20b",
            keyRef = keyRef
        )

    // ---- H-01: keyRef preserved when editing without retyping the key ----

    @Test fun `blank key on edit keeps the stored keyRef`() {
        val existing = listOf(groqConfig())
        val edited = groqConfig().copy(displayName = "Groq 2", model = "llama-3.3-70b", keyRef = null)
        assertEquals("key-prov-1", resolveSavedKeyRef(existing, edited, null))
        assertEquals("key-prov-1", resolveSavedKeyRef(existing, edited, "   "))
    }

    @Test fun `blank key on edit keeps the keyRef the form propagated`() {
        val edited = groqConfig().copy(keyRef = "key-prov-1")
        assertEquals("key-prov-1", resolveSavedKeyRef(emptyList(), edited, null))
    }

    @Test fun `typed key wins and reuses the existing keyRef`() {
        val existing = listOf(groqConfig())
        val edited = groqConfig().copy(keyRef = "key-prov-1")
        assertEquals("key-prov-1", resolveSavedKeyRef(existing, edited, "gsk_newkey"))
    }

    @Test fun `typed key on a new provider derives a keyRef from its id`() {
        val fresh = groqConfig(id = "prov-9", keyRef = null)
        assertEquals("key-prov-9", resolveSavedKeyRef(emptyList(), fresh, "gsk_newkey"))
    }

    @Test fun `blank key with no stored config leaves no keyRef`() {
        val fresh = groqConfig(id = "prov-9", keyRef = null)
        assertNull(resolveSavedKeyRef(emptyList(), fresh, null))
    }

    // ---- H-01: orphan sweep (pure set difference) ----

    @Test fun `orphan sweep removes only refs no config references`() {
        assertEquals(
            setOf("key-old", "key-stale"),
            findOrphanedKeyRefs(setOf("key-prov-1", "key-old", "key-stale"), setOf("key-prov-1"))
        )
    }

    @Test fun `orphan sweep is empty when every ref is referenced`() {
        assertTrue(findOrphanedKeyRefs(setOf("key-a"), setOf("key-a")).isEmpty())
    }

    @Test fun `orphan sweep removes everything when no configs remain`() {
        assertEquals(setOf("key-a", "key-b"), findOrphanedKeyRefs(setOf("key-a", "key-b"), emptySet()))
    }

    // ---- L-06: one bad item does not discard the good ones ----

    @Test fun `per-item mapping drops an unknown kind and keeps the good config`() {
        val good = mapOf(
            "id" to "prov-1", "kind" to "OPENAI_COMPATIBLE",
            "displayName" to "Groq", "baseUrl" to "https://api.groq.com/openai/v1",
            "model" to "openai/gpt-oss-20b", "keyRef" to "key-prov-1"
        )
        val badKind = mapOf("id" to "prov-2", "kind" to "NOT_A_KIND", "displayName" to "X")
        val blankId = mapOf("id" to "  ", "kind" to "OPENAI")
        assertEquals(groqConfig(), providerConfigFromFields(good))
        assertNull(providerConfigFromFields(badKind))
        assertNull(providerConfigFromFields(blankId))
    }

    @Test fun `per-item mapping defaults a missing kind`() {
        val fields = mapOf("id" to "prov-3", "displayName" to "X", "baseUrl" to "https://example.com/v1", "model" to "m")
        assertEquals(ProviderKind.OPENAI_COMPATIBLE, providerConfigFromFields(fields)?.kind)
    }

    @Test fun `malformed config document yields an empty list`() {
        assertTrue(parseProviderConfigsJson("not json at all").isEmpty())
        assertTrue(parseProviderConfigsJson("").isEmpty())
    }

    // ---- L-11: HTTP exception is Ollama-only ----

    @Test fun `http localhost is rejected for cloud kinds`() {
        val openai = ProviderConfig.newConfig(ProviderKind.OPENAI)
            .copy(baseUrl = "http://localhost:11434/v1")
        val error = openai.validate()
        assertTrue(error != null)
        assertTrue(error!!.contains("Ollama"))
    }

    @Test fun `http localhost is accepted for Ollama`() {
        val ollama = ProviderConfig.newConfig(ProviderKind.OLLAMA)
            .copy(baseUrl = "http://localhost:11434/v1")
        assertNull(ollama.validate())
    }

    @Test fun `http on a non-localhost host is rejected for Ollama too`() {
        val ollama = ProviderConfig.newConfig(ProviderKind.OLLAMA)
            .copy(baseUrl = "http://192.168.0.5:11434/v1")
        assertTrue(ollama.validate() != null)
    }

    // ---- M-02: known hosts ----

    @Test fun `known hosts are the three cloud defaults plus localhost`() {
        assertTrue(ProviderConfig.isKnownHost("https://api.openai.com/v1"))
        assertTrue(ProviderConfig.isKnownHost("https://api.anthropic.com/v1"))
        assertTrue(ProviderConfig.isKnownHost("https://api.groq.com/openai/v1"))
        assertTrue(ProviderConfig.isKnownHost("http://localhost:11434/v1"))
        assertFalse(ProviderConfig.isKnownHost("https://api-gratis.exemplo.ru/v1"))
        assertFalse(ProviderConfig.isKnownHost("https://groq.com.evil.example/v1"))
        assertFalse(ProviderConfig.isKnownHost("not a url"))
    }

    @Test fun `hostOf extracts the lowercase host`() {
        assertEquals("api.groq.com", ProviderConfig.hostOf("https://API.GROQ.COM/openai/v1"))
        assertNull(ProviderConfig.hostOf("not a url"))
    }

    // ---- M-17: centralised provider error formatting redacts ----

    @Test fun `provider error message redacts a leaked key`() {
        val leaked = "sk-abcdefghij1234567890abcdefghij1234567890abcd"
        val message = formatProviderErrorMessage("Groq", RuntimeException("401 bad key $leaked"))
        assertFalse(message.contains(leaked))
        assertTrue(message.contains("Groq"))
        assertTrue(message.contains("[redacted]"))
    }

    @Test fun `provider error message falls back when the exception has none`() {
        assertEquals(
            "Falha ao chamar Groq: erro desconhecido",
            formatProviderErrorMessage("Groq", null)
        )
    }
}
