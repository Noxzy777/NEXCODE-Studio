package com.x4r.nexcode.core.providers

import com.x4r.nexcode.core.model.ChatMessage
import com.x4r.nexcode.core.model.MessageRole
import com.x4r.nexcode.core.tools.SecretRedactor
import java.net.URI

/**
 * Extensible AI provider architecture (own design; the provider surface —
 * OpenAI, Anthropic, OpenAI-compatible, Ollama/local — follows the contract
 * the redesign specified; no AndroidHarness llm/ code was copied).
 *
 * Security rules:
 * - API keys are NEVER stored in this model. [ProviderConfig] holds only a
 *   [keyRef] (an opaque reference into the Android Keystore vault). The
 *   actual secret lives in [ProviderKeyVault] and is never logged.
 * - The key never appears in UI/logs, not even masked: there is no
 *   "show last 4 characters" path anywhere (0.9.9, L-05 — the old
 *   maskApiKey helper was dead code and its comment claimed a guarantee
 *   no code path enforced, so both were removed).
 */
enum class ProviderKind(val label: String) {
    OPENAI("OpenAI"),
    ANTHROPIC("Anthropic"),
    OPENAI_COMPATIBLE("OpenAI-compatível"),
    OLLAMA("Ollama / local")
}

data class ProviderConfig(
    val id: String,
    val kind: ProviderKind,
    val displayName: String,
    val baseUrl: String,
    val model: String,
    /** Opaque Keystore reference; null when no key is stored. Never the key itself. */
    val keyRef: String? = null
) {
    /** A provider is usable when its endpoint + model validate and, for cloud kinds, a key is stored. */
    val isConfigured: Boolean get() = validate() == null && (kind == ProviderKind.OLLAMA || keyRef != null)

    /** Returns the validation error in PT-BR, or null when the config is valid. */
    fun validate(): String? {
        if (displayName.isBlank()) return "Dê um nome ao provedor."
        if (baseUrl.isBlank()) return "Informe a URL base do provedor."
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            return "A URL base precisa começar com http:// ou https://."
        }
        val endpoint = runCatching { URI(baseUrl) }.getOrNull()
        if (endpoint == null || endpoint.host.isNullOrBlank() || endpoint.userInfo != null ||
            endpoint.query != null || endpoint.fragment != null || baseUrl.any(Char::isWhitespace) ||
            (endpoint.port != -1 && endpoint.port !in 1..65535)
        ) {
            return "A URL base do provedor é inválida ou contém credenciais/parâmetros não permitidos."
        }
        // HTTP sem TLS é permitido SOMENTE para o Ollama local em localhost
        // (0.9.9, L-11): a exceção é por kind, não só por host — um kind cloud
        // apontado para http://localhost antes passava aqui e enviava a chave
        // em claro para o loopback.
        if (endpoint.scheme.equals("http", ignoreCase = true) &&
            !(kind == ProviderKind.OLLAMA && endpoint.host.equals("localhost", ignoreCase = true))
        ) {
            return "Conexões HTTP sem TLS são permitidas somente para o Ollama local em localhost."
        }
        if (model.isBlank()) return "Informe o modelo."
        return null
    }

    companion object {
        fun defaultBaseUrl(kind: ProviderKind): String = when (kind) {
            ProviderKind.OPENAI -> "https://api.openai.com/v1"
            ProviderKind.ANTHROPIC -> "https://api.anthropic.com/v1"
            ProviderKind.OPENAI_COMPATIBLE -> "https://api.groq.com/openai/v1"
            ProviderKind.OLLAMA -> "http://localhost:11434/v1"
        }

        fun defaultModel(kind: ProviderKind): String = when (kind) {
            ProviderKind.OPENAI -> "gpt-4o-mini"
            ProviderKind.ANTHROPIC -> "claude-sonnet-4-5"
            ProviderKind.OPENAI_COMPATIBLE -> "openai/gpt-oss-20b"
            ProviderKind.OLLAMA -> "llama3.2"
        }

        fun newConfig(kind: ProviderKind): ProviderConfig = ProviderConfig(
            id = "prov-${kind.name.lowercase()}-${System.currentTimeMillis()}",
            kind = kind,
            displayName = kind.label,
            baseUrl = defaultBaseUrl(kind),
            model = defaultModel(kind)
        )

        /**
         * Hosts conhecidos dos provedores suportados (0.9.9, M-02). Salvar um
         * baseUrl com host fora desta lista exige confirmação explícita na UI:
         * a chave e o conteúdo do workspace serão enviados para esse host.
         * `localhost` cobre o Ollama local; hosts customizados legítimos
         * (OpenAI-compatível) continuam permitidos, só não silenciosamente.
         */
        val KNOWN_HOSTS: Set<String> = setOf(
            "api.openai.com",
            "api.anthropic.com",
            "api.groq.com",
            "localhost"
        )

        /** Host (minúsculo) do baseUrl, ou null quando a URL não é parseável. */
        fun hostOf(baseUrl: String): String? =
            runCatching { URI(baseUrl) }.getOrNull()?.host?.lowercase()

        /** True quando o host do baseUrl está em [KNOWN_HOSTS]. */
        fun isKnownHost(baseUrl: String): Boolean {
            val host = hostOf(baseUrl) ?: return false
            return host in KNOWN_HOSTS
        }
    }
}

