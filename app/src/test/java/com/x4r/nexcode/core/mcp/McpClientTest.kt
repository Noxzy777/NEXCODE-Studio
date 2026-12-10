// NEXCODE Studio 1.0.0 — MCP client session tests (fake local server).
package com.x4r.nexcode.core.mcp

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class McpClientTest {

    private val fake = FakeMcpServer()

    @After
    fun tearDown() {
        fake.stop()
    }

    private fun client(): McpClient {
        fake.start()
        return McpClient(StreamableHttpTransport(fake.url))
    }

    @Test
    fun `connect negotiates 2025-11-25 and sends initialized`() = runBlocking {
        val c = client()
        c.connect()
        assertTrue(c.isConnected())
        assertEquals("2025-11-25", c.serverProtocolVersion)
        assertEquals("fake-mcp", c.serverInfo?.optString("name"))
        assertEquals("Fake server instructions.", c.serverInstructions)
        // initialize + notifications/initialized both reached the server.
        val methods = fake.requests.map { it.optString("method") }
        assertTrue(methods.contains("initialize"))
        assertEquals("notifications/initialized", methods.last())
        c.close()
    }

    @Test
    fun `tools-list returns the catalog with NEXCODE-side classification`() = runBlocking {
        val c = client()
        c.connect()
        val page = c.listTools()
        assertEquals(3, page.tools.size)
        assertEquals(McpToolRisk.READ, page.tools.first { it.name == "read_file" }.risk)
        assertEquals(McpToolRisk.WRITE, page.tools.first { it.name == "delete_file" }.risk)
        assertEquals(McpToolRisk.EXEC, page.tools.first { it.name == "run_command" }.risk)
        c.close()
    }

    @Test
    fun `listAllTools follows pagination cursors`() = runBlocking {
        fake.paginatedTools = true
        val c = client()
        c.connect()
        val all = c.listAllTools()
        assertEquals(3, all.size)
        assertEquals(listOf("read_file", "delete_file", "run_command"), all.map { it.name })
        c.close()
    }

    @Test
    fun `tools-call returns text and isError false on success`() = runBlocking {
        val c = client()
        c.connect()
        val result = c.callTool("read_file", JSONObject().apply { put("path", "a.txt") })
        assertFalse(result.isError)
        assertEquals("called read_file", result.text)
        c.close()
    }

    @Test
    fun `tools-call business failure arrives as isError, not an exception`() = runBlocking {
        fake.callHandler = { _, _ ->
            JSONObject().apply {
                val content = org.json.JSONArray()
                content.put(JSONObject().apply { put("type", "text"); put("text", "file not found") })
                put("content", content)
                put("isError", true)
            }
        }
        val c = client()
        c.connect()
        val result = c.callTool("read_file", JSONObject())
        assertTrue(result.isError)
        assertEquals("file not found", result.text)
        c.close()
    }

    @Test
    fun `server demanding an unknown protocol revision is refused`() = runBlocking {
        fake.protocolVersion = "2026-07-28"
        val c = client()
        try {
            c.connect()
            fail("expected McpUnsupportedVersionException")
        } catch (e: McpUnsupportedVersionException) {
            assertTrue(e.message!!.contains("2026-07-28"))
        }
        assertFalse(c.isConnected())
        assertNull(c.serverProtocolVersion)
    }

    @Test
    fun `operate before connect is refused`() = runBlocking {
        fake.start()
        val c = McpClient(StreamableHttpTransport(fake.url))
        try {
            c.listTools()
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("not connected"))
        }
    }

    @Test
    fun `ping works and close ends the session`() = runBlocking {
        val c = client()
        c.connect()
        val pong = c.ping()
        assertEquals(0, pong.length())
        c.close()
        assertFalse(c.isConnected())
    }

    @Test
    fun `callTool timeout is a transport error, not a silent hang`() = runBlocking {
        fake.delayMs = 3_000
        val c = client()
        c.connect()
        try {
            c.callTool("read_file", JSONObject(), timeoutMs = 500)
            fail("expected McpTransportException")
        } catch (e: McpTransportException) {
            assertTrue(e.message!!.contains("timed out"))
        }
        c.close()
    }
}
