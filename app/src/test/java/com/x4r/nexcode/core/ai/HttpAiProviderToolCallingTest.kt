package com.x4r.nexcode.core.ai

import com.sun.net.httpserver.HttpServer
import com.x4r.nexcode.core.providers.ProviderConfig
import com.x4r.nexcode.core.providers.ProviderKind
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress

/** Provider-level tests for the non-streaming OpenAI-compatible tool-call endpoint. */
class HttpAiProviderToolCallingTest {
    private companion object {
        // Mirrors HttpAiProvider's private provider-boundary response cap.
        const val EXPECTED_TOOL_RESPONSE_LIMIT = 200_000
    }

    private var server: HttpServer? = null
    private var capturedMethod: String? = null
    private var capturedPath: String? = null
    private var capturedRequestBody: String? = null

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
    }

    private fun startServer(status: Int, responseBody: String): Int {
        val http = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        http.createContext("/") { exchange ->
            capturedMethod = exchange.requestMethod
            capturedPath = exchange.requestURI.path
            capturedRequestBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }

            val bytes = responseBody.toByteArray(Charsets.UTF_8)
            try {
                exchange.responseHeaders.set("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } catch (_: Exception) {
                // A bounded-response test may intentionally disconnect the client.
                exchange.close()
            }
        }
        http.start()
        server = http
        return http.address.port
    }

    private fun provider(port: Int) = HttpAiProvider(
        ProviderConfig(
            id = "tool-call-test",
            kind = ProviderKind.OLLAMA,
            displayName = "Local Ollama test",
            baseUrl = "http://localhost:$port/v1",
            model = "test-model",
        ),
        apiKey = null,
    )

    private val readFile = AiToolDefinition(
        name = "read_file",
        description = "Read a workspace text file.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}""",
    )

    @Test
    fun successfulToolTurnUsesCompatibleEndpointAndParsesCall() = runBlocking {
        val response = """
            {
              "choices": [{
                "finish_reason": "tool_calls",
                "message": {
                  "role": "assistant",
                  "content": "Vou ler o README.",
                  "tool_calls": [{
                    "id": "call_read_1",
                    "type": "function",
                    "function": {
                      "name": "read_file",
                      "arguments": "{\"path\":\"README.md\"}"
                    }
                  }]
                }
              }]
            }
        """.trimIndent()
        val port = startServer(200, response)

        val result = provider(port).generateToolTurn(
            request = AiRequest(prompt = "", systemInstruction = "Use tools carefully."),
            tools = listOf(readFile),
            history = listOf(AiToolMessage(role = "user", content = "Inspect README")),
        )

        assertEquals("POST", capturedMethod)
        assertEquals("/v1/chat/completions", capturedPath)
        val sent = JSONObject(capturedRequestBody!!)
        assertEquals("test-model", sent.getString("model"))
        assertEquals(1, sent.getJSONArray("tools").length())
        assertEquals("tool_calls", result.finishReason)
        assertEquals("call_read_1", result.toolCalls.single().id)
        assertEquals("read_file", result.toolCalls.single().name)
        assertEquals("README.md", JSONObject(result.toolCalls.single().argumentsJson).getString("path"))
    }

    @Test
    fun httpErrorsAreReportedWithStatusCode() = runBlocking {
        val port = startServer(401, """{"error":{"message":"unauthorized"}}""")

        try {
            provider(port).generateToolTurn(
                request = AiRequest(prompt = "hello"),
                tools = listOf(readFile),
                history = emptyList(),
            )
            fail("Expected HTTP 401 to fail.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("HTTP 401"))
        }
    }

    @Test
    fun oversizedToolResponseIsRejectedAtProviderBoundary() = runBlocking {
        val oversizedContent = "x".repeat(EXPECTED_TOOL_RESPONSE_LIMIT + 128)
        val response = JSONObject()
            .put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "message",
                        JSONObject().put("role", "assistant").put("content", oversizedContent),
                    ).put("finish_reason", "stop"),
                ),
            )
            .toString()
        val port = startServer(200, response)

        try {
            provider(port).generateToolTurn(
                request = AiRequest(prompt = "hello"),
                tools = listOf(readFile),
                history = emptyList(),
            )
            fail("Expected an oversized response to be rejected.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("excedeu o limite permitido"))
        }
    }
}
