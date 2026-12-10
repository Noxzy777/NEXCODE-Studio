package com.x4r.nexcode.core.providers

import com.x4r.nexcode.core.model.ChatMessage
import com.x4r.nexcode.core.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderConfigTest {

    @Test fun `defaults point at the right endpoints`() {
        assertEquals("https://api.openai.com/v1", ProviderConfig.defaultBaseUrl(ProviderKind.OPENAI))
        assertEquals("https://api.anthropic.com/v1", ProviderConfig.defaultBaseUrl(ProviderKind.ANTHROPIC))
        assertEquals("https://api.groq.com/openai/v1", ProviderConfig.defaultBaseUrl(ProviderKind.OPENAI_COMPATIBLE))
        assertEquals("http://localhost:11434/v1", ProviderConfig.defaultBaseUrl(ProviderKind.OLLAMA))
    }

    @Test fun `validation rejects a non-http base url`() {
        val config = ProviderConfig.newConfig(ProviderKind.OPENAI).copy(baseUrl = "api.openai.com")
        assertEquals("A URL base precisa começar com http:// ou https://.", config.validate())
    }

    @Test fun `validation rejects provider URLs with embedded credentials or query strings`() {
        val base = ProviderConfig.newConfig(ProviderKind.OPENAI)
        assertTrue(base.copy(baseUrl = "https://user:pass@example.com/v1").validate() != null)
        assertTrue(base.copy(baseUrl = "https://example.com/v1?api_key=secret").validate() != null)
        assertTrue(base.copy(baseUrl = "https://").validate() != null)
        assertTrue(base.copy(baseUrl = "http://example.com/v1").validate() != null)
        // 0.9.9, L-11: the HTTP exception is Ollama-only now — a cloud kind
        // on http://localhost is rejected, Ollama on localhost still passes.
        assertTrue(base.copy(baseUrl = "http://localhost:11434/v1").validate() != null)
        assertNull(ProviderConfig.newConfig(ProviderKind.OLLAMA).copy(baseUrl = "http://localhost:11434/v1").validate())
    }

    @Test fun `validation rejects a blank model`() {
        val config = ProviderConfig.newConfig(ProviderKind.OLLAMA).copy(model = "  ")
        assertTrue(config.validate() != null)
    }

    @Test fun `ollama needs no key but cloud providers do`() {
        val ollama = ProviderConfig.newConfig(ProviderKind.OLLAMA)
        assertTrue(ollama.isConfigured)
        val openai = ProviderConfig.newConfig(ProviderKind.OPENAI)
        assertFalse(openai.isConfigured)
        assertTrue(openai.copy(keyRef = "prov-openai").isConfigured)
    }

    // 0.9.9, L-05: maskApiKey was removed (dead code with a false guarantee
    // comment) — the key never appears in UI/logs, not even masked. The old
    // "mask shows only the last four characters" test was removed with it.

    @Test fun `in-memory session store round-trips`() {
        val store = InMemoryChatSessionStore()
        val session = ChatSession("s1", "p1", "Conversa")
            .withMessage(ChatMessage(MessageRole.USER, "Olá, explique este arquivo"))
        store.saveSession(session)
        val loaded = store.loadSession("s1")!!
        assertEquals(1, loaded.messages.size)
        assertEquals("Olá, explique este arquivo", loaded.title)
        store.deleteSession("s1")
        assertNull(store.loadSession("s1"))
    }

    @Test fun `session title comes from the first user message`() {
        val session = ChatSession("s1", null, "Nova conversa")
            .withMessage(ChatMessage(MessageRole.USER, "Revisar o MainActivity"))
        assertEquals("Revisar o MainActivity", session.title)
    }
}
