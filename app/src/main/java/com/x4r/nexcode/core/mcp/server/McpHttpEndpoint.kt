// NEXCODE Studio 1.0.0 — embedded MCP server: HTTP endpoint.
//
// java.net.ServerSocket, zero new dependencies (architecture §6.1: no
// NanoHTTPD, no Ktor for this). Listens ONLY on 127.0.0.1 — the socket is
// bound to the loopback address explicitly, never 0.0.0.0, so there is no
// "expose on LAN" mode to misconfigure. One POST per JSON-RPC message
// (Streamable HTTP 2025-11-25); the server answers with a single JSON
// object. GET (SSE stream) is answered 405: the 2026-07-28 revision removes
// GET streams, and the MVP does not need them.
//
// Security, in order, per request:
//  1. Path must be /mcp (else 404), method POST or DELETE (else 405).
//  2. Bearer token required on EVERY request (else 401, no useful body).
//  3. Body cap 1 MB (else 413).
//  4. Valid JSON-RPC 2.0 envelope (else -32700 / -32600).
//  5. tools/call rate limit: 10/min per token (else HTTP 429 + Retry-After).
//  6. Tool failures are business errors: `isError: true`, HTTP 200 — a
//     tool failure never kills the server.

package com.x4r.nexcode.core.mcp.server

import com.x4r.nexcode.core.mcp.McpAuditEntry
import com.x4r.nexcode.core.mcp.McpAuditLog
import com.x4r.nexcode.core.mcp.McpAuditOutcome
import com.x4r.nexcode.core.mcp.McpLimits
import com.x4r.nexcode.core.mcp.McpProtocol
import com.x4r.nexcode.core.mcp.McpRpcError
import com.x4r.nexcode.core.tools.SecretRedactor
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Stateless-per-connection handler: one socket, one request, then close.
 * [auth] validates the bearer token, [handlers] runs the tools, [auditLog]
 * records every tools/call (no secrets — arguments are summarized redacted).
 */
