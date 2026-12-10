package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.AiToolCall
import com.x4r.nexcode.core.ai.AiToolDefinition
import com.x4r.nexcode.core.ai.AiToolMessage
import com.x4r.nexcode.core.ai.AiToolTurnResponse
import com.x4r.nexcode.core.ai.ToolCallingAiProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEngineTest {

    @Test
    fun `tool result is returned with its original call id on the next turn`() = kotlinx.coroutines.runBlocking {
        val call = AiToolCall("call_read_1", "read_file", """{"path":"README.md"}""")
        val provider = QueueProvider(
            AiToolTurnResponse("Vou ler o README.", listOf(call), "tool_calls"),
            AiToolTurnResponse("O README descreve o projeto.", emptyList(), "stop")
        )
        var executions = 0
        val registry = registry { executions++; ToolResult.Ok("# NEXCODE") }
        val engine = AgentEngine(provider, registry)

        val result = engine.run("Resuma o projeto", "Contexto inicial")

        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertEquals("O README descreve o projeto.", result.message)
        assertEquals(1, executions)
        assertEquals(2, provider.histories.size)
        val secondTurn = provider.histories[1]
        assertEquals(3, secondTurn.size)
        assertEquals("user", secondTurn[0].role)
        assertEquals("assistant", secondTurn[1].role)
        assertEquals("call_read_1", secondTurn[1].toolCalls.single().id)
        assertEquals("tool", secondTurn[2].role)
        assertEquals("call_read_1", secondTurn[2].toolCallId)
        assertEquals("# NEXCODE", secondTurn[2].content)
    }

    @Test
    fun `write operation waits for explicit approval before execution`() = kotlinx.coroutines.runBlocking {
        val call = AiToolCall("call_write_1", "write_file", """{"path":"notes.txt","content":"hello"}""")
        val provider = QueueProvider(
            AiToolTurnResponse("", listOf(call), "tool_calls"),
            AiToolTurnResponse("Arquivo atualizado.", emptyList(), "stop")
        )
        val requested = CompletableDeferred<AgentApprovalRequest>()
        val approval = CompletableDeferred<Boolean>()
        var executions = 0
        val registry = registry(
            toolName = "write_file",
            requiresApproval = true,
            isDestructive = true
        ) { executions++; ToolResult.Ok("gravado") }
        val engine = AgentEngine(provider, registry)
        engine.setOnApprovalRequest { request ->
            requested.complete(request)
            approval.await()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val task = scope.async { engine.run("Atualize notes.txt", "") }

        val request = withTimeout(2_000) { requested.await() }
        assertEquals("write_file", request.toolName)
        assertTrue(request.requiresApproval)
        assertTrue(request.isDestructive)
        assertEquals(0, executions)
        assertEquals(AgentEngineState.WAITING_APPROVAL, engine.currentState)

        approval.complete(true)
        val result = withTimeout(2_000) { task.await() }
        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertEquals(1, executions)
        scope.cancel()
    }

    @Test
    fun `mutating tool name cannot bypass approval registry flag`() = kotlinx.coroutines.runBlocking {
        val call = AiToolCall("call_write_unapproved", "write_file", """{"path":"notes.txt","content":"unsafe"}""")
        val provider = QueueProvider(
            AiToolTurnResponse("", listOf(call), "tool_calls"),
            AiToolTurnResponse("A operação foi recusada.", emptyList(), "stop")
        )
        var executions = 0
        val engine = AgentEngine(
            provider,
            registry(toolName = "write_file", requiresApproval = false) {
                executions++
                ToolResult.Ok("gravado")
            }
        )

        val result = engine.run("Atualize notes.txt", "")

        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertEquals(0, executions)
        assertTrue(result.toolResults.single().contains("não aprovada"))
    }

    @Test
    fun `cancel stops the coroutine waiting on the provider`() = kotlinx.coroutines.runBlocking {
        val started = CompletableDeferred<Unit>()
        val neverReleased = CompletableDeferred<Unit>()
        val provider = object : ToolCallingAiProvider {
            override val supportsToolCalling = true

            override suspend fun generateToolTurn(
                request: AiRequest,
                tools: List<AiToolDefinition>,
                history: List<AiToolMessage>
            ): AiToolTurnResponse {
                started.complete(Unit)
                neverReleased.await()
                return AiToolTurnResponse("", emptyList(), "stop")
            }
        }
        val engine = AgentEngine(provider, registry())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val task = scope.launch { engine.run("Investigue", "") }

        withTimeout(2_000) { started.await() }
        engine.cancel()
        withTimeout(2_000) { task.join() }

        assertTrue(task.isCancelled)
        assertEquals(AgentEngineState.CANCELLED, engine.currentState)
        scope.cancel()
    }

    @Test
    fun `duplicate tool call ids are rejected before execution`() = kotlinx.coroutines.runBlocking {
        val calls = listOf(
            AiToolCall("duplicate_id", "read_file", """{"path":"one.txt"}"""),
            AiToolCall("duplicate_id", "read_file", """{"path":"two.txt"}""")
        )
        val provider = QueueProvider(AiToolTurnResponse("", calls, "tool_calls"))
        var executions = 0
        val engine = AgentEngine(provider, registry { executions++; ToolResult.Ok("ok") })

        val result = engine.run("Leia os arquivos", "")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertEquals(0, executions)
        assertTrue(result.error?.contains("duplicado") == true)
    }

    @Test
    fun `tool calls above the per turn limit are not executed`() = kotlinx.coroutines.runBlocking {
        val calls = listOf(
            AiToolCall("call_1", "read_file", """{"path":"one.txt"}"""),
            AiToolCall("call_2", "read_file", """{"path":"two.txt"}""")
        )
        val provider = QueueProvider(
            AiToolTurnResponse("", calls, "tool_calls")
        )
        var executions = 0
        val engine = AgentEngine(provider, registry { executions++; ToolResult.Ok("ok") }, maxTurns = 1, maxToolCallsPerTurn = 1)

        val result = engine.run("Leia os arquivos", "")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertEquals(1, executions)
        assertEquals(2, result.toolResults.size)
        assertTrue(result.toolResults[1].contains("limite"))
    }

    private fun registry(
        toolName: String = "read_file",
        requiresApproval: Boolean = false,
        isDestructive: Boolean = false,
        execute: suspend () -> ToolResult = { ToolResult.Ok("ok") }
    ): ToolRegistry {
        val schema = """{"type":"object","properties":{"path":{"type":"string"}}}"""
        return ToolRegistry(
            mapOf(
                toolName to ToolRegistration(
                    name = toolName,
                    description = "Ferramenta de teste",
                    parametersJson = schema,
                    execute = { execute() },
                    requiresApproval = requiresApproval,
                    isDestructive = isDestructive
                )
            )
        )
    }

    private class QueueProvider(
        vararg responses: AiToolTurnResponse
    ) : ToolCallingAiProvider {
        override val supportsToolCalling = true
        val histories = mutableListOf<List<AiToolMessage>>()
        private val queuedResponses = responses.toList()
        private var index = 0

        override suspend fun generateToolTurn(
            request: AiRequest,
            tools: List<AiToolDefinition>,
            history: List<AiToolMessage>
        ): AiToolTurnResponse {
            histories += history.toList()
            return queuedResponses.getOrElse(index++) {
                AiToolTurnResponse("Sem mais respostas configuradas.", emptyList(), "stop")
            }
        }
    }
}
