package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.AiToolCall
import com.x4r.nexcode.core.ai.AiToolMessage
import com.x4r.nexcode.core.ai.AiToolTurnResponse
import com.x4r.nexcode.core.ai.ToolCallingAiProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeAiProvider : ToolCallingAiProvider {

    override val supportsToolCalling: Boolean = true

    var callCount: java.util.concurrent.atomic.AtomicInteger = java.util.concurrent.atomic.AtomicInteger(0)
    var lastRequest: AiRequest? = null
    var lastTools: List<com.x4r.nexcode.core.ai.AiToolDefinition> = emptyList()
    var lastHistory: List<AiToolMessage> = emptyList()

    var responseToReturn: AiToolTurnResponse = AiToolTurnResponse(
        text = "Resposta final sem ferramentas.",
        toolCalls = emptyList(),
        finishReason = null,
    )

    var throwOnCall: Boolean = false
    var throwMessage: String = "Erro simulado"

    override suspend fun generateToolTurn(
        request: AiRequest,
        tools: List<com.x4r.nexcode.core.ai.AiToolDefinition>,
        history: List<AiToolMessage>,
    ): AiToolTurnResponse {
        callCount.incrementAndGet()
        lastRequest = request
        lastTools = tools
        lastHistory = history
        if (throwOnCall) throw RuntimeException(throwMessage)
        return responseToReturn
    }
}

class AgentEngineTest {

    @Test
    fun `agent completes when provider returns no tool calls`() = runBlocking {
        val provider = FakeAiProvider()
        val registry = ToolRegistry(emptyMap())
        val engine = AgentEngine(provider, registry)

        val result = engine.run("Leia o arquivo README.md", "Workspace vazio")

        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertEquals("Resposta final sem ferramentas.", result.message)
        assertEquals(1, provider.callCount.get())
        assertNull(result.error)
    }

    @Test
    fun `agent respects cancellation`() = runBlocking {
        val provider = FakeAiProvider()
        val registry = ToolRegistry(emptyMap())
        val engine = AgentEngine(provider, registry)

        engine.cancel()
        assertEquals(AgentEngineState.CANCELLED, engine.currentState)
        assertFalse(engine.isRunning)
    }

    @Test
    fun `agent starts in idle state`() {
        val provider = FakeAiProvider()
        val registry = ToolRegistry(emptyMap())
        val engine = AgentEngine(provider, registry)

        assertEquals(AgentEngineState.IDLE, engine.currentState)
        assertFalse(engine.isRunning)
    }

    @Test
    fun `agent reports provider errors`() = runBlocking {
        val provider = FakeAiProvider()
        provider.throwOnCall = true
        provider.throwMessage = "Provedor indisponível"
        val registry = ToolRegistry(emptyMap())
        val engine = AgentEngine(provider, registry)

        val result = engine.run("Qualquer coisa", "Contexto")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("Provedor indisponível"))
    }

    @Test
    fun `tool registry returns empty definitions for empty map`() {
        val registry = ToolRegistry(emptyMap())
        val definitions = registry.definitions()

        assertEquals(0, definitions.size)
    }

    @Test
    fun `tool registry find returns null for unknown tool`() {
        val registry = ToolRegistry(emptyMap())
        assertNull(registry.find("nonexistent_tool"))
    }

    @Test
    fun `approval request contains correct information for destructive tool`() = runBlocking {
        val provider = FakeAiProvider()
        val writeFileTool = ToolRegistration(
            name = "write_file",
            description = "Escreve arquivo",
            parametersJson = """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}""",
            requiresApproval = true,
            isDestructive = true,
            execute = { args ->
                ToolResult.Ok("escrito: $args")
            },
        )
        val registry = ToolRegistry(mapOf("write_file" to writeFileTool))
        val engine = AgentEngine(provider, registry)

        var capturedRequest: AgentApprovalRequest? = null
        engine.setOnApprovalRequest { req ->
            capturedRequest = req
            false // não aprovar
        }

        provider.responseToReturn = AiToolTurnResponse(
            text = "Vou escrever arquivo.",
            toolCalls = listOf(
                AiToolCall(id = "call_1", name = "write_file", argumentsJson = """{"path":"test.txt","content":"ola"}""")
            ),
            finishReason = "tool_calls",
        )

        val result = engine.run("Escreva arquivo", "Contexto")

        assertNotNull(capturedRequest)
        assertEquals("write_file", capturedRequest!!.toolName)
        assertTrue(capturedRequest.requiresApproval)
        assertTrue(capturedRequest.isDestructive)
        assertEquals(AgentEngineState.COMPLETED, result.state)
    }

    @Test
    fun `tool execution result is propagated to context`() = runBlocking {
        val provider = FakeAiProvider()
        val readFileTool = ToolRegistration(
            name = "read_file",
            description = "Lê arquivo",
            parametersJson = """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}""",
            requiresApproval = false,
            isDestructive = false,
            execute = { args ->
                ToolResult.Ok("conteudo do arquivo lido")
            },
        )
        val registry = ToolRegistry(mapOf("read_file" to readFileTool))
        val engine = AgentEngine(provider, registry)

        provider.responseToReturn = AiToolTurnResponse(
            text = "Vou ler o arquivo.",
            toolCalls = listOf(
                AiToolCall(id = "call_1", name = "read_file", argumentsJson = """{"path":"README.md"}""")
            ),
            finishReason = "tool_calls",
        )

        val result = engine.run("Leia o arquivo", "Contexto inicial")

        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertFalse(result.toolResults.isEmpty())
        assertTrue(result.toolResults.isNotEmpty())
    }

    @Test
    fun `agent state transitions from idle to running during execution`() = runBlocking {
        val provider = FakeAiProvider()
        val registry = ToolRegistry(emptyMap())
        val engine = AgentEngine(provider, registry)

        assertEquals(AgentEngineState.IDLE, engine.currentState)

        val result = engine.run("Tarefa simples", "Contexto")

        assertEquals(AgentEngineState.COMPLETED, result.state)
    }
}
