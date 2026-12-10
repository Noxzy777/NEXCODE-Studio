// NEXCODE Studio 1.0.0 — fake MCP server for unit tests (test sources only).
//
// A local JDK HttpServer on 127.0.0.1 (ephemeral port). No external network,
// no real MCP server. Behaviour is toggled per test: protocol version,
// auth, OAuth 401 challenge, malformed JSON, SSE responses, latency,
// paginated tools/list, custom tools/call handling.

package com.x4r.nexcode.core.mcp

import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

class FakeMcpServer {

    /** Protocol version announced at initialize. */
    var protocolVersion: String = "2025-11-25"

    /** When true, requests without the expected bearer token get 401. */
    var requireAuth: Boolean = false
    var expectedToken: String = "fake-token"

    /** When true, the 401 carries WWW-Authenticate with resource_metadata (OAuth). */
    var oauthChallenge: Boolean = false

    /** When true, every 200 response body is malformed JSON. */
    var respondBadJson: Boolean = false

    /** When true, responses use text/event-stream with one data: line. */
    var respondSse: Boolean = false

    /** Artificial latency before each response (for timeout tests). */
    var delayMs: Long = 0

    /** When true, tools/list paginates one tool per page. */
    var paginatedTools: Boolean = false

    /** Tools returned by tools/list. */
    var tools: List<JSONObject> = listOf(
        JSONObject().apply {
            put("name", "read_file")
            put("description", "Read a file.")
            put("inputSchema", JSONObject().apply { put("type", "object") })
        },
        JSONObject().apply {
            put("name", "delete_file")
            put("description", "Delete a file.")
            put("inputSchema", JSONObject().apply { put("type", "object") })
        },
        JSONObject().apply {
            put("name", "run_command")
            put("description", "Run a shell command.")
            put("inputSchema", JSONObject().apply { put("type", "object") })
        },
    )

    /** Custom tools/call handler: (toolName, arguments) -> result object. */
    var callHandler: ((String, JSONObject?) -> JSONObject)? = null

    /** Every parsed JSON-RPC request received, in order. */
    val requests = CopyOnWriteArrayList<JSONObject>()

    /** Last request headers seen (lowercase names). */
    val lastHeaders = java.util.concurrent.ConcurrentHashMap<String, String>()

    private var server: HttpServer? = null

    val url: String get() = "http://127.0.0.1:${server?.address?.port}/mcp"

    fun start() {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/mcp") { exchange ->
            try {
                if (delayMs > 0) Thread.sleep(delayMs)
                lastHeaders.clear()
                exchange.requestHeaders.forEach { (k, v) -> lastHeaders[k.lowercase()] = v.joinToString(",") }
                if (exchange.requestMethod == "DELETE") {
                    exchange.sendResponseHeaders(204, -1)
                    return@createContext
                }
                val bodyBytes = exchange.requestBody.readBytes()
                val body = String(bodyBytes, StandardCharsets.UTF_8)
                if (requireAuth) {
                    val auth = exchange.requestHeaders.getFirst("Authorization") ?: ""
                    if (auth != "Bearer $expectedToken") {
                        if (oauthChallenge) {
                            exchange.responseHeaders.set(
                                "WWW-Authenticate",
                                "Bearer resource_metadata=\"https://example.invalid/.well-known/oauth-protected-resource\"",
                            )
                        }
                        sendText(exchange, 401, "Unauthorized")
                        return@createContext
                    }
                }
                val request = runCatching { JSONObject(body) }.getOrNull()
                if (request == null) {
                    sendJson(exchange, 200, JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", JSONObject.NULL)
                        put("error", JSONObject().apply { put("code", -32700); put("message", "Parse error") })
                    })
                    return@createContext
                }
                requests += request
                val id = request.opt("id") ?: JSONObject.NULL
                if (!request.has("id")) {
                    // Notification: 202, no body.
                    exchange.sendResponseHeaders(202, -1)
                    return@createContext
                }
                val method = request.optString("method", "")
                val result = when (method) {
                    "initialize" -> JSONObject().apply {
                        put("protocolVersion", protocolVersion)
                        put("capabilities", JSONObject().apply { put("tools", JSONObject()) })
                        put("serverInfo", JSONObject().apply { put("name", "fake-mcp"); put("version", "0.1") })
                        put("instructions", "Fake server instructions.")
                    }
                    "ping" -> JSONObject()
                    "tools/list" -> {
                        val params = request.optJSONObject("params")
                        val pageTools = JSONArray()
                        var nextCursor: String? = null
                        if (paginatedTools) {
                            // One tool per page; the cursor is the next index.
                            val index = params?.optString("cursor", null)?.toIntOrNull() ?: 0
                            if (index < tools.size) pageTools.put(tools[index])
                            if (index + 1 < tools.size) nextCursor = (index + 1).toString()
                        } else {
                            tools.forEach { pageTools.put(it) }
                        }
                        JSONObject().apply {
                            put("tools", pageTools)
                            if (nextCursor != null) put("nextCursor", nextCursor)
                        }
                    }
                    "tools/call" -> {
                        val params = request.optJSONObject("params")
                        val name = params?.optString("name", "") ?: ""
                        val args = params?.optJSONObject("arguments")
                        callHandler?.invoke(name, args) ?: JSONObject().apply {
                            val content = JSONArray()
                            content.put(JSONObject().apply { put("type", "text"); put("text", "called $name") })
                            put("content", content)
                            put("isError", false)
                        }
                    }
                    else -> null
                }
                if (result == null) {
                    sendJson(exchange, 200, JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", id)
                        put("error", JSONObject().apply { put("code", -32601); put("message", "Method not found: $method") })
                    })
                    return@createContext
                }
                val response = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", id)
                    put("result", result)
                }
                if (method == "initialize") {
                    exchange.responseHeaders.set("Mcp-Session-Id", "fake-session-1")
                }
                if (respondBadJson) {
                    sendText(exchange, 200, "this is not json {", contentType = "application/json")
                } else if (respondSse) {
                    sendText(exchange, 200, "data: ${response}\n\n", contentType = "text/event-stream")
                } else {
                    sendJson(exchange, 200, response)
                }
            } catch (e: Exception) {
                runCatching { sendText(exchange, 500, "fake server error: ${e.message}") }
            } finally {
                runCatching { exchange.close() }
            }
        }
        http.executor = null
        http.start()
        server = http
    }

    fun stop() {
        server?.stop(0)
        server = null
    }

    private fun sendJson(exchange: com.sun.net.httpserver.HttpExchange, status: Int, json: JSONObject) {
        sendText(exchange, status, json.toString(), contentType = "application/json")
    }

    private fun sendText(exchange: com.sun.net.httpserver.HttpExchange, status: Int, text: String, contentType: String = "text/plain") {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", contentType)
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}
