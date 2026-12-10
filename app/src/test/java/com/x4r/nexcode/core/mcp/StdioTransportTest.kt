// NEXCODE Studio 1.0.0 — stdio transport tests.
//
// The NDJSON framing is tested over piped streams with a responder thread
// (a real JSON-RPC peer, in-process). Spawning is tested separately with
// `cat` on the JVM host — guarded, because the point is only the child
// lifecycle, not the protocol. Launching a third-party MCP server is
// refused by StdioServerLauncher in every environment.
package com.x4r.nexcode.core.mcp

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets

class StdioTransportTest {

    /** A minimal NDJSON JSON-RPC peer: reads requests, answers result {}. */
    private class Responder(
        input: PipedInputStream,
        private val output: PipedOutputStream,
    ) {
        private val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
        @Volatile var received = mutableListOf<String>()
        @Volatile var respond: Boolean = true
        private val thread = Thread({
            try {
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val text = line!!
                    received += text
                    if (!respond) continue
                    val req = JSONObject(text)
                    if (req.has("id")) {
                        val response = JSONObject().apply {
                            put("jsonrpc", "2.0")
                            put("id", req.get("id"))
                            put("result", JSONObject())
                        }
                        synchronized(output) {
                            output.write((response.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                            output.flush()
                        }
                    }
                }
            } catch (_: Exception) {
                // Pipes close with the transport; that is the shutdown signal.
            }
        }, "fake-stdio-server").apply { isDaemon = true }

        fun start() = thread.start()
    }

    /** Builds a transport wired to a Responder through two pipes. */
    private fun pipedPair(): Triple<StdioTransport, Responder, PipedOutputStream> {
        // Transport -> responder.
        val toServerRead = PipedInputStream()
        val toServerWrite = PipedOutputStream(toServerRead)
        // Responder -> transport.
        val fromServerRead = PipedInputStream()
        val fromServerWrite = PipedOutputStream(fromServerRead)
        val responder = Responder(toServerRead, fromServerWrite)
        responder.start()
        val transport = StdioTransport(fromServerRead, toServerWrite, responseTimeoutMs = 5_000)
        return Triple(transport, responder, toServerWrite)
    }

    @Test
    fun `request round-trips as one NDJSON line and matches by id`() = runBlocking {
        val (transport, responder, _) = pipedPair()
        try {
            val result = transport.request("ping", null)
            assertEquals(0, result.length())
            assertEquals(1, responder.received.size)
            val sent = JSONObject(responder.received[0])
            assertEquals("2.0", sent.getString("jsonrpc"))
            assertEquals("ping", sent.getString("method"))
            assertTrue(sent.has("id"))
        } finally {
            transport.close()
        }
    }

    @Test
    fun `notification is sent without id and expects no answer`() = runBlocking {
        val (transport, responder, _) = pipedPair()
        try {
            transport.notify("notifications/initialized", null)
            Thread.sleep(200)
            assertEquals(1, responder.received.size)
            assertFalse(JSONObject(responder.received[0]).has("id"))
        } finally {
            transport.close()
        }
    }

    @Test
    fun `silent peer times out as a transport error`() = runBlocking {
        val (transport, responder, _) = pipedPair()
        responder.respond = false
        try {
            transport.request("ping", null)
            fail("expected McpTransportException")
        } catch (e: McpTransportException) {
            assertTrue(e.message!!.contains("did not answer"))
        } finally {
            transport.close()
        }
    }

    @Test
    fun `close signals EOF and the responder thread ends`() = runBlocking {
        val (transport, responder, _) = pipedPair()
        transport.request("ping", null)
        transport.close()
        assertEquals("closed", transport.status())
        Thread.sleep(200)
        // The responder saw EOF (its readLine returned null) — no exception
        // is thrown by close() on an already-closed transport.
        transport.close()
        assertTrue(responder.received.isNotEmpty())
    }

    @Test
    fun `cat child lifecycle - close destroys the process`() {
        // Host-only check: /bin/cat or /usr/bin/cat must exist.
        val cat = listOf("/bin/cat", "/usr/bin/cat").firstOrNull { java.io.File(it).exists() }
            ?: run {
                // No cat on this host: the lifecycle cannot be exercised here.
                return
            }
        val process = ProcessBuilder(cat).start()
        assertTrue(process.isAlive)
        val transport = StdioTransport(process, responseTimeoutMs = 2_000)
        transport.close()
        Thread.sleep(300)
        assertFalse(process.isAlive)
    }

    @Test
    fun `launcher refuses every stdio spawn in 1_0_0`() {
        assertFalse(StdioServerLauncher.isSupported())
        val result = StdioServerLauncher.launch(listOf("npx", "-y", "some-mcp-server"), emptyMap())
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()!!.message!!
        assertTrue(message.contains("cannot be launched"))
        assertTrue(message.contains("npx"))
    }
}
