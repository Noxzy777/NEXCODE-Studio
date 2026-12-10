package com.x4r.nexcode.core.ai

import android.content.Context
import android.content.SharedPreferences
import com.x4r.nexcode.core.tools.SecretRedactor
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Classified cause of a failed provider probe (1.0.0, spec §5.2/§6.4).
 * The classification only re-reads an error that already happened — it
 * performs no extra network call and never claims a cause it did not
 * observe. Anything that does not match a known shape is [OTHER] and the
 * redacted error text (capped) is kept as the detail.
 */
enum class ProviderTestFailureCause(val label: String) {
    OFFLINE_DNS("Sem conexão / DNS"),
    TIMEOUT("Tempo esgotado"),
    INVALID_KEY("Chave inválida"),
    MODEL_OR_ENDPOINT("Modelo ou endpoint"),
    RATE_LIMIT("Limite de requisições"),
    OTHER("Outro erro")
}

/**
 * The last probe result for one provider (1.0.0, spec §6.4). Absence of an
 * entry means "never tested" — a valid state, never shown as OK or failed.
 * The detail is always redacted and capped: a probe error body can echo a
 * secret (proxy echoing an Authorization header), so no raw error text is
 * ever persisted or shown.
 */
data class ProviderTestStatus(
    val providerId: String,
    val ok: Boolean,
    val latencyMs: Long?,
    val cause: ProviderTestFailureCause?,
    val detail: String?,
    val testedAtMillis: Long
) {
    companion object {
        const val MAX_DETAIL_CHARS = 300
        const val MAX_RESPONSE_PREVIEW_CHARS = 120

        fun fromSuccess(providerId: String, latencyMs: Long, responseText: String): ProviderTestStatus {
            val preview = SecretRedactor.redact(responseText).trim().take(MAX_RESPONSE_PREVIEW_CHARS)
            return ProviderTestStatus(
                providerId = providerId,
                ok = true,
                latencyMs = latencyMs,
                cause = null,
                detail = preview.ifBlank { null },
                testedAtMillis = System.currentTimeMillis()
            )
        }

        fun fromFailure(providerId: String, latencyMs: Long, error: Throwable?): ProviderTestStatus =
            ProviderTestStatus(
                providerId = providerId,
                ok = false,
                latencyMs = latencyMs,
                cause = classifyProviderError(error),
                detail = SecretRedactor.redact(error?.message ?: "erro desconhecido").take(MAX_DETAIL_CHARS)
                    .ifBlank { null },
                testedAtMillis = System.currentTimeMillis()
            )
    }
}

/**
 * Pure error classification (spec §5.2): maps the exception type and the
 * `HTTP <code>` text [HttpAiProvider] already produces to a cause.
 * - `UnknownHostException` → offline/DNS (no route to the host at all).
 * - `SocketTimeoutException` and the provider total-time message ("tempo
 *   máximo") → timeout.
 * - HTTP 401 → the key was rejected; 400/404 → the model or endpoint the
 *   probe hit does not exist; 429 → the provider rate-limited the probe.
 * - `ConnectException` (e.g. Ollama not running on localhost) deliberately
 *   stays [OTHER]: it is not a DNS failure, and the detail carries the
 *   "Connection refused" text so the user can tell it apart.
 */
fun classifyProviderError(error: Throwable?): ProviderTestFailureCause {
    if (error == null) return ProviderTestFailureCause.OTHER
    if (error is UnknownHostException) return ProviderTestFailureCause.OFFLINE_DNS
    if (error is SocketTimeoutException) return ProviderTestFailureCause.TIMEOUT
    val message = error.message.orEmpty()
    if (message.contains("tempo máximo")) return ProviderTestFailureCause.TIMEOUT
    val httpCode = Regex("""HTTP (400|401|404|429)\b""").find(message)?.groupValues?.getOrNull(1)
    return when (httpCode) {
        "401" -> ProviderTestFailureCause.INVALID_KEY
        "400", "404" -> ProviderTestFailureCause.MODEL_OR_ENDPOINT
        "429" -> ProviderTestFailureCause.RATE_LIMIT
        else -> ProviderTestFailureCause.OTHER
    }
}

/** Pure JSON serialization of the per-provider status map (JVM-testable). */
fun serializeProviderTestStatuses(statuses: Map<String, ProviderTestStatus>): String =
    JSONObject().apply {
        statuses.values.forEach { status ->
            put(status.providerId, JSONObject().apply {
                put("ok", status.ok)
                if (status.latencyMs != null) put("latencyMs", status.latencyMs) else put("latencyMs", JSONObject.NULL)
                if (status.cause != null) put("cause", status.cause.name) else put("cause", JSONObject.NULL)
                if (status.detail != null) put("detail", status.detail) else put("detail", JSONObject.NULL)
                put("testedAtMillis", status.testedAtMillis)
            })
        }
    }.toString()

/**
 * Pure JSON parsing (JVM-testable): a malformed document yields an empty
 * map; each provider entry is parsed on its own, so ONE corrupted entry is
 * dropped instead of wiping every provider's status (same rule as
 * `parseProviderConfigsJson`).
 */
fun parseProviderTestStatusesJson(raw: String?): Map<String, ProviderTestStatus> {
    val obj = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
    val out = LinkedHashMap<String, ProviderTestStatus>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val providerId = keys.next()
        val status = runCatching {
            val entry = obj.getJSONObject(providerId)
            val testedAt = entry.optLong("testedAtMillis", 0L)
            if (providerId.isBlank() || testedAt <= 0L) return@runCatching null
            val latency = if (entry.isNull("latencyMs")) null
                else entry.optLong("latencyMs", -1L).takeIf { it >= 0L }
            val cause = if (entry.isNull("cause")) null
                else runCatching { ProviderTestFailureCause.valueOf(entry.optString("cause")) }.getOrNull()
            val detail = if (entry.isNull("detail")) null
                else entry.optString("detail").takeIf { it.isNotBlank() }
            ProviderTestStatus(
                providerId = providerId,
                ok = entry.optBoolean("ok", false),
                latencyMs = latency,
                cause = cause,
                detail = detail,
                testedAtMillis = testedAt
            )
        }.getOrNull() ?: continue
        out[providerId] = status
    }
    return out
}

/**
 * SharedPreferences persistence for the last probe result per provider.
 * Local only, never sent anywhere (spec §6.7: no AI usage telemetry).
 */
class ProviderTestStatusStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadStatuses(): Map<String, ProviderTestStatus> =
        parseProviderTestStatusesJson(prefs.getString(STATUSES_KEY, null))

    fun saveStatuses(statuses: Map<String, ProviderTestStatus>) {
        prefs.edit().putString(STATUSES_KEY, serializeProviderTestStatuses(statuses)).apply()
    }

    companion object {
        const val PREFS_NAME = "nexcode_provider_test_status"
        const val STATUSES_KEY = "statuses"
    }
}
