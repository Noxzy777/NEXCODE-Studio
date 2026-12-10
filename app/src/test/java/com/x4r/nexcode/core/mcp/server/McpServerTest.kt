// NEXCODE Studio 1.0.0 — embedded MCP server tests (loopback only).
//
// The server runs against a temporary workspace directory on the JVM host.
// Every assertion is over real HTTP to 127.0.0.1: no mocks of the endpoint.
package com.x4r.nexcode.core.mcp.server

import com.x4r.nexcode.core.mcp.McpAuditLog
import com.x4r.nexcode.core.mcp.McpAuditOutcome
import com.x4r.nexcode.core.providers.ProviderKeyVault
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class McpServerTest {

    /** In-memory vault (the real vault needs Android Keystore). */
    private class MemoryVault : ProviderKeyVault {
        private val map = mutableMapOf<String, String>()
        override fun put(keyRef: String, apiKey: String) { map[keyRef] = apiKey }
        override fun get(keyRef: String): String? = map[keyRef]
        override fun delete(keyRef: String) { map.remove(keyRef) }
        override fun has(keyRef: String): Boolean = map.containsKey(keyRef)
        override fun migrateLegacyCiphertexts() = Unit
        override fun deleteMasterKey() = map.clear()
    }

    private var workspace: File? = null
    private var server: McpServer? = null

    @After
    fun tearDown() {
        runCatching { server?.stop() }
        workspace?.deleteRecursively()
        workspace = null
        server = null
    }

    private fun makeWorkspace(): File {
        val root = Files.createTempDirectory("nexcode-mcp-test").toFile()
        File(root, "README.md").writeText("# Test\nHello world\n")
        File(root, "src").mkdir()
        File(root, "src/Main.kt").writeText("fun main() { println(\"hello\") }\n// hello again\n")
        File(root, ".env").writeText("API_KEY=sk-should-never-leak-1234567890\n")
        File(root, "notes.txt").writeText("nothing to see\n")
        workspace = root
        return root
    }

    private fun startServer(root: File = makeWorkspace()): McpServer {
        val vault = MemoryVault()
        val audit = McpAuditLog()
        val s = McpServer(root, McpServerAuth(vault), audit)
        s.start(0) // ephemeral port: no collisions between tests
        server = s
        return s
    }

    /** Raw HTTP call. Returns (status, body, headers). */
    private fun http(
        server: McpServer,
        method: String,
        body: String,
        token: String? = "__USE_SERVER_TOKEN__",
        extraHeaders: Map<String, String> = emptyMap(),
    ): Triple<Int, String, Map<String?, List<String>>> {
        val url = URL(server.localUrl())
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        if (token == "__USE_SERVER_TOKEN__") {
            connection.setRequestProperty("Authorization", "Bearer ${server.currentToken}")
        } else if (token != null) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        for ((k, v) in extraHeaders) connection.setRequestProperty(k, v)
        if (method == "POST") {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val status = connection.responseCode
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        val responseBody = stream?.readBytes()?.toString(StandardCharsets.UTF_8) ?: ""
        val headers = connection.headerFields.filterKeys { it != null }
        connection.disconnect()
        return Triple(status, responseBody, headers)
    }

    private fun rpc(id: Any, method: String, params: JSONObject? = null): String =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }.toString()

    private fun rpcNotification(method: String): String =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            put("method", method)
        }.toString()

    /** Full handshake: initialize + notifications/initialized. Returns the session id. */
    private fun handshake(server: McpServer): String {
        val (status, body, headers) = http(server, "POST", rpc(1, "initialize", JSONObject().apply {
            put("protocolVersion", "2025-11-25")
            put("capabilities", JSONObject())
            put("clientInfo", JSONObject().apply { put("name", "test"); put("version", "0") })
        }))
        assertEquals(200, status)
        val json = JSONObject(body)
        assertEquals("2025-11-25", json.getJSONObject("result").getString("protocolVersion"))
        assertEquals("nexcode-studio", json.getJSONObject("result").getJSONObject("serverInfo").getString("name"))
        val sessionId = headers.entries.firstOrNull { it.key.equals("Mcp-Session-Id", ignoreCase = true) }?.value?.firstOrNull()
        assertNotNull("server must issue Mcp-Session-Id", sessionId)
        val (notifyStatus, _, _) = http(server, "POST", rpcNotification("notifications/initialized"))
        assertEquals(202, notifyStatus)
        return sessionId!!
    }

    private fun callTool(server: McpServer, sessionId: String, name: String, args: JSONObject = JSONObject()): JSONObject {
        val (status, body, _) = http(
            server, "POST",
            rpc(2, "tools/call", JSONObject().apply { put("name", name); put("arguments", args) }),
            extraHeaders = mapOf("Mcp-Session-Id" to sessionId),
        )
        assertEquals(200, status)
        return JSONObject(body).getJSONObject("result")
    }

    private fun toolText(result: JSONObject): String {
        val content = result.getJSONArray("content")
        return (0 until content.length()).joinToString("\n") { content.getJSONObject(it).getString("text") }
    }

    @Test
    fun `server binds loopback only and serves its local URL`() {
        val s = startServer()
        assertEquals(McpServerState.RUNNING, s.state)
        assertTrue(s.localUrl().startsWith("http://127.0.0.1:"))
        assertTrue(s.port > 0)
        assertNotNull(s.currentToken)
        assertTrue(s.currentToken!!.length >= 43) // 32 bytes, base64url, no padding
    }

    @Test
    fun `requests without a token get 401, wrong token gets 401`() {
        val s = startServer()
        val (noTokenStatus, _, _) = http(s, "POST", rpc(1, "initialize"), token = null)
        assertEquals(401, noTokenStatus)
        val (wrongStatus, _, _) = http(s, "POST", rpc(1, "initialize"), token = "wrong-token")
        assertEquals(401, wrongStatus)
    }

    @Test
    fun `tools-list requires initialize first`() {
        val s = startServer()
        val (status, body, _) = http(s, "POST", rpc(1, "tools/list"))
        assertEquals(200, status)
        val json = JSONObject(body)
        assertEquals(-32600, json.getJSONObject("error").getInt("code"))
    }

    @Test
    fun `tools-list exposes exactly the MVP tools`() {
        val s = startServer()
        val session = handshake(s)
        val (status, body, _) = http(
            s, "POST", rpc(2, "tools/list"),
            extraHeaders = mapOf("Mcp-Session-Id" to session),
        )
        assertEquals(200, status)
        val tools = JSONObject(body).getJSONObject("result").getJSONArray("tools")
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }
        assertEquals(listOf("list_files", "read_file", "search_text", "repo_map", "propose_diff"), names)
    }

    @Test
    fun `list_files and read_file work inside the workspace`() {
        val s = startServer()
        val session = handshake(s)
        val list = callTool(s, session, "list_files", JSONObject())
        assertFalse(list.getBoolean("isError"))
        val text = toolText(list)
        assertTrue(text.contains("README.md"))
        assertTrue(text.contains("src/"))
        assertFalse(text.contains(".env")) // sensitive files are never listed
        val read = callTool(s, session, "read_file", JSONObject().apply { put("path", "README.md") })
        assertFalse(read.getBoolean("isError"))
        assertTrue(toolText(read).contains("Hello world"))
    }

    @Test
    fun `read_file refuses sensitive files and traversal`() {
        val s = startServer()
        val session = handshake(s)
        val sensitive = callTool(s, session, "read_file", JSONObject().apply { put("path", ".env") })
        assertTrue(sensitive.getBoolean("isError"))
        assertTrue(toolText(sensitive).contains("sensitive"))
        val traversal = callTool(s, session, "read_file", JSONObject().apply { put("path", "../outside.txt") })
        assertTrue(traversal.getBoolean("isError"))
    }

    @Test
    fun `search_text finds matches and repo_map lists the workspace`() {
        val s = startServer()
        val session = handshake(s)
        val search = callTool(s, session, "search_text", JSONObject().apply { put("query", "hello") })
        assertFalse(search.getBoolean("isError"))
        assertTrue(toolText(search).contains("README.md"))
        assertTrue(toolText(search).contains("src/Main.kt"))
        val map = callTool(s, session, "repo_map", JSONObject())
        assertFalse(map.getBoolean("isError"))
        assertTrue(toolText(map).contains("README.md"))
    }

    @Test
    fun `propose_diff validates but never applies`() {
        val root = makeWorkspace()
        val s = startServer(root)
        val session = handshake(s)
        val patch = "--- a/notes.txt\n+++ b/notes.txt\n@@ -1 +1 @@\n-nothing to see\n+everything changed\n"
        val result = callTool(s, session, "propose_diff", JSONObject().apply { put("patch", patch) })
        assertFalse(result.getBoolean("isError"))
        assertTrue(toolText(result).contains("NOT applied"))
        assertTrue(toolText(result).contains("notes.txt"))
        // The file on disk is untouched.
        assertEquals("nothing to see\n", File(root, "notes.txt").readText())
        // A malformed patch is a business error, not a crash.
        val bad = callTool(s, session, "propose_diff", JSONObject().apply { put("patch", "not a diff") })
        assertTrue(bad.getBoolean("isError"))
    }

    @Test
    fun `phase 2C tools are unknown, not silently stubbed`() {
        val s = startServer()
        val session = handshake(s)
        for (name in listOf("apply_patch", "run_tests", "build_debug", "terminal_exec")) {
            val (status, body, _) = http(
                s, "POST",
                rpc(3, "tools/call", JSONObject().apply { put("name", name); put("arguments", JSONObject()) }),
                extraHeaders = mapOf("Mcp-Session-Id" to session),
            )
            assertEquals(200, status)
            val json = JSONObject(body)
            assertEquals(-32601, json.getJSONObject("error").getInt("code"))
        }
    }

    @Test
    fun `wrong session id is rejected, missing session id is tolerated`() {
        val s = startServer()
        val session = handshake(s)
        val (badStatus, badBody, _) = http(
            s, "POST", rpc(2, "tools/list"),
            extraHeaders = mapOf("Mcp-Session-Id" to "not-the-session"),
        )
        assertEquals(200, badStatus)
        assertEquals(-32600, JSONObject(badBody).getJSONObject("error").getInt("code"))
        val (okStatus, _, _) = http(s, "POST", rpc(2, "tools/list"))
        assertEquals(200, okStatus)
    }

    @Test
    fun `DELETE ends the session`() {
        val s = startServer()
        val session = handshake(s)
        val (status, _, _) = http(
            s, "DELETE", "",
            extraHeaders = mapOf("Mcp-Session-Id" to session),
        )
        assertEquals(204, status)
    }

    @Test
    fun `paths outside mcp are 404 and GET is 405`() {
        val s = startServer()
        val url = URL("http://127.0.0.1:${s.port}/other")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("Authorization", "Bearer ${s.currentToken}")
        assertEquals(404, conn.responseCode)
        conn.disconnect()
        val (status, _, _) = http(s, "GET", "")
        assertEquals(405, status)
    }

    @Test
    fun `request body over 1 MB is refused with 413`() {
        val s = startServer()
        val big = "x".repeat(1_048_577)
        val (status, _, _) = http(s, "POST", big)
        assertEquals(413, status)
    }

    @Test
    fun `rate limit - the 11th tools-call in a minute is 429`() {
        val s = startServer()
        val session = handshake(s)
        var lastStatus = 200
        repeat(11) {
            val (status, _, _) = http(
                s, "POST",
                rpc(2, "tools/call", JSONObject().apply { put("name", "list_files"); put("arguments", JSONObject()) }),
                extraHeaders = mapOf("Mcp-Session-Id" to session),
            )
            lastStatus = status
        }
        assertEquals(429, lastStatus)
    }

    @Test
    fun `stop revokes the token and closes the socket`() {
        val s = startServer()
        val token = s.currentToken!!
        s.stop()
        assertEquals(McpServerState.STOPPED, s.state)
        assertEquals(null, s.currentToken)
        // The socket is closed: a new connection is refused.
        val url = URL("http://127.0.0.1:${s.port}/mcp")
        try {
            (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 2_000
                readTimeout = 2_000
                responseCode
            }
            org.junit.Assert.fail("expected connection failure after stop")
        } catch (e: java.io.IOException) {
            // Expected: connection refused.
        }
        assertNotEquals(token, s.currentToken)
    }

    @Test
    fun `auth token is generated per start and revoked immediately`() {
        val vault = MemoryVault()
        val auth = McpServerAuth(vault)
        assertFalse(auth.isValid("anything"))
        val token = auth.generateToken()
        assertTrue(auth.isValid(token))
        assertFalse(auth.isValid("wrong"))
        assertFalse(auth.isValid(null))
        assertEquals(token, vault.get(McpServerAuth.TOKEN_KEY_REF))
        auth.revoke()
        assertFalse(auth.isValid(token))
        assertEquals(null, vault.get(McpServerAuth.TOKEN_KEY_REF))
    }

    @Test
    fun `audit log records calls without secrets`() {
        val root = makeWorkspace()
        val vault = MemoryVault()
        val audit = McpAuditLog()
        val s = McpServer(root, McpServerAuth(vault), audit)
        s.start(0)
        server = s
        val session = handshake(s)
        // A propose_diff whose patch embeds a canary secret.
        val canary = "sk-canary1234567890"
        val patch = "--- a/notes.txt\n+++ b/notes.txt\n@@ -1 +1 @@\n-nothing to see\n+key = $canary\n"
        callTool(s, session, "propose_diff", JSONObject().apply { put("patch", patch) })
        callTool(s, session, "read_file", JSONObject().apply { put("path", "README.md") })
        val entries = audit.snapshot()
        assertEquals(2, entries.size)
        assertTrue(entries.all { it.outcome == McpAuditOutcome.OK })
        assertFalse(entries.any { it.argumentsSummary.contains(canary) })
        assertTrue(entries.any { it.tool == "propose_diff" })
        s.stop()
    }

    @Test
    fun `port collision is a clear error, never a silent fallback`() {
        val first = startServer()
        val vault = MemoryVault()
        val secondRoot = Files.createTempDirectory("nexcode-mcp-test-2").toFile()
        val second = McpServer(secondRoot, McpServerAuth(vault), McpAuditLog())
        try {
            second.start(first.port)
            org.junit.Assert.fail("expected IllegalStateException on port collision")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains(first.port.toString()))
        } finally {
            secondRoot.deleteRecursively()
        }
        assertEquals(McpServerState.ERROR, second.state)
        assertEquals(null, second.currentToken)
    }

    @Test
    fun `server refuses to start without a workspace`() {
        val s = McpServer(null, McpServerAuth(MemoryVault()), McpAuditLog())
        try {
            s.start(0)
            org.junit.Assert.fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("No workspace"))
        }
    }
}
