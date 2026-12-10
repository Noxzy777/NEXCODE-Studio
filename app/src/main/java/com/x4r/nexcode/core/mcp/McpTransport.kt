// NEXCODE Studio 1.0.0 — MCP transport abstraction.
//
// The transport is the ONLY layer that knows how JSON-RPC bytes move. The
// client (McpClient) and the embedded server (server/McpHttpEndpoint) speak
// only through this interface, so the 2026-07-28 stateless format — which
// removes the initialize handshake and Mcp-Session-Id — can be adopted later
// as a new transport implementation, not a rewrite of the client/server.

package com.x4r.nexcode.core.mcp

import org.json.JSONObject

/** One side of an MCP session: send a request, receive its response. */
interface McpTransport {

    /** Sends a JSON-RPC request and returns the parsed response object. */
    suspend fun request(method: String, params: JSONObject?): JSONObject

    /** Sends a JSON-RPC notification (no id, no response expected). */
    suspend fun notify(method: String, params: JSONObject?)

    /** Best-effort session teardown (DELETE on HTTP, EOF on stdio). */
    fun close()
}

/** Transport limits, shared with the embedded server (same caps, both sides). */
object McpLimits {
    /** Connect timeout per request (same as HttpAiProvider). */
    const val CONNECT_TIMEOUT_MS = 30_000

    /** Read timeout per response (same as HttpAiProvider). */
    const val READ_TIMEOUT_MS = 120_000

    /** Total wall-clock cap for one tools/call (configurable per server, max 300 s). */
    const val DEFAULT_TOOL_CALL_TIMEOUT_MS = 120_000
    const val MAX_TOOL_CALL_TIMEOUT_MS = 300_000

    /** Largest request body accepted/sent (client and server). */
    const val MAX_REQUEST_BYTES = 1_048_576 // 1 MB

    /** Largest single response body accepted (client) / returned per tool (server). */
    const val MAX_RESPONSE_CHARS = 200_000

    /** Largest tool result handed to the model as context (McpContextAdapter). */
    const val MAX_MODEL_CONTEXT_CHARS = 8_000

    /** Longest tool description kept for display (catalog ingestion). */
    const val MAX_TOOL_DESCRIPTION_CHARS = 4_000

    /** Embedded server: max tools/call per minute per token (429 beyond). */
    const val SERVER_RATE_LIMIT_PER_MINUTE = 10
}
