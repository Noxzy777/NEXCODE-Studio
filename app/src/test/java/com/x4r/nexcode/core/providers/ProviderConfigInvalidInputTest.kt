package com.x4r.nexcode.core.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Invalid-input matrix for provider configs (1.0.0, spec §8.3) — the cases
 * beyond the ones already covered by ProviderConfigTest. The form in the AI
 * Control Center relies on [ProviderConfig.validate] as the last line of
 * defence: every entry below must be rejected with a PT-BR message and
 * never saved.
 */
class ProviderConfigInvalidInputTest {

    private fun openai() = ProviderConfig.newConfig(ProviderKind.OPENAI)

    @Test fun `ftp scheme is rejected`() {
        assertEquals(
            "A URL base precisa começar com http:// ou https://.",
            openai().copy(baseUrl = "ftp://api.openai.com/v1").validate()
        )
    }

    @Test fun `blank base url is rejected`() {
        assertEquals("Informe a URL base do provedor.", openai().copy(baseUrl = "  ").validate())
    }

    @Test fun `whitespace inside the base url is rejected`() {
        assertTrue(openai().copy(baseUrl = "https://api.openai.com/v1 com espaço").validate() != null)
        assertTrue(openai().copy(baseUrl = "https://api.openai.com/v1 ").validate() != null)
    }

    @Test fun `fragment in the base url is rejected`() {
        assertTrue(openai().copy(baseUrl = "https://api.openai.com/v1#secao").validate() != null)
    }

    @Test fun `port outside 1-65535 is rejected`() {
        assertTrue(openai().copy(baseUrl = "https://api.openai.com:0/v1").validate() != null)
        assertTrue(openai().copy(baseUrl = "https://api.openai.com:70000/v1").validate() != null)
        assertNull(openai().copy(baseUrl = "https://api.openai.com:443/v1").validate())
    }

    @Test fun `blank name is rejected`() {
        assertEquals("Dê um nome ao provedor.", openai().copy(displayName = "  ").validate())
    }

    @Test fun `http localhost is rejected for a cloud kind`() {
        // 0.9.9, L-11: the cleartext exception is Ollama-only, even on localhost.
        val compatible = ProviderConfig.newConfig(ProviderKind.OPENAI_COMPATIBLE)
        assertTrue(compatible.copy(baseUrl = "http://localhost:8080/v1").validate() != null)
    }

    @Test fun `http on a non-localhost host is rejected for ollama too`() {
        val ollama = ProviderConfig.newConfig(ProviderKind.OLLAMA)
        assertTrue(ollama.copy(baseUrl = "http://192.168.1.10:11434/v1").validate() != null)
        assertNull(ollama.copy(baseUrl = "http://localhost:11434/v1").validate())
    }

    @Test fun `https cloud url with a model validates`() {
        assertNull(openai().copy(baseUrl = "https://api.openai.com/v1", model = "gpt-4o-mini").validate())
    }
}
