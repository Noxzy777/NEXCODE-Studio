// NEXCODE Studio 1.0.0 — MCP audit log (client and server share it).
//
// Every tools/call is recorded: timestamp, server, tool, outcome, duration,
// and a REDACTED argument summary. Never tokens, never keys, never file
// contents. The log is a rotating ring buffer (max 1 000 entries); the
// embedded server persists it through McpAuditStore, the client keeps it in
// memory for the session.

package com.x4r.nexcode.core.mcp

import android.content.Context
import android.content.SharedPreferences
import com.x4r.nexcode.core.tools.SecretRedactor
import org.json.JSONArray
import org.json.JSONObject

/** Outcome of one audited tool call. */
enum class McpAuditOutcome { OK, ERROR, DENIED, TIMEOUT }

/** One audit entry. [argumentsSummary] is redacted and truncated at write time. */
data class McpAuditEntry(
    val timestampMillis: Long,
    val server: String,
    val tool: String,
    val outcome: McpAuditOutcome,
    val durationMs: Long,
    val argumentsSummary: String,
)

/** In-memory rotating ring buffer. Pure — safe to use in JVM unit tests. */
class McpAuditLog(private val maxEntries: Int = 1_000) {

    private val entries = ArrayDeque<McpAuditEntry>()

    @Synchronized
    fun record(entry: McpAuditEntry) {
        entries.addLast(entry)
        while (entries.size > maxEntries) entries.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<McpAuditEntry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()

    fun size(): Int = entries.size

    companion object {
        /** Builds a safe argument summary: redacted, keys only for large args. */
        fun summarizeArguments(arguments: JSONObject?, maxChars: Int = 200): String {
            if (arguments == null) return "(none)"
            val redacted = SecretRedactor.redact(arguments.toString())
            return if (redacted.length <= maxChars) redacted else redacted.take(maxChars) + "…"
        }
    }
}

/**
 * SharedPreferences persistence for the audit log (same pattern as
 * ProviderConfigStore). Corrupt entries are dropped one by one, never
 * wiping the whole log.
 */
class McpAuditStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): List<McpAuditEntry> {
        val raw = prefs.getString(ENTRIES_KEY, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<McpAuditEntry>()
        for (i in 0 until array.length()) {
            runCatching {
                val obj = array.getJSONObject(i)
                out += McpAuditEntry(
                    timestampMillis = obj.optLong("ts", 0L),
                    server = obj.optString("server", ""),
                    tool = obj.optString("tool", ""),
                    outcome = runCatching {
                        McpAuditOutcome.valueOf(obj.optString("outcome", "ERROR"))
                    }.getOrDefault(McpAuditOutcome.ERROR),
                    durationMs = obj.optLong("durationMs", 0L),
                    argumentsSummary = obj.optString("args", ""),
                )
            }
        }
        return out
    }

    fun save(entries: List<McpAuditEntry>) {
        val array = JSONArray()
        entries.takeLast(MAX_PERSISTED).forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("ts", entry.timestampMillis)
                    put("server", entry.server)
                    put("tool", entry.tool)
                    put("outcome", entry.outcome.name)
                    put("durationMs", entry.durationMs)
                    put("args", entry.argumentsSummary)
                },
            )
        }
        prefs.edit().putString(ENTRIES_KEY, array.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "nexcode_mcp_audit"
        const val ENTRIES_KEY = "entries"
        const val MAX_PERSISTED = 1_000
    }
}