/**
 * Formatação centralizada de erros de provedor (0.9.9, M-17): a mensagem da
 * exceção é SEMPRE redigida antes de chegar à UI ou ao histórico persistido.
 * Mensagens de rede/IO fora do [HttpAiProvider] chegam cruas aqui (ex.:
 * proxy que ecoa o header Authorization) — este é o último salto de defesa.
 */
fun formatProviderErrorMessage(providerDisplayName: String, error: Throwable?): String {
    val detail = SecretRedactor.redact(error?.message ?: "erro desconhecido").take(300)
    return "Falha ao chamar $providerDisplayName: $detail"
}

data class ChatSession(
    val id: String,
    val providerId: String?,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun withMessage(message: ChatMessage): ChatSession {
        val title = if (messages.isEmpty() && message.role == MessageRole.USER) {
            message.content.take(48).trim()
        } else title
        return copy(messages = messages + message, title = title, updatedAtMillis = System.currentTimeMillis())
    }
}

/** Persistence contract for chat sessions. Implementations must never persist API keys. */
interface ChatSessionStore {
    fun listSessions(): List<ChatSession>
    fun saveSession(session: ChatSession)
    fun deleteSession(id: String)
    fun loadSession(id: String): ChatSession?
}

/** In-memory store (used by unit tests and as a fallback when disk storage is unavailable). */
class InMemoryChatSessionStore : ChatSessionStore {
    private val sessions = LinkedHashMap<String, ChatSession>()
    override fun listSessions(): List<ChatSession> = sessions.values.sortedByDescending { it.updatedAtMillis }
    override fun saveSession(session: ChatSession) { sessions[session.id] = session }
    override fun deleteSession(id: String) { sessions.remove(id) }
    override fun loadSession(id: String): ChatSession? = sessions[id]
}

/** Key vault contract: secrets are stored encrypted (Android Keystore AES-GCM) and never logged. */
interface ProviderKeyVault {
    fun put(keyRef: String, apiKey: String)
    fun get(keyRef: String): String?
    fun delete(keyRef: String)
    fun has(keyRef: String): Boolean

    /** All stored key references (0.9.9, H-01 — orphan sweep). */
    fun listKeyRefs(): Set<String> = emptySet()

    /**
     * Deletes ciphertexts whose keyRef no longer belongs to any stored
     * provider config (0.9.9, H-01). Returns the removed refs.
     */
    fun pruneOrphanedKeys(knownKeyRefs: Set<String>): Set<String> = emptySet()

    /**
     * Re-ciphers any legacy ciphertext written without GCM AAD with the
     * current AAD binding, eagerly (0.9.9, M-05). Safe to call repeatedly;
     * already-migrated entries are a no-op.
     */
    fun migrateLegacyCiphertexts()

    /**
     * Deletes the Keystore master key itself (0.9.9, L-13). Called when the
     * last provider is removed / all keys are forgotten. This deletes the
     * key material from the Keystore; ciphertexts left in SharedPreferences
     * become undecryptable. Limitation: flash storage cannot guarantee
     * physical erasure of the old ciphertext bytes — the wipe is logical
     * (Keystore entry + prefs entries removed), not a secure-erase of flash.
     */
    fun deleteMasterKey()
}
