package com.x4r.nexcode.core.ai

import com.sun.net.httpserver.HttpServer
import com.x4r.nexcode.core.providers.ProviderConfig
import com.x4r.nexcode.core.providers.ProviderKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress

/**
 * M-01 (0.9.9, segunda auditoria): a provider response must be bounded.
 * Before the fix, HttpAiProvider read a stream with no byte cap and no
 * total deadline — a provider (or a MITM on a custom host) could stream
 * forever and grow the response until the app OOMed (the 120 s per-read
 * timeout bounds neither total time nor total size). The provider now
 * caps the accumulated response at 200 000 chars and the total stream
 * time at 10 minutes, enforced at the provider boundary (both stream()
 * and generate() are covered).
 *
 * These tests spin up a local JDK HttpServer (no network, no real
 * provider) serving the Ollama NDJSON shape. The 10-minute deadline is
 * NOT covered by a test (it cannot be exercised in reasonable time);
 * only the char cap is executed here.
 */
class HttpAiProviderCapTest {

    private var server: HttpServer? = null

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
    }

    private fun startServer(): Int {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/api/chat") { exchange ->
            exchange.responseHeaders.set("Content-Type", "application/x-ndjson")
            exchange.sendResponseHeaders(200, 0)
            try {
                exchange.responseBody.bufferedWriter(Charsets.UTF_8).use { writer ->
                    linesWithWriter(writer)
                }
            } catch (_: Exception) {
                // Client disconnected (cap hit) — expected.
            } finally {
                runCatching { exchange.close() }
            }
        }
        http.start()
        server = http
        return http.address.port
    }

    // Overridable per test via a lambda stored on the instance.
    private var linesWithWriter: (java.io.BufferedWriter) -> Unit = {}

    private fun ollamaProvider(port: Int) = HttpAiProvider(
        ProviderConfig(
            id = "test-ollama",
            kind = ProviderKind.OLLAMA,
            displayName = "Test Ollama",
            // Host must be the literal "localhost": ProviderConfig.validate()
            // allows cleartext HTTP only for Ollama on localhost.
            baseUrl = "http://localhost:$port",
            model = "test",
        ),
        apiKey = null,
    )

    @Test fun `endless stream is aborted at the char cap`() = runBlocking {
        linesWithWriter = { writer ->
            // 1 000 chars of content per line, 5 000 lines = 5M chars: far
            // past the 200 000 cap. The provider must abort mid-stream.
            val payload = "x".repeat(1_000)
            repeat(5_000) { writer.write("{\"message\":{\"content\":\"$payload\"}}\n"); writer.flush() }
        }
        val port = startServer()
        val provider = ollamaProvider(port)
        var received = 0
        try {
            provider.stream(AiRequest(prompt = "hi")) { received += it.length }
            fail("expected the stream to abort at the response cap")
        } catch (error: IllegalStateException) {
            assertTrue("unexpected message: ${error.message}", error.message!!.contains("excedeu o limite"))
        }
        // The abort must happen near the cap, not after megabytes.
        assertTrue("received $received chars before abort", received <= 250_000)
        assertTrue("received $received chars before abort", received >= 200_000)
    }

    @Test fun `bounded stream completes and delivers every chunk`() = runBlocking {
        linesWithWriter = { writer ->
            repeat(3) { writer.write("{\"message\":{\"content\":\"hello \"}}\n"); writer.flush() }
        }
        val port = startServer()
        val provider = ollamaProvider(port)
        val received = StringBuilder()
        provider.stream(AiRequest(prompt = "hi")) { received.append(it) }
        assertEquals("hello hello hello ", received.toString())
    }

    @Test fun `generate aborts an endless stream at the char cap`() = runBlocking {
        linesWithWriter = { writer ->
            val payload = "y".repeat(1_000)
            repeat(5_000) { writer.write("{\"message\":{\"content\":\"$payload\"}}\n"); writer.flush() }
        }
        val port = startServer()
        val provider = ollamaProvider(port)
        try {
            provider.generate(AiRequest(prompt = "hi"))
            fail("expected generate to abort at the response cap")
        } catch (error: IllegalStateException) {
            assertTrue("unexpected message: ${error.message}", error.message!!.contains("excedeu o limite"))
        }
    }
}
