// NEXCODE Studio 1.0.0 — MCP server configuration (client side).
//
// A configured MCP server is metadata only: id, name, transport, URL or
// command, auth kind, timeouts, per-tool enable state. Secrets are NEVER
// stored here — an API key / bearer token lives in the Keystore vault
// ([com.x4r.nexcode.core.providers.ProviderKeyVault]) and is referenced by
// [keyRef] only. This mirrors ProviderConfig / ProviderConfigStore.

package com.x4r.nexcode.core.mcp

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Transport a configured server speaks. */
enum class McpTransportKind {
    /** Streamable HTTP 2025-11-25 — the only fully supported client transport in 1.0.0. */
    STREAMABLE_HTTP,

    /** stdio — NOT launchable in 1.0.0 (see StdioServerLauncher); config is stored, never connected. */
    STDIO,
}

/**
 * Authentication for one MCP server, MVP scope (architecture §5.4):
 * no auth, API key header, or static bearer token — all resolved from the
 * vault at call time. OAuth 2.1 is NOT a variant here: a server that
 * requires it is reported as unsupported ([McpOAuthRequiredException]),
 * never faked with an improvised flow.
 */
sealed interface McpAuth {
    /** No credential is sent. Only accepted for loopback URLs unless the user explicitly confirms the risk. */
    data object NoAuth : McpAuth

    /** `X-Api-Key: <vault value>` (or another header name chosen by the user). */
    data class ApiKey(val headerName: String, val keyRef: String) : McpAuth

    /** `Authorization: Bearer <vault value>` on every request. */
    data class Bearer(val keyRef: String) : McpAuth
}

/**
 * One MCP server the user configured. Persisted by [McpServerStore] as JSON;
 * the secret itself is never in this object.
 */
