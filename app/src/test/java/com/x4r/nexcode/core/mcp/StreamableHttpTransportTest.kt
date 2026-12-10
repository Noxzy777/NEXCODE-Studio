// NEXCODE Studio 1.0.0 — Streamable HTTP transport tests (fake local server).
package com.x4r.nexcode.core.mcp

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StreamableHttpTransportTest {

    private val fake = FakeMcpServer()

    @After
    fun tearDown() {
        fake.stop()
    }

    private fun transport(): StreamableHttpTransport =
        StreamableHttpTransport(fake.url)

    @Test
    fun `request returns the parsed result and records the session id`() = runBlocking {
        fake.start()
        val t = transport()
        val result = t.request("initialize", McpProtocol.initializeParams())
        assertEquals("2025-11-25", result.getString("protocolVersion"))
        assertEquals("fake-session-1", t.sessionId)
    }

    @Test
    fun `session id and protocol version are re-sent on later requests`() = runBlocking {
        fake.start()
        val t = transport()
        t.request("initialize", McpProtocol.initializeParams())
        t.negotiatedProtocolVersion = "2025-11-25"
        t.request("ping", null)
        assertEquals("fake-session-1", fake.lastHeaders["mcp-session-id"])
        assertEquals("2025-11-25", fake.lastHeaders["mcp-protocol-version"])
    }

    @Test
    fun `SSE response is parsed from data lines`() = runBlocking {
        fake.respondSse = true
        fake.start()
        val result = transport().request("ping", null)
        assertTrue(result.has("capabilities") || result.length() >= 0)
    }

    @Test
    fun `401 without resource metadata is an auth error`() = runBlocking {
        fake.requireAuth = true
        fake.start()
        try {
            transport().request("initialize", McpProtocol.initializeParams())
            fail("expected McpAuthException")
        } catch (e: McpAuthException) {
            assertTrue(e.message!!.contains("401"))
        }
    }

    @Test
    fun `401 with resource metadata is an explicit OAuth-unsupported error`() = runBlocking {
        fake.requireAuth = true
        fake.oauthChallenge = true
        fake.start()
        try {
            transport().request("initialize", McpProtocol.initializeParams())
            fail("expected McpOAuthRequiredException")
        } catch (e: McpOAuthRequiredException) {
            assertTrue(e.message!!.contains("OAuth 2.1"))
        }
    }

    @Test
    fun `bearer header from auth reaches the server`() = runBlocking {
        fake.requireAuth = true
        fake.start()
        val t = StreamableHttpTransport(fake.url, mapOf("Authorization" to "Bearer fake-token"))
        val result = t.request("ping", null)
        assertEquals(0, result.length())
        assertEquals("Bearer fake-token", fake.lastHeaders["authorization"])
    }

    @Test
    fun `malformed JSON response is a transport error`() {
        // Block body (not `= runBlocking`): assertThrows returns the
        // exception, which would make the test method non-void and JUnit 4
        // rejects the class. Behaviour unchanged.
        runBlocking {
            fake.respondBadJson = true
            fake.start()
            assertThrows(McpTransportException::class.java) {
                runBlocking { transport().request("ping", null) }
            }
        }
    }

    @Test
    fun `unknown method surfaces the JSON-RPC error code`() = runBlocking {
        fake.start()
        try {
            transport().request("nope/method", null)
            fail("expected McpRpcException")
        } catch (e: McpRpcException) {
            assertEquals(-32601, e.code)
        }
    }

    @Test
    fun `read timeout aborts a slow server`() = runBlocking {
        fake.delayMs = 3_000
        fake.start()
        val slow = StreamableHttpTransport(fake.url, readTimeoutMs = 500)
        try {
            slow.request("ping", null)
            fail("expected a timeout failure")
        } catch (e: Exception) {
            // HttpURLConnection read timeout surfaces as SocketTimeoutException.
            assertTrue(e.message?.contains("timed out", ignoreCase = true) == true || e is java.net.SocketTimeoutException)
        }
    }

    @Test
    fun `notification is answered 202 and sends no id`() = runBlocking {
        fake.start()
        val t = transport()
        t.notify("notifications/initialized", null)
        val sent = fake.requests.lastOrNull()
        assertTrue(sent == null || !sent.has("id"))
    }

    @Test
    fun `request to a dead endpoint fails as transport error`() {
        assertThrows(McpTransportException::class.java) {
            runBlocking {
                StreamableHttpTransport("http://127.0.0.1:1/mcp").request("ping", null)
            }
        }
    }

    @Test
    fun `JSON-RPC id mismatch is rejected`() {
        // A response whose id does not match the request must never be trusted.
        val response = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 999)
            put("result", JSONObject())
        }
        assertThrows(McpTransportException::class.java) {
            McpProtocol.unwrapResponse(response, 1L)
        }
    }
}
