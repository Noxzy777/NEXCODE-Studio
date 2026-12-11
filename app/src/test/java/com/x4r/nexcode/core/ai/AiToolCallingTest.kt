package com.x4r.nexcode.core.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiToolCallingTest {

    private val readFile = AiToolDefinition(
        name = "read_file",
        description = "Read a workspace text file.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
    )

    @Test fun `request includes tool schemas and prior tool-call results`() {
        val history = listOf(
            AiToolMessage(
                role = "assistant",
                content = "",
                toolCalls = listOf(AiToolCall("call_1", "read_file", """{"path":"README.md"}"""))
            ),
            AiToolMessage(
                role = "tool",
                toolCallId = "call_1",
                name = "read_file",
                content = "# Project"
            )
        )

        val body = OpenAiToolProtocol.buildRequestBody(
            model = "example-model",
            request = AiRequest(prompt = "Continue the task", systemInstruction = "Use tools carefully."),
            tools = listOf(readFile),
            history = history
        )

        assertEquals("example-model", body.getString("model"))
        assertFalse(body.getBoolean("stream"))
        assertEquals("auto", body.getString("tool_choice"))
        assertEquals("system", body.getJSONArray("messages").getJSONObject(0).getString("role"))
        val assistant = body.getJSONArray("messages").getJSONObject(1)
        assertEquals("assistant", assistant.getString("role"))
        assertEquals("read_file", assistant.getJSONArray("tool_calls").getJSONObject(0)
            .getJSONObject("function").getString("name"))
        val toolResult = body.getJSONArray("messages").getJSONObject(2)
        assertEquals("tool", toolResult.getString("role"))
        assertEquals("call_1", toolResult.getString("tool_call_id"))
        assertEquals("read_file", body.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("name"))
        assertEquals("user", body.getJSONArray("messages").getJSONObject(3).getString("role"))
    }

    @Test fun `empty follow-up prompt does not add a duplicate user turn`() {
        val body = OpenAiToolProtocol.buildRequestBody(
            model = "example-model",
            request = AiRequest(prompt = "", systemInstruction = "Use tools carefully."),
            tools = listOf(readFile),
            history = listOf(AiToolMessage(role = "user", content = "Inspect the project"))
        )

        val messages = body.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals("Inspect the project", messages.getJSONObject(1).getString("content"))
    }

    @Test
    fun systemMessagesInHistoryAreSerializedInsteadOfDropped() {
        val body = OpenAiToolProtocol.buildRequestBody(
            model = "example-model",
            request = AiRequest(prompt = "", systemInstruction = "Root instruction"),
            tools = listOf(readFile),
            history = listOf(
                AiToolMessage(role = "system", content = "Run only read-only operations."),
                AiToolMessage(role = "user", content = "Inspect the project")
            )
        )

        val messages = body.getJSONArray("messages")
        assertEquals(3, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("Root instruction", messages.getJSONObject(0).getString("content"))
        assertEquals("system", messages.getJSONObject(1).getString("role"))
        assertEquals("Run only read-only operations.", messages.getJSONObject(1).getString("content"))
        assertEquals("user", messages.getJSONObject(2).getString("role"))
    }

    @Test fun `parser extracts assistant text and a valid tool call`() {
        val raw = """
            {
              "choices": [{
                "finish_reason": "tool_calls",
                "message": {
                  "role": "assistant",
                  "content": "Vou consultar o README.",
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

        val result = OpenAiToolProtocol.parseResponse(raw)
        assertEquals("Vou consultar o README.", result.text)
        assertEquals("tool_calls", result.finishReason)
        assertTrue(result.requestsTools)
        assertEquals(1, result.toolCalls.size)
        assertEquals("call_read_1", result.toolCalls.single().id)
        assertEquals("read_file", result.toolCalls.single().name)
        assertEquals("README.md", JSONObject(result.toolCalls.single().argumentsJson).getString("path"))
    }

    @Test fun `parser accepts a final text answer without tool calls`() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"Concluído."}}]}"""
        val result = OpenAiToolProtocol.parseResponse(raw)
        assertEquals("Concluído.", result.text)
        assertFalse(result.requestsTools)
        assertTrue(result.toolCalls.isEmpty())
    }

    @Test(expected = Exception::class)
    fun `parser rejects non-object tool arguments`() {
        val raw = """{"choices":[{"finish_reason":"tool_calls","message":{"content":null,"tool_calls":[{"id":"call_1","function":{"name":"read_file","arguments":"[]"}}]}}]}"""
        OpenAiToolProtocol.parseResponse(raw)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `tool message requires matching call id`() {
        AiToolMessage(role = "tool", content = "result")
    }
}
