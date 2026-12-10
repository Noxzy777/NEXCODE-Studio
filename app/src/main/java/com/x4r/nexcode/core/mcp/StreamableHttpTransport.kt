// NEXCODE Studio 1.0.0 — MCP Streamable HTTP transport (revision 2025-11-25).
//
// One endpoint, one POST per JSON-RPC message (spec §Transport). The server
// answers with a single JSON object (application/json) or an SSE stream
// (text/event-stream) scoped to that request. Sessions are optional:
// Mcp-Session-Id is stored in memory only and re-sent when the server issued
// one. The legacy HTTP+SSE transport (2024-11-05, GET /sse + POST /messages/)
// is deliberately NOT implemented — it is deprecated and must be refused,
// not tolerated (docs/mcp-architecture-1.0.0.md §2.1 C3).
//
// Pattern (timeouts, caps, SecretRedactor) follows HttpAiProvider; the class
// itself is NOT reused — chat completions and JSON-RPC have different
// envelopes, negotiation and error semantics.

package com.x4r.nexcode.core.mcp

import com.x4r.nexcode.core.tools.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Streamable HTTP transport over plain HttpURLConnection (no new dependency).
 *
 * @param endpointUrl the single MCP endpoint, e.g. http://127.0.0.1:8765/mcp.
 * @param authHeaders headers supplied by [McpAuth] (already resolved from the
 *   vault by the caller); never logged, never put in a URL.
 * @param connectTimeoutMs read from the server config; defaults match the
 *   architecture (§5.4): 30 s connect, 120 s read.
 */
