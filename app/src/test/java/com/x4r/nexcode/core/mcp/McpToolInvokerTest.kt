// NEXCODE Studio 1.0.0 — invocation gate tests.
// READ runs free; WRITE/EXEC need confirmation; SENSITIVE is blocked by
// default; nothing is retried; every decision is audited without secrets.
package com.x4r.nexcode.core.mcp

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolInvokerTest {

    private fun config(
        risk: McpToolRisk,
        disabled: Boolean = false,
        alwaysAllow: Boolean = false,
        sensitiveUnlocked: Boolean = false,
        transport: McpTransportKind = McpTransportKind.STREAMABLE_HTTP,
    ): McpServerConfig {
        val name = when (risk) {
            McpToolRisk.READ -> "read_file"
            McpToolRisk.WRITE -> "delete_file"
            McpToolRisk.EXEC -> "run_tests"
            McpToolRisk.SENSITIVE -> "read_secret"
        }
        return McpServerConfig(
            name = "fake",
            transport = transport,
            url = "http://127.0.0.1:9/mcp",
            disabledTools = if (disabled) setOf(name) else emptySet(),
            alwaysAllowTools = if (alwaysAllow) setOf(name) else emptySet(),
            sensitiveUnlocked = sensitiveUnlocked,
        )
    }

    private fun tool(name: String, risk: McpToolRisk) = McpToolInfo(name, "", "{}", risk)

    /** Canned transport that answers initialize correctly and counts tools/call. */
    private class ConnectedCannedTransport : McpTransport {
        var calls = 0
        override suspend fun request(method: String, params: JSONObject?): JSONObject {
            return when (method) {
                "initialize" -> JSONObject().apply {
                    put("protocolVersion", "2025-11-25")
                    put("capabilities", JSONObject())
                    put("serverInfo", JSONObject().apply { put("name", "fake"); put("version", "0") })
                }
                "tools/call" -> {
                    calls++
                    JSONObject().apply {
                        val content = org.json.JSONArray()
                        content.put(JSONObject().apply { put("type", "text"); put("text", "ok") })
                        put("content", content)
                        put("isError", false)
                    }
                }
                else -> JSONObject()
            }
        }

        override suspend fun notify(method: String, params: JSONObject?) = Unit
        override fun close() = Unit
    }

    private fun connected(): Pair<McpClient, ConnectedCannedTransport> {
        val transport = ConnectedCannedTransport()
        val client = McpClient(transport)
        runBlocking { client.connect() }
        return client to transport
    }

    @Test
    fun `READ runs without confirmation`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        var confirmations = 0
        val result = invoker.invoke(config(McpToolRisk.READ), tool("read_file", McpToolRisk.READ), JSONObject(), client) {
            confirmations++
            true
        }
        assertTrue(result is McpInvokeResult.Called)
        assertEquals(0, confirmations)
        assertEquals(1, transport.calls)
    }

    @Test
    fun `WRITE without confirmation is denied and never reaches the server`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        val result = invoker.invoke(config(McpToolRisk.WRITE), tool("delete_file", McpToolRisk.WRITE), JSONObject(), client) { false }
        assertTrue(result is McpInvokeResult.Denied)
        assertEquals("User declined the confirmation.", (result as McpInvokeResult.Denied).denial.reason)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `WRITE with confirmation runs once, no retry`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        val result = invoker.invoke(config(McpToolRisk.WRITE), tool("delete_file", McpToolRisk.WRITE), JSONObject(), client) { true }
        assertTrue(result is McpInvokeResult.Called)
        assertEquals(1, transport.calls)
    }

    @Test
    fun `WRITE marked always-allow skips the dialog`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        var confirmations = 0
        val result = invoker.invoke(
            config(McpToolRisk.WRITE, alwaysAllow = true),
            tool("delete_file", McpToolRisk.WRITE), JSONObject(), client,
        ) {
            confirmations++
            true
        }
        assertTrue(result is McpInvokeResult.Called)
        assertEquals(0, confirmations)
        assertEquals(1, transport.calls)
    }

    @Test
    fun `EXEC always needs confirmation even when marked always-allow`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        var confirmations = 0
        val result = invoker.invoke(
            config(McpToolRisk.EXEC, alwaysAllow = true),
            tool("run_tests", McpToolRisk.EXEC), JSONObject(), client,
        ) {
            confirmations++
            false
        }
        assertTrue(result is McpInvokeResult.Denied)
        assertEquals(1, confirmations)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `SENSITIVE is blocked by default even with confirmation`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        var confirmations = 0
        val result = invoker.invoke(
            config(McpToolRisk.SENSITIVE),
            tool("read_secret", McpToolRisk.SENSITIVE), JSONObject(), client,
        ) {
            confirmations++
            true
        }
        assertTrue(result is McpInvokeResult.Denied)
        assertEquals(0, confirmations)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `SENSITIVE unlocked still needs per-call confirmation`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        var confirmations = 0
        val result = invoker.invoke(
            config(McpToolRisk.SENSITIVE, sensitiveUnlocked = true),
            tool("read_secret", McpToolRisk.SENSITIVE), JSONObject(), client,
        ) {
            confirmations++
            true
        }
        assertTrue(result is McpInvokeResult.Called)
        assertEquals(1, confirmations)
        assertEquals(1, transport.calls)
    }

    @Test
    fun `disabled tool is denied before any confirmation`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        var confirmations = 0
        val result = invoker.invoke(
            config(McpToolRisk.WRITE, disabled = true),
            tool("delete_file", McpToolRisk.WRITE), JSONObject(), client,
        ) {
            confirmations++
            true
        }
        assertTrue(result is McpInvokeResult.Denied)
        assertEquals(0, confirmations)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `stdio server config is denied, never launched`() = runBlocking {
        val (client, transport) = connected()
        val invoker = McpToolInvoker()
        val result = invoker.invoke(
            config(McpToolRisk.READ, transport = McpTransportKind.STDIO),
            tool("read_file", McpToolRisk.READ), JSONObject(), client,
        ) { true }
        assertTrue(result is McpInvokeResult.Denied)
        assertTrue((result as McpInvokeResult.Denied).denial is McpInvokeDenial.StdioUnsupported)
        assertEquals(0, transport.calls)
    }

    @Test
    fun `audit log records decisions with redacted argument summaries`() = runBlocking {
        val (client, _) = connected()
        val audit = McpAuditLog()
        val invoker = McpToolInvoker(audit)
        val canary = "sk-canary1234567890"
        val args = JSONObject().apply {
            put("path", "a.txt")
            put("api_key", canary)
        }
        invoker.invoke(config(McpToolRisk.READ), tool("read_file", McpToolRisk.READ), args, client) { true }
        invoker.invoke(config(McpToolRisk.WRITE), tool("delete_file", McpToolRisk.WRITE), args, client) { false }
        val entries = audit.snapshot()
        assertEquals(2, entries.size)
        assertEquals(McpAuditOutcome.OK, entries[0].outcome)
        assertEquals(McpAuditOutcome.DENIED, entries[1].outcome)
        // The canary token must not appear in any audit entry.
        assertFalse(entries.any { it.argumentsSummary.contains(canary) })
        assertTrue(entries.all { it.argumentsSummary.contains("[redacted]") })
    }

    @Test
    fun `audit ring buffer caps at 1000 entries`() {
        val audit = McpAuditLog(maxEntries = 5)
        repeat(8) { i ->
            audit.record(McpAuditEntry(i.toLong(), "s", "t", McpAuditOutcome.OK, 1L, ""))
        }
        assertEquals(5, audit.size())
        assertEquals(3L, audit.snapshot().first().timestampMillis)
    }
}
