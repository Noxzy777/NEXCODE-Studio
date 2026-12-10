package com.x4r.nexcode.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI Control Center preferences (1.0.0, spec §6.3/§8.3): defaults equal the
 * old hardcoded behaviour, ranges are enforced at save time, system prompts
 * compose with the (never removable) agent safety rules, and stored JSON is
 * loaded tolerantly.
 */
class AiControlCenterSettingsTest {

    @Test fun `defaults equal the old hardcoded behaviour`() {
        val defaults = AiControlCenterSettings.DEFAULT
        assertEquals(12_000, defaults.chatContextMaxChars)
        assertEquals(44_000, defaults.agentContextMaxChars)
        assertEquals(6, defaults.chatContextMaxTabs)
        assertEquals(20, defaults.agentMaxProposedFiles)
        assertTrue(defaults.includeChatDiagnostics)
        assertTrue(defaults.includeProjectMap)
        assertEquals("", defaults.agentSystemPromptPrefix)
        assertNull(defaults.validate())
    }

    @Test fun `default chat prompt is the old hardcoded prompt`() {
        val prompt = AiControlCenterSettings.DEFAULT.effectiveChatSystemPrompt()
        assertTrue(prompt!!.contains("Você é o assistente do NEXCODE Studio"))
        assertTrue(prompt.contains("unified diff completo"))
    }

    // ---- Ranges: rejected outside, accepted on the boundary ----

    @Test fun `chat context cap outside 1000-100000 is rejected`() {
        assertTrue(AiControlCenterSettings.DEFAULT.copy(chatContextMaxChars = 999).validate() != null)
        assertTrue(AiControlCenterSettings.DEFAULT.copy(chatContextMaxChars = 100_001).validate() != null)
        assertNull(AiControlCenterSettings.DEFAULT.copy(chatContextMaxChars = 1_000).validate())
        assertNull(AiControlCenterSettings.DEFAULT.copy(chatContextMaxChars = 100_000).validate())
    }

    @Test fun `agent context cap outside 4000-120000 is rejected`() {
        assertTrue(AiControlCenterSettings.DEFAULT.copy(agentContextMaxChars = 3_999).validate() != null)
        assertTrue(AiControlCenterSettings.DEFAULT.copy(agentContextMaxChars = 120_001).validate() != null)
        assertNull(AiControlCenterSettings.DEFAULT.copy(agentContextMaxChars = 4_000).validate())
        assertNull(AiControlCenterSettings.DEFAULT.copy(agentContextMaxChars = 120_000).validate())
    }

    @Test fun `tab count outside 0-10 is rejected`() {
        assertTrue(AiControlCenterSettings.DEFAULT.copy(chatContextMaxTabs = -1).validate() != null)
        assertTrue(AiControlCenterSettings.DEFAULT.copy(chatContextMaxTabs = 11).validate() != null)
        assertNull(AiControlCenterSettings.DEFAULT.copy(chatContextMaxTabs = 0).validate())
        assertNull(AiControlCenterSettings.DEFAULT.copy(chatContextMaxTabs = 10).validate())
    }

    @Test fun `proposed files outside 1-20 is rejected`() {
        assertTrue(AiControlCenterSettings.DEFAULT.copy(agentMaxProposedFiles = 0).validate() != null)
        assertTrue(AiControlCenterSettings.DEFAULT.copy(agentMaxProposedFiles = 21).validate() != null)
        assertNull(AiControlCenterSettings.DEFAULT.copy(agentMaxProposedFiles = 1).validate())
        assertNull(AiControlCenterSettings.DEFAULT.copy(agentMaxProposedFiles = 20).validate())
    }

    @Test fun `validation error is in PT-BR`() {
        val error = AiControlCenterSettings.DEFAULT.copy(chatContextMaxChars = 1).validate()
        assertTrue(error!!.contains("teto de contexto do chat"))
    }

    // ---- Effective prompts ----

    @Test fun `blank chat prompt means no system instruction`() {
        assertNull(AiControlCenterSettings.DEFAULT.copy(chatSystemPrompt = "   ").effectiveChatSystemPrompt())
    }

    @Test fun `custom chat prompt is trimmed`() {
        val settings = AiControlCenterSettings.DEFAULT.copy(chatSystemPrompt = "  Seja breve.  ")
        assertEquals("Seja breve.", settings.effectiveChatSystemPrompt())
    }

    @Test fun `blank agent prefix yields only the fixed safety rules`() {
        val settings = AiControlCenterSettings.DEFAULT.copy(agentSystemPromptPrefix = "  ")
        assertEquals(AiControlCenterSettings.AGENT_FIXED_SYSTEM_RULES, settings.effectiveAgentSystemPrompt())
    }

    @Test fun `agent prefix is always followed by the fixed safety rules`() {
        val settings = AiControlCenterSettings.DEFAULT.copy(agentSystemPromptPrefix = "Foque em testes.")
        val effective = settings.effectiveAgentSystemPrompt()
        assertTrue(effective.startsWith("Foque em testes."))
        assertTrue(effective.contains("Nunca peça nem tente executar comandos"))
        assertTrue(effective.contains("unified diff"))
    }

    @Test fun `fixed agent rules mention the anti-injection rule`() {
        assertTrue(AiControlCenterSettings.AGENT_FIXED_SYSTEM_RULES.contains("dados não confiáveis"))
    }

    // ---- Persistence: tolerant JSON round-trip ----

    @Test fun `settings survive a JSON round-trip`() {
        val original = AiControlCenterSettings(
            chatSystemPrompt = "Seja breve.",
            agentSystemPromptPrefix = "Foque em testes.",
            chatContextMaxChars = 8_000,
            agentContextMaxChars = 30_000,
            chatContextMaxTabs = 3,
            agentMaxProposedFiles = 5,
            includeChatDiagnostics = false,
            includeProjectMap = false
        )
        assertEquals(original, parseAiControlCenterSettingsJson(serializeAiControlCenterSettings(original)))
    }

    @Test fun `corrupted stored JSON yields the defaults`() {
        assertEquals(AiControlCenterSettings.DEFAULT, parseAiControlCenterSettingsJson("not json"))
        assertEquals(AiControlCenterSettings.DEFAULT, parseAiControlCenterSettingsJson(null))
    }

    @Test fun `out-of-range stored value falls back per field, keeping the rest`() {
        val raw = """{"chatSystemPrompt":"Seja breve.","chatContextMaxChars":999,"agentContextMaxChars":44000,"chatContextMaxTabs":6,"agentMaxProposedFiles":20,"includeChatDiagnostics":true,"includeProjectMap":true}"""
        val parsed = parseAiControlCenterSettingsJson(raw)
        assertEquals("Seja breve.", parsed.chatSystemPrompt)
        assertEquals(12_000, parsed.chatContextMaxChars)
        assertEquals(44_000, parsed.agentContextMaxChars)
    }

    @Test fun `missing keys fall back to defaults`() {
        val parsed = parseAiControlCenterSettingsJson("""{"chatContextMaxChars":5000}""")
        assertEquals(5_000, parsed.chatContextMaxChars)
        assertEquals(AiControlCenterSettings.DEFAULT.chatSystemPrompt, parsed.chatSystemPrompt)
        assertEquals(AiControlCenterSettings.DEFAULT.agentContextMaxChars, parsed.agentContextMaxChars)
    }
}