class StreamableHttpTransport(
    private val endpointUrl: String,
    private val authHeaders: Map<String, String> = emptyMap(),
    private val connectTimeoutMs: Int = McpLimits.CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = McpLimits.READ_TIMEOUT_MS,
) : McpTransport {

    /** Session id issued by the server at `initialize`, in memory only. */
    @Volatile
    var sessionId: String? = null
        private set

    /** Protocol version negotiated at `initialize`, sent on later requests. */
    @Volatile
    var negotiatedProtocolVersion: String? = null
        internal set

    private var nextId = 1L

    override suspend fun request(method: String, params: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val id = nextId++
            val body = McpProtocol.request(id, method, params).toString()
            if (body.toByteArray(StandardCharsets.UTF_8).size > McpLimits.MAX_REQUEST_BYTES) {
                throw McpTransportException("MCP request exceeds the ${McpLimits.MAX_REQUEST_BYTES}-byte cap.")
            }
            val raw = post(body)
            val parsed = McpProtocol.parseMessage(raw)
                ?: throw McpTransportException("MCP server returned a response that is not a JSON-RPC 2.0 object.")
            McpProtocol.unwrapResponse(parsed, id)
        }

    override suspend fun notify(method: String, params: JSONObject?) {
        withContext(Dispatchers.IO) {
            val body = McpProtocol.notification(method, params).toString()
            if (body.toByteArray(StandardCharsets.UTF_8).size > McpLimits.MAX_REQUEST_BYTES) {
                throw McpTransportException("MCP notification exceeds the ${McpLimits.MAX_REQUEST_BYTES}-byte cap.")
            }
            // Notifications are answered 202 with no body; any other status
            // is surfaced so a dead session does not fail silently.
            post(body, expectResponse = false)
        }
    }

    override fun close() {
        val id = sessionId ?: return
        sessionId = null
        negotiatedProtocolVersion = null
        // Best effort, off the caller's thread: DELETE the session. A
        // failure here is not an error — the session also dies by
        // server-side timeout. (Calling this from the UI thread must never
        // do network I/O inline.)
        Thread({ runCatching { deleteSession(id) } }, "mcp-session-delete").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * One POST. Returns the response body as text: a single JSON object, or
     * the concatenated `data:` payloads of an SSE response. Returns "" for
     * 202 (notification acknowledgement).
     */
    private fun post(body: String, expectResponse: Boolean = true): String {
        val url = URL(endpointUrl)
        require(url.protocol.equals("https", ignoreCase = true) || url.protocol.equals("http", ignoreCase = true)) {
            "Unsupported MCP endpoint protocol: ${url.protocol}"
        }
        val connection = url.openConnection() as HttpURLConnection
        try {
            return postConnected(connection, body, expectResponse)
        } catch (e: McpException) {
            throw e
        } catch (e: java.io.IOException) {
            // Connect refused, DNS failure, socket timeout, broken pipe:
            // all surface as one transport error, redacted, never raw.
            throw McpTransportException("MCP request to ${redactedUrl()} failed: ${SecretRedactor.redact(e.message ?: e.javaClass.simpleName)}", e)
        } finally {
            connection.disconnect()
        }
    }

    private fun postConnected(connection: HttpURLConnection, body: String, expectResponse: Boolean): String {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json, text/event-stream")
            sessionId?.let { connection.setRequestProperty(MCP_SESSION_ID_HEADER, it) }
            negotiatedProtocolVersion?.let { connection.setRequestProperty(MCP_PROTOCOL_VERSION_HEADER, it) }
            for ((name, value) in authHeaders) connection.setRequestProperty(name, value)
            connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }

            val status = connection.responseCode
            // The server may issue (or rotate) the session id on any response.
            connection.getHeaderField(MCP_SESSION_ID_HEADER)?.takeIf { it.isNotBlank() }?.let { sessionId = it }
            when (status) {
                200 -> { /* JSON or SSE body below. */ }
                202 -> return ""
                400 -> throw McpTransportException(
                    "MCP server rejected the request (400). The session may have expired; reconnect.",
                )
                401 -> {
                    val authenticate = connection.getHeaderField("WWW-Authenticate") ?: ""
                    if ("resource_metadata" in authenticate) {
                        throw McpOAuthRequiredException(
                            "This MCP server requires OAuth 2.1 (protected resource metadata). " +
                                "OAuth is not supported in NEXCODE 1.0.0 — see the server settings.",
                        )
                    }
                    throw McpAuthException("MCP server rejected the credential (401). Check the server's token or API key.")
                }
                403 -> throw McpTransportException(
                    "MCP server refused the request (403). If it names additional scopes, " +
                        "those need OAuth 2.1, which is not supported in NEXCODE 1.0.0.",
                )
                404 -> throw McpTransportException("MCP endpoint not found (404): ${redactedUrl()}")
                405 -> throw McpTransportException("MCP endpoint does not accept POST (405): ${redactedUrl()}")
                429 -> throw McpTransportException("MCP server rate-limited this client (429). Try again later.")
                else -> throw McpTransportException(
                    "MCP server answered HTTP $status: ${SecretRedactor.redact(readErrorBody(connection))}",
                )
            }
            if (!expectResponse) return ""
            val contentType = connection.getHeaderField("Content-Type") ?: ""
            return if ("text/event-stream" in contentType) readSse(connection) else readBody(connection)
    }

    private fun deleteSession(id: String) {
        val url = URL(endpointUrl)
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "DELETE"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty(MCP_SESSION_ID_HEADER, id)
            for ((name, value) in authHeaders) connection.setRequestProperty(name, value)
            // Response code drives the disconnect; body is ignored.
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    /** SSE response scoped to one POST: concatenate `data:` lines, cap the total. */
    private fun readSse(connection: HttpURLConnection): String {
        val out = StringBuilder()
        BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val text = line ?: break
                if (text.startsWith("data:")) {
                    val payload = text.removePrefix("data:").trim()
                    if (payload == "[DONE]") break
                    if (out.isNotEmpty()) out.append('\n')
                    out.append(payload)
                }
                if (out.length > McpLimits.MAX_RESPONSE_CHARS) {
                    throw McpTransportException("MCP response exceeded the ${McpLimits.MAX_RESPONSE_CHARS}-character cap.")
                }
            }
        }
        val result = out.toString()
        if (result.isBlank()) throw McpTransportException("MCP server returned an empty SSE stream.")
        return result
    }

    private fun readBody(connection: HttpURLConnection): String {
        val bytes = connection.inputStream.use { it.readBytes() }
        if (bytes.size > McpLimits.MAX_RESPONSE_CHARS) {
            throw McpTransportException("MCP response exceeded the ${McpLimits.MAX_RESPONSE_CHARS}-character cap.")
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun readErrorBody(connection: HttpURLConnection): String {
        val stream = connection.errorStream ?: return ""
        return runCatching {
            val bytes = stream.use { it.readBytes() }
            String(bytes.take(McpLimits.MAX_RESPONSE_CHARS).toByteArray(), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    /** The endpoint URL without any userinfo (credentials never belong in URLs). */
    private fun redactedUrl(): String = SecretRedactor.redact(endpointUrl)
}