class McpHttpEndpoint(
    private val auth: McpServerAuth,
    private val handlers: McpToolHandlers,
    private val auditLog: McpAuditLog,
) {

    @Volatile
    var sessionId: String? = null
        private set

    @Volatile
    private var initialized = false

    private val callTimestamps = ArrayDeque<Long>()

    /** Handles one accepted socket to completion, then closes it. */
    fun handle(socket: Socket) {
        socket.use {
            it.soTimeout = McpLimits.READ_TIMEOUT_MS
            try {
                val input = it.getInputStream()
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) {
                    writeResponse(it.getOutputStream(), 400, "Bad Request")
                    return
                }
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')
                val headers = readHeaders(input)
                if (headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
                    it.getOutputStream().write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
                    it.getOutputStream().flush()
                }
                val bodyBytes = readBody(input, headers)
                    ?: run {
                        writeResponse(it.getOutputStream(), 413, "Request body exceeds the 1 MB cap.")
                        return
                    }
                dispatch(it.getOutputStream(), method, path, headers, bodyBytes)
            } catch (_: Exception) {
                // A malformed connection must never take the server down.
                runCatching { writeResponse(it.getOutputStream(), 400, "Bad Request") }
            }
        }
    }

    /** Ends the current session (DELETE /mcp): forget the session id. */
    fun endSession() {
        sessionId = null
        initialized = false
    }

    private fun dispatch(
        out: OutputStream,
        method: String,
        path: String,
        headers: Map<String, String>,
        body: ByteArray,
    ) {
        if (path != McpServerPolicy.ENDPOINT_PATH) {
            writeResponse(out, 404, "Not Found")
            return
        }
        if (method != "POST" && method != "DELETE") {
            writeResponse(out, 405, "Method Not Allowed")
            return
        }
        // Auth first: every request, including DELETE and GET-shaped probes.
        val presented = headers["authorization"]?.removePrefix("Bearer ")?.trim()
        if (!auth.isValid(presented)) {
            writeResponse(out, 401, "Unauthorized", extraHeaders = mapOf("WWW-Authenticate" to "Bearer"))
            return
        }
        if (method == "DELETE") {
            endSession()
            writeResponse(out, 204, "")
            return
        }
        val raw = String(body, StandardCharsets.UTF_8)
        val message = McpProtocol.parseMessage(raw)
        if (message == null) {
            writeJson(out, McpProtocol.errorResult(null, McpRpcError.PARSE_ERROR, "Parse error: not a JSON-RPC 2.0 object."))
            return
        }
        // Session binding: a wrong session id is rejected; a missing one is
        // tolerated (lenient, documented) so hosts that do not echo the id
        // still work. The id is never persisted.
        val sessionHeader = headers["mcp-session-id"]
        if (sessionId != null && sessionHeader != null && sessionHeader != sessionId) {
            writeJson(out, McpProtocol.errorResult(message.opt("id"), McpRpcError.INVALID_REQUEST, "Unknown Mcp-Session-Id. Re-initialize."))
            return
        }
        val rpcMethod = message.optString("method", "")
        val isNotification = !message.has("id")
        if (isNotification) {
            handleNotification(rpcMethod, message.optJSONObject("params"))
            writeResponse(out, 202, "")
            return
        }
        val id = message.opt("id") ?: JSONObject.NULL
        when (rpcMethod) {
            "initialize" -> {
                val params = message.optJSONObject("params")
                val clientVersion = params?.optString("protocolVersion", "")
                if (clientVersion.isNullOrBlank()) {
                    writeJson(out, McpProtocol.errorResult(id, McpRpcError.INVALID_PARAMS, "initialize requires protocolVersion."))
                    return
                }
                sessionId = UUID.randomUUID().toString()
                val result = JSONObject().apply {
                    put("protocolVersion", com.x4r.nexcode.core.mcp.MCP_PROTOCOL_VERSION)
                    put("capabilities", JSONObject().apply { put("tools", JSONObject()) })
                    put(
                        "serverInfo",
                        JSONObject().apply {
                            put("name", com.x4r.nexcode.core.mcp.MCP_SERVER_NAME)
                            put("version", com.x4r.nexcode.core.mcp.MCP_SERVER_VERSION)
                        },
                    )
                    put("instructions", com.x4r.nexcode.core.mcp.MCP_SERVER_INSTRUCTIONS)
                }
                writeJson(out, McpProtocol.result(id, result), sessionHeader = sessionId)
            }
            "ping" -> writeJson(out, McpProtocol.result(id, JSONObject()))
            "tools/list" -> {
                if (!initialized) {
                    writeJson(out, McpProtocol.errorResult(id, McpRpcError.INVALID_REQUEST, "Server not initialized. Send initialize first."))
                    return
                }
                val tools = JSONArray()
                McpServerPolicy.TOOLS.forEach { tool ->
                    tools.put(
                        JSONObject().apply {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("inputSchema", JSONObject(tool.inputSchema))
                        },
                    )
                }
                writeJson(out, McpProtocol.result(id, JSONObject().apply { put("tools", tools) }))
            }
            "tools/call" -> {
                if (!initialized) {
                    writeJson(out, McpProtocol.errorResult(id, McpRpcError.INVALID_REQUEST, "Server not initialized. Send initialize first."))
                    return
                }
                if (rateLimited()) {
                    writeResponse(
                        out, 429, "Too Many Requests",
                        extraHeaders = mapOf("Retry-After" to "60"),
                    )
                    return
                }
                val startedAt = System.currentTimeMillis()
                val params = message.optJSONObject("params")
                val toolName = params?.optString("name", "") ?: ""
                val arguments = params?.optJSONObject("arguments") ?: JSONObject()
                val tool = McpServerPolicy.find(toolName)
                if (tool == null) {
                    val known = McpServerPolicy.NOT_EXPOSED[toolName]
                    val detail = if (known != null) " Tool \"$toolName\" is not exposed in NEXCODE 1.0.0: $known" else ""
                    auditLog.record(
                        McpAuditEntry(startedAt, "local", toolName, McpAuditOutcome.DENIED, 0L, "(unknown tool)"),
                    )
                    writeJson(out, McpProtocol.errorResult(id, McpRpcError.METHOD_NOT_FOUND, "Unknown tool: $toolName.$detail"))
                    return
                }
                try {
                    val text = handlers.call(toolName, jsonToMap(arguments))
                    val capped = if (text.length > McpLimits.MAX_RESPONSE_CHARS) {
                        text.take(McpLimits.MAX_RESPONSE_CHARS) + "\n[…truncated: result exceeded ${McpLimits.MAX_RESPONSE_CHARS} characters]"
                    } else text
                    auditLog.record(
                        McpAuditEntry(startedAt, "local", toolName, McpAuditOutcome.OK, System.currentTimeMillis() - startedAt, McpAuditLog.summarizeArguments(arguments)),
                    )
                    val result = JSONObject().apply {
                        val content = JSONArray()
                        content.put(JSONObject().apply { put("type", "text"); put("text", capped) })
                        put("content", content)
                        put("isError", false)
                    }
                    writeJson(out, McpProtocol.result(id, result))
                } catch (e: IllegalArgumentException) {
                    auditLog.record(
                        McpAuditEntry(startedAt, "local", toolName, McpAuditOutcome.ERROR, System.currentTimeMillis() - startedAt, McpAuditLog.summarizeArguments(arguments)),
                    )
                    val result = JSONObject().apply {
                        val content = JSONArray()
                        content.put(JSONObject().apply { put("type", "text"); put("text", "Error: ${e.message ?: "invalid arguments"}") })
                        put("content", content)
                        put("isError", true)
                    }
                    writeJson(out, McpProtocol.result(id, result))
                }
            }
            else -> {
                writeJson(out, McpProtocol.errorResult(id, McpRpcError.METHOD_NOT_FOUND, "Method not found: $rpcMethod"))
            }
        }
    }

    private fun handleNotification(method: String, @Suppress("UNUSED_PARAMETER") params: JSONObject?) {
        if (method == "notifications/initialized") initialized = true
        // notifications/cancelled, notifications/progress: accepted, no action in the MVP.
    }

    /** Sliding-window rate limit: max N tools/call per rolling minute. */
    @Synchronized
    private fun rateLimited(): Boolean {
        val now = System.currentTimeMillis()
        while (callTimestamps.isNotEmpty() && now - callTimestamps.first() > 60_000) callTimestamps.removeFirst()
        if (callTimestamps.size >= McpServerPolicy.rateLimitPerMinute) return true
        callTimestamps.addLast(now)
        return false
    }

    // ---- minimal HTTP/1.1 framing (byte-based: Content-Length is in bytes) ----

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
            prev = b
            if (sb.length > 16_384) return null // absurd request line: abort
        }
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
            if (headers.size > 100) break
        }
        return headers
    }

    /** Reads exactly Content-Length bytes; returns null when over the cap or malformed. */
    private fun readBody(input: InputStream, headers: Map<String, String>): ByteArray? {
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length < 0 || length > McpLimits.MAX_REQUEST_BYTES) return null
        if (length == 0) return ByteArray(0)
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(bytes, read, length - read)
            if (n == -1) return ByteArray(0) // truncated body: treat as empty
            read += n
        }
        return bytes
    }

    private fun writeResponse(out: OutputStream, status: Int, body: String, extraHeaders: Map<String, String> = emptyMap()) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) {
            200 -> "OK"
            202 -> "Accepted"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            413 -> "Content Too Large"
            429 -> "Too Many Requests"
            else -> "Status"
        }
        val head = StringBuilder()
        head.append("HTTP/1.1 $status $reason\r\n")
        head.append("Content-Type: text/plain; charset=utf-8\r\n")
        head.append("Content-Length: ${bytes.size}\r\n")
        head.append("Connection: close\r\n")
        for ((k, v) in extraHeaders) head.append("$k: ${SecretRedactor.redact(v)}\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun writeJson(out: OutputStream, json: JSONObject, sessionHeader: String? = null) {
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        val head = StringBuilder()
        head.append("HTTP/1.1 200 OK\r\n")
        head.append("Content-Type: application/json\r\n")
        head.append("Content-Length: ${bytes.size}\r\n")
        head.append("Connection: close\r\n")
        val activeSession = sessionHeader ?: sessionId
        if (activeSession != null) head.append("Mcp-Session-Id: $activeSession\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    /** JSONObject -> Map<String, Any?> (nested objects/lists preserved; NULL -> null). */
    private fun jsonToMap(obj: JSONObject): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = jsonValue(obj.opt(key))
        }
        return map
    }

    private fun jsonValue(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> jsonToMap(value)
        is JSONArray -> (0 until value.length()).map { jsonValue(value.opt(it)) }
        else -> value
    }
}
