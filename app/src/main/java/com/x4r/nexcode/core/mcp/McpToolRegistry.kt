// NEXCODE Studio 1.0.0 — MCP tool catalog: ingestion validation + cache.
//
// A server's catalog is untrusted data. Ingestion enforces:
//  - tool name matches ^[A-Za-z0-9_-]{1,128}$ (anything else is dropped);
//  - inputSchema, when present, is a JSON object (type "object" when the
//    server declares one); a missing/invalid schema becomes an empty object
//    schema — the tool is never called with unvalidated arguments;
//  - descriptions longer than 4 000 chars are truncated for display;
//  - annotations (readOnlyHint etc.) are NOT carried into the risk
//    classification — McpToolClassifier decides from the name alone.

package com.x4r.nexcode.core.mcp

import org.json.JSONArray
import org.json.JSONObject

/** Cache of one server's tool catalog, invalidated by list_changed. */
class McpToolRegistry {

    private val toolsByName = LinkedHashMap<String, McpToolInfo>()

    /** Epoch millis of the last successful `tools/list` refresh. */
    var updatedAtMillis: Long = 0L
        private set

    fun refresh(tools: List<McpToolInfo>) {
        toolsByName.clear()
        for (tool in tools) toolsByName[tool.name] = tool
        updatedAtMillis = System.currentTimeMillis()
    }

    /** `notifications/tools/list_changed` arrived: drop the catalog. */
    fun invalidate() {
        toolsByName.clear()
        updatedAtMillis = 0L
    }

    fun get(name: String): McpToolInfo? = toolsByName[name]

    fun all(): List<McpToolInfo> = toolsByName.values.toList()

    fun size(): Int = toolsByName.size

    companion object {
        private val TOOL_NAME_REGEX = Regex("^[A-Za-z0-9_-]{1,128}$")

        /**
         * Validates one `tools/list` page. Invalid entries are dropped
         * (never passed to the invoker); the caller is told how many were
         * dropped via the returned list size vs. the raw array size.
         */
        fun ingestTools(rawTools: JSONArray): List<McpToolInfo> {
            val out = mutableListOf<McpToolInfo>()
            for (i in 0 until rawTools.length()) {
                val obj = rawTools.optJSONObject(i) ?: continue
                val name = obj.optString("name", "")
                if (!TOOL_NAME_REGEX.matches(name)) continue
                val schema = obj.optJSONObject("inputSchema")
                // A non-object inputSchema is invalid; an absent one is
                // treated as "no declared arguments" (empty object schema).
                if (obj.has("inputSchema") && schema == null) continue
                if (schema != null && schema.has("type") && schema.optString("type") != "object") continue
                val description = obj.optString("description", "").let {
                    if (it.length > McpLimits.MAX_TOOL_DESCRIPTION_CHARS) {
                        it.take(McpLimits.MAX_TOOL_DESCRIPTION_CHARS) + "… [truncated]"
                    } else it
                }
                val schemaText = schema?.toString() ?: "{}"
                out += McpToolInfo(
                    name = name,
                    description = description,
                    inputSchema = schemaText,
                    risk = McpToolClassifier.classify(name),
                )
            }
            return out
        }

        /** Internal qualified name: server + tool (collisions are shown, not merged). */
        fun qualifiedName(serverId: String, toolName: String): String = "$serverId:$toolName"
    }
}