data class McpServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val transport: McpTransportKind = McpTransportKind.STREAMABLE_HTTP,
    /** Streamable HTTP endpoint, e.g. http://127.0.0.1:8765/mcp. Blank for stdio. */
    val url: String = "",
    /** stdio command + args (stored for Phase 2D; never executed in 1.0.0). */
    val command: List<String> = emptyList(),
    /** stdio environment (never contains secrets; credentials go via the vault). */
    val env: Map<String, String> = emptyMap(),
    val auth: McpAuth = McpAuth.NoAuth,
    val enabled: Boolean = true,
    /** Per-call timeout for tools/call; clamped to [McpLimits.MAX_TOOL_CALL_TIMEOUT_MS]. */
    val toolTimeoutMs: Int = McpLimits.DEFAULT_TOOL_CALL_TIMEOUT_MS,
    /** Tools the user disabled on this server (qualified as plain tool names). */
    val disabledTools: Set<String> = emptySet(),
    /**
     * WRITE tools the user marked "always allow on this server" (revocable).
     * EXEC tools can NEVER be always-allowed; SENSITIVE tools are blocked
     * unless the user unlocks them explicitly per server (see McpToolInvoker).
     */
    val alwaysAllowTools: Set<String> = emptySet(),
    /** SENSITIVE tools unlocked for this server (off by default; explicit toggle + warning in UI). */
    val sensitiveUnlocked: Boolean = false,
) {
    /** Fail-closed validation. Returns the first problem, or null when valid. */
    fun validate(): String? {
        if (name.isBlank()) return "Server name is required."
        if (name.length > 128) return "Server name is too long (max 128 characters)."
        if (id.isBlank()) return "Server id is required."
        if (toolTimeoutMs <= 0 || toolTimeoutMs > McpLimits.MAX_TOOL_CALL_TIMEOUT_MS) {
            return "Tool timeout must be between 1 and ${McpLimits.MAX_TOOL_CALL_TIMEOUT_MS} ms."
        }
        return when (transport) {
            McpTransportKind.STREAMABLE_HTTP -> {
                if (url.isBlank()) return "Server URL is required for Streamable HTTP."
                val lower = url.lowercase()
                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                    return "Server URL must start with http:// or https://."
                }
                // loopback-only is NOT required for remote servers, but a
                // cleartext URL to a non-loopback host is a deliberate risk:
                // the user must confirm it in the UI (see McpScreen).
                null
            }
            McpTransportKind.STDIO -> {
                if (command.isEmpty()) return "A stdio command is required."
                // Stored, never executed in 1.0.0 — the launcher refuses.
                null
            }
        }
    }

    /** True when this URL points at the device itself (no-auth is safe there). */
    fun isLoopbackUrl(): Boolean {
        val host = runCatching { java.net.URL(url).host }.getOrNull() ?: return false
        return host == "localhost" || host == "127.0.0.1" || host == "::1"
    }

    /** Headers for one request, resolving the credential from the vault. */
    fun authHeaders(vaultValue: String?): Map<String, String> = when (auth) {
        is McpAuth.NoAuth -> emptyMap()
        is McpAuth.ApiKey -> {
            val value = vaultValue ?: throw McpAuthException("API key for server \"$name\" is missing from the vault.")
            mapOf((auth as McpAuth.ApiKey).headerName to value)
        }
        is McpAuth.Bearer -> {
            val value = vaultValue ?: throw McpAuthException("Bearer token for server \"$name\" is missing from the vault.")
            mapOf("Authorization" to "Bearer $value")
        }
    }

    /** The vault keyRef this config's credential lives under, if any. */
    fun keyRef(): String? = when (val a = auth) {
        is McpAuth.ApiKey -> a.keyRef
        is McpAuth.Bearer -> a.keyRef
        is McpAuth.NoAuth -> null
    }

    fun toJson(): JSONObject =
        JSONObject().apply {
            put("id", id)
            put("name", name)
            put("transport", transport.name)
            put("url", url)
            put("command", JSONArray(command))
            put("env", JSONObject(env))
            when (val a = auth) {
                is McpAuth.NoAuth -> put("authKind", "NONE")
                is McpAuth.ApiKey -> {
                    put("authKind", "API_KEY")
                    put("authHeader", a.headerName)
                    put("keyRef", a.keyRef)
                }
                is McpAuth.Bearer -> {
                    put("authKind", "BEARER")
                    put("keyRef", a.keyRef)
                }
            }
            put("enabled", enabled)
            put("toolTimeoutMs", toolTimeoutMs)
            put("disabledTools", JSONArray(disabledTools.toList()))
            put("alwaysAllowTools", JSONArray(alwaysAllowTools.toList()))
            put("sensitiveUnlocked", sensitiveUnlocked)
        }

    companion object {
        fun fromJson(obj: JSONObject): McpServerConfig? {
            return runCatching {
                val authKind = obj.optString("authKind", "NONE")
                val auth: McpAuth = when (authKind) {
                    "API_KEY" -> McpAuth.ApiKey(
                        obj.optString("authHeader", "X-Api-Key").ifBlank { "X-Api-Key" },
                        obj.optString("keyRef", ""),
                    )
                    "BEARER" -> McpAuth.Bearer(obj.optString("keyRef", ""))
                    else -> McpAuth.NoAuth
                }
                val command = mutableListOf<String>()
                val cmdArray = obj.optJSONArray("command")
                if (cmdArray != null) for (i in 0 until cmdArray.length()) command += cmdArray.optString(i)
                val env = mutableMapOf<String, String>()
                val envObj = obj.optJSONObject("env")
                if (envObj != null) {
                    val keys = envObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        env[k] = envObj.optString(k)
                    }
                }
                fun stringSet(key: String): Set<String> {
                    val out = mutableSetOf<String>()
                    val arr = obj.optJSONArray(key)
                    if (arr != null) for (i in 0 until arr.length()) out += arr.optString(i)
                    return out
                }
                McpServerConfig(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    name = obj.optString("name", ""),
                    transport = runCatching {
                        McpTransportKind.valueOf(obj.optString("transport", "STREAMABLE_HTTP"))
                    }.getOrDefault(McpTransportKind.STREAMABLE_HTTP),
                    url = obj.optString("url", ""),
                    command = command,
                    env = env,
                    auth = auth,
                    enabled = obj.optBoolean("enabled", true),
                    toolTimeoutMs = obj.optInt("toolTimeoutMs", McpLimits.DEFAULT_TOOL_CALL_TIMEOUT_MS),
                    disabledTools = stringSet("disabledTools"),
                    alwaysAllowTools = stringSet("alwaysAllowTools"),
                    sensitiveUnlocked = obj.optBoolean("sensitiveUnlocked", false),
                )
            }.getOrNull()
        }
    }
}
