// NEXCODE Studio 1.0.0 — MCP client session.
//
// Lifecycle (revision 2025-11-25): initialize -> notifications/initialized
// -> operate (tools/list, tools/call, ping) -> close (DELETE on HTTP).
// Before initialize completes, no normal request is sent (except ping).
// The client negotiates the protocol version and refuses servers that
// demand an unknown revision — it never guesses the wire format.
//
// Sampling / Elicitation / Roots are NOT offered: the server must not
// depend on them (architecture §1.4). Resources and Prompts are NOT claimed
// in capabilities in the MVP (tools only, §5.2).

package com.x4r.nexcode.core.mcp

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

/** Result of a successful `tools/list` page. */
data class McpToolListPage(
    val tools: List<McpToolInfo>,
    val nextCursor: String?,
)

/** A tool call that completed (including business-logic failures: isError). */
data class McpToolCallResult(
    val text: String,
    val isError: Boolean,
)

/**
 * One MCP session over one [McpTransport]. Create the transport first
 * (StreamableHttpTransport for HTTP; StdioTransport for an already-running
 * stdio child), then call [connect], then operate, then [close].
 */
class McpClient(private val transport: McpTransport) {

    /** Server protocol version negotiated at connect, or null before connect. */
    var serverProtocolVersion: String? = null
        private set

    /** Server info announced at initialize, or null before connect. */
    var serverInfo: JSONObject? = null
        private set

    /** Server instructions announced at initialize (first 512 chars are self-contained). */
    var serverInstructions: String? = null
        private set

    @Volatile
    private var connected = false

    /** Handshake: initialize + version negotiation + notifications/initialized. */
    suspend fun connect() {
        check(!connected) { "MCP client is already connected." }
        val result = transport.request("initialize", McpProtocol.initializeParams())
        serverProtocolVersion = McpProtocol.negotiateServerVersion(result)
        serverInfo = result.optJSONObject("serverInfo")
        serverInstructions = result.optString("instructions", "").ifBlank { null }
        // Record the negotiated version on the transport so later requests
        // carry the MCP-Protocol-Version header (Streamable HTTP).
        if (transport is StreamableHttpTransport) {
            transport.negotiatedProtocolVersion = serverProtocolVersion
        }
        transport.notify("notifications/initialized", null)
        connected = true
    }

    fun isConnected(): Boolean = connected

    /** `ping` — the only request allowed before the handshake completes. */
    suspend fun ping(): JSONObject {
        return transport.request("ping", null)
    }

    /**
     * `tools/list` with cursor pagination. Tool names, schemas and
     * descriptions are validated on ingestion (McpToolRegistry); server
     * annotations are ignored for risk (see McpToolClassifier).
     */
    suspend fun listTools(cursor: String? = null): McpToolListPage {
        requireConnected()
        val params = JSONObject()
        if (cursor != null) params.put("cursor", cursor)
        val result = transport.request("tools/list", params)
        val tools = McpToolRegistry.ingestTools(result.optJSONArray("tools") ?: JSONArray())
        return McpToolListPage(tools, result.optString("nextCursor", null)?.ifBlank { null })
    }

    /** Lists ALL tools, following pagination cursors (bounded: max 10 pages). */
    suspend fun listAllTools(): List<McpToolInfo> {
        val all = mutableListOf<McpToolInfo>()
        var cursor: String? = null
        repeat(10) {
            val page = listTools(cursor)
            all += page.tools
            cursor = page.nextCursor ?: return all
        }
        return all
    }

    /**
     * `tools/call`. [timeoutMs] caps the whole call (default from the server
     * config, max 300 s). No automatic retry: a call may have side effects.
     * A business-logic failure arrives as [McpToolCallResult.isError] == true,
     * NOT as an exception (spec §1.4).
     */
    suspend fun callTool(
        name: String,
        arguments: JSONObject?,
        timeoutMs: Int = McpLimits.DEFAULT_TOOL_CALL_TIMEOUT_MS,
    ): McpToolCallResult {
        requireConnected()
        val capped = timeoutMs.coerceIn(1, McpLimits.MAX_TOOL_CALL_TIMEOUT_MS)
        val params = JSONObject().apply {
            put("name", name)
            put("arguments", arguments ?: JSONObject())
        }
        val result = try {
            withTimeout(capped.toLong()) { transport.request("tools/call", params) }
        } catch (e: TimeoutCancellationException) {
            throw McpTransportException("MCP tools/call \"$name\" timed out after ${capped}ms.")
        }
        val outcome = McpProtocol.parseToolCallResult(result)
        return McpToolCallResult(outcome.text, outcome.isError)
    }

    /** Ends the session: DELETE on HTTP (best effort), EOF on stdio. */
    fun close() {
        if (!connected) {
            transport.close()
            return
        }
        connected = false
        serverProtocolVersion = null
        transport.close()
    }

    private fun requireConnected() {
        check(connected) { "MCP client is not connected. Call connect() first." }
    }
}
