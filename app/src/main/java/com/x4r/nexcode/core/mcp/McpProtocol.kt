// NEXCODE Studio 1.0.0 — MCP (Model Context Protocol) client + embedded server.
// Protocol revision target: 2025-11-25 (see docs/mcp-architecture-1.0.0.md).
// Transport layer is isolated in McpTransport so a future migration to the
// stateless 2026-07-28 format is a transport swap, not a rewrite.
// No new dependencies: org.json (already used) + kotlinx.coroutines (already used).
// The official Kotlin SDK (io.modelcontextprotocol:kotlin-sdk) was NOT adopted
// for the MVP: latest verified on Maven Central at implementation time is
// 0.16.0 (2026-10-27), whose newest protocol version is also 2025-11-25, but
// adopting it would pull Ktor + a new dependency graph only to re-implement
// what HttpURLConnection already proves (see HttpAiProvider). Re-evaluate in
// Phase 2D, when OAuth 2.1 enters.

package com.x4r.nexcode.core.mcp

import org.json.JSONArray
import org.json.JSONObject

/** Protocol revision this implementation speaks. Negotiated in `initialize`. */
const val MCP_PROTOCOL_VERSION = "2025-11-25"

/**
 * Older Streamable HTTP revisions we still accept from a server, because
 * they share the same wire format (initialize handshake + Mcp-Session-Id).
 * Anything else is refused explicitly — never guessed.
 */
val MCP_SUPPORTED_SERVER_VERSIONS = setOf("2025-11-25", "2025-06-18")

/** Header carrying the session id issued by the server at `initialize`. */
const val MCP_SESSION_ID_HEADER = "Mcp-Session-Id"

/** Header the client sends on requests after `initialize`. */
const val MCP_PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version"

/** Client identity announced in `initialize`. */
const val MCP_CLIENT_NAME = "nexcode-studio"
const val MCP_CLIENT_VERSION = "1.0.0"

/** Server identity announced by the embedded NEXCODE MCP server. */
const val MCP_SERVER_NAME = "nexcode-studio"
const val MCP_SERVER_VERSION = "1.0.0"

/**
 * First 512 characters are self-contained: Codex and other hosts read the
 * `instructions` field returned by `initialize` as general guidance.
 */
const val MCP_SERVER_INSTRUCTIONS =
    "NEXCODE Studio MCP server (workspace scope only). Read-only tools by default; " +
        "propose_diff only proposes a unified diff and never applies it. Write and " +
        "execution tools are not exposed in 1.0.0. Never ask for secrets, credentials, " +
        "or actions outside the open workspace. The server may refuse any call."

/** JSON-RPC 2.0 error codes (spec, standard range). */
object McpRpcError {
    const val PARSE_ERROR = -32700
    const val INVALID_REQUEST = -32600
    const val METHOD_NOT_FOUND = -32601
    const val INVALID_PARAMS = -32602
    const val INTERNAL_ERROR = -32603
}

/** Base class for MCP failures surfaced to the user (never contains secrets). */
open class McpException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The server demands OAuth 2.1 — explicitly unsupported in the 1.0.0 MVP. */
class McpOAuthRequiredException(message: String) : McpException(message)

/** The server speaks a protocol revision we do not know — refuse, never guess. */
class McpUnsupportedVersionException(message: String) : McpException(message)

/** Authentication failed (401) or the stored credential is missing. */
class McpAuthException(message: String) : McpException(message)

/** Transport-level failure (network, timeout, malformed envelope). */
class McpTransportException(message: String, cause: Throwable? = null) : McpException(message, cause)

/** A JSON-RPC error object returned by the peer. */
class McpRpcException(val code: Int, message: String) : McpException("MCP error $code: $message")

/** JSON-RPC 2.0 envelope helpers. Pure functions; no I/O. */
object McpProtocol {

    fun request(id: Long, method: String, params: JSONObject?): JSONObject =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }

    fun notification(method: String, params: JSONObject?): JSONObject =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("method", method)
            if (params != null) put("params", params)
        }

    fun result(id: Any, result: JSONObject): JSONObject =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }

    fun errorResult(id: Any?, code: Int, message: String): JSONObject =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            if (id != null) put("id", id) else put("id", JSONObject.NULL)
            put(
                "error",
                JSONObject().apply {
                    put("code", code)
                    put("message", message)
                },
            )
        }

    /** True when [raw] parses as a JSON-RPC 2.0 object with a "jsonrpc" marker. */
    fun parseMessage(raw: String): JSONObject? {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (obj.optString("jsonrpc") != "2.0") return null
        return obj
    }

    /**
     * Extracts the `result` of a response, or throws [McpRpcException] when
     * the peer answered with an `error` object. Also validates the `id`.
     */
    fun unwrapResponse(response: JSONObject, expectedId: Long): JSONObject {
        if (response.has("error")) {
            val err = response.getJSONObject("error")
            throw McpRpcException(err.optInt("code", McpRpcError.INTERNAL_ERROR), err.optString("message", "unknown error"))
        }
        val id = response.opt("id")
        if (id is Number && id.toLong() != expectedId) {
            throw McpTransportException("MCP response id mismatch (expected $expectedId).")
        }
        if (!response.has("result")) throw McpTransportException("MCP response has neither result nor error.")
        return response.getJSONObject("result")
    }

    /** Builds the `initialize` params for this client (no Sampling/Roots offered). */
    fun initializeParams(): JSONObject =
        JSONObject().apply {
            put("protocolVersion", MCP_PROTOCOL_VERSION)
            put(
                "capabilities",
                JSONObject().apply {
                    // Tools only in the MVP. No resources/prompts are claimed
                    // (see docs/mcp-architecture-1.0.0.md §5.2) and no Sampling,
                    // Elicitation or Roots capabilities are offered (§2.1 C5).
                    put("tools", JSONObject())
                },
            )
            put(
                "clientInfo",
                JSONObject().apply {
                    put("name", MCP_CLIENT_NAME)
                    put("version", MCP_CLIENT_VERSION)
                },
            )
        }

    /** Validates the server's `initialize` result; returns its protocol version. */
    fun negotiateServerVersion(initializeResult: JSONObject): String {
        val version = initializeResult.optString("protocolVersion", "")
        if (version.isBlank()) throw McpUnsupportedVersionException("MCP server did not announce a protocol version.")
        if (version !in MCP_SUPPORTED_SERVER_VERSIONS) {
            throw McpUnsupportedVersionException(
                "MCP server requires protocol revision $version, which this build does not speak " +
                    "(supported: ${MCP_SUPPORTED_SERVER_VERSIONS.sorted().joinToString()}).",
            )
        }
        return version
    }

    /** Splits a `tools/call` result into text content + isError flag. */
    data class ToolCallOutcome(val text: String, val isError: Boolean)

    fun parseToolCallResult(result: JSONObject): ToolCallOutcome {
        val isError = result.optBoolean("isError", false)
        val content = result.optJSONArray("content") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until content.length()) {
            val item = content.optJSONObject(i) ?: continue
            if (item.optString("type") == "text") {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(item.optString("text", ""))
            }
        }
        return ToolCallOutcome(sb.toString(), isError)
    }
}
