// NEXCODE Studio 1.0.0 — MCP server store (client side) + config export.
//
// Persistence follows ProviderConfigStore: SharedPreferences JSON, metadata
// only — secrets live in the Keystore vault, referenced by keyRef. One
// corrupt entry is dropped, never the whole list.
//
// Export (architecture §5.6) generates Codex TOML and Claude JSON for the
// user's own servers. Export NEVER includes secret values — only the
// environment-variable name the token must be placed in. Export is text
// the user copies; the app never writes to ~/.codex/ or any other machine.

package com.x4r.nexcode.core.mcp

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/** SharedPreferences persistence for [McpServerConfig] lists. */
class McpServerStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadServers(): List<McpServerConfig> {
        val raw = prefs.getString(SERVERS_KEY, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<McpServerConfig>()
        for (i in 0 until array.length()) {
            // One corrupt entry is dropped; the rest survive.
            runCatching { array.getJSONObject(i) }.getOrNull()
                ?.let { McpServerConfig.fromJson(it) }?.let { out += it }
        }
        return out
    }

    fun saveServers(servers: List<McpServerConfig>) {
        val array = JSONArray()
        servers.forEach { array.put(it.toJson()) }
        prefs.edit().putString(SERVERS_KEY, array.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "nexcode_mcp_servers"
        const val SERVERS_KEY = "servers"

        /**
         * Environment-variable name a server's token is expected in.
         * Derived from the server name (sanitized); the VALUE is never here.
         */
        fun envVarName(server: McpServerConfig): String {
            val safe = server.name.uppercase()
                .map { if (it.isLetterOrDigit()) it else '_' }
                .joinToString("")
                .trim('_')
                .ifBlank { "SERVER" }
            return "NEXCODE_MCP_${safe}_TOKEN"
        }

        /**
         * Codex TOML export (`~/.codex/config.toml`, [mcp_servers.<name>]).
         * Only Streamable HTTP servers are exported: stdio entries cannot
         * run on the phone and are listed as a comment instead of a broken
         * entry. Timeouts are >= 120 s for build tools (architecture §3.4).
         */
        fun exportCodexToml(servers: List<McpServerConfig>): String {
            val sb = StringBuilder()
            sb.append("# NEXCODE Studio — MCP servers (exported; paste into ~/.codex/config.toml)\n")
            sb.append("# Tokens are NOT in this file: set each NEXCODE_MCP_*_TOKEN variable first.\n")
            sb.append("# The NEXCODE server itself is reachable only via `adb reverse` (see docs/mcp-codex-setup-1.0.0.md).\n")
            for (server in servers) {
                if (!server.enabled) continue
                val tableName = server.name.lowercase()
                    .map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }
                    .joinToString("")
                    .trim('_')
                    .ifBlank { "server" }
                sb.append("\n[mcp_servers.$tableName]\n")
                when (server.transport) {
                    McpTransportKind.STREAMABLE_HTTP -> {
                        sb.append("url = \"${server.url}\"\n")
                        if (server.auth is McpAuth.Bearer || server.auth is McpAuth.ApiKey) {
                            sb.append("bearer_token_env_var = \"${envVarName(server)}\"\n")
                        }
                        val timeoutSec = (server.toolTimeoutMs / 1000).coerceAtLeast(120)
                        sb.append("tool_timeout_sec = $timeoutSec\n")
                    }
                    McpTransportKind.STDIO -> {
                        sb.append("# stdio server — NOT exported as a runnable entry: stdio MCP servers\n")
                        sb.append("# cannot run on the phone (no npx/uvx; W^X). Configure the same\n")
                        sb.append("# server as Streamable HTTP, or run it on the PC directly.\n")
                    }
                }
            }
            return sb.toString()
        }

        /**
         * Claude JSON export (`{ "mcpServers": { ... } }`, Claude Desktop /
         * Cursor format). Same no-secrets rule as the TOML export.
         */
        fun exportClaudeJson(servers: List<McpServerConfig>): String {
            val sb = StringBuilder()
            sb.append("{\n  \"mcpServers\": {")
            var first = true
            for (server in servers) {
                if (!server.enabled || server.transport != McpTransportKind.STREAMABLE_HTTP) continue
                if (!first) sb.append(",")
                first = false
                sb.append("\n    \"${escapeJson(server.name)}\": {\n")
                sb.append("      \"url\": \"${escapeJson(server.url)}\"")
                if (server.auth is McpAuth.Bearer || server.auth is McpAuth.ApiKey) {
                    sb.append(",\n      \"headers\": {\n")
                    sb.append("        \"Authorization\": \"Bearer \${${envVarName(server)}}\"\n")
                    sb.append("      }")
                }
                sb.append("\n    }")
            }
            sb.append(if (first) "}\n}" else "\n  }\n}")
            return sb.toString()
        }

        private fun escapeJson(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")
    }
}
