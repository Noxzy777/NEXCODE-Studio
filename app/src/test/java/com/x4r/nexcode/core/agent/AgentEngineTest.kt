package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.AiToolCall
import com.x4r.nexcode.core.ai.AiToolDefinition
import com.x4r.nexcode.core.ai.AiToolMessage
import com.x4r.nexcode.core.ai.AiToolTurnResponse
import com.x4r.nexcode.core.ai.ToolCallingAiProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeAiProvider : ToolCallingAiProvider {
    override val supportsToolCalling: Boolean = true

    var callCount: java.util.concurrent.atomic.AtomicInteger =
        java.util.concurrent.atomic.AtomicInteger(0)
    var lastRequest: AiRequest? = null
    var lastTools: List<AiToolDefinition> = emptyList()
    var lastHistory: List<AiToolMessage> = emptyList()
    val historySnapshots = mutableListOf<List<AiToolMessage>>()
    var responses: List<AiToolTurnResponse> = emptyList()
    private var responseIndex = 0
    var beforeResponse: suspend () -> Unit = {}

    var responseToReturn: AiToolTurnResponse = AiToolTurnResponse(
        text = "Resposta final sem ferramentas.",
        toolCalls = emptyList(),
        finishReason = null,
    )

    var throwOnCall: Boolean = false
    var throwMessage: String = "Erro simulado"

    override suspend fun generateToolTurn(
        request: AiRequest,
        tools: List<AiToolDefinition>,
        history: List<AiToolMessage>,
    ): AiToolTurnResponse {
        callCount.incrementAndGet()
        lastRequest = request
        lastTools = tools
        lastHistory = history
        historySnapshots += history.toList()
        if (throwOnCall) throw RuntimeException(throwMessage)
        beforeResponse()
        return responses.getOrNull(responseIndex++) ?: responseToReturn
    }
}

class AgentEngineTest {
    private fun tool(
        name: String,
        requiresApproval: Boolean = false,
        isDestructive: Boolean = false,
        execute: ToolExecutor = { ToolResult.Ok("ok") },
    ) = ToolRegistration(
        name = name,
        description = "Ferramenta de teste.",
        parametersJson = """{"type":"object","properties":{}}""",
        requiresApproval = requiresApproval,
        isDestructive = isDestructive,
        execute = execute,
    )

    private fun call(name: String, id: String = "call_1") =
        AiToolCall(id = id, name = name, argumentsJson = """{}""")

    @Test
    fun agentCompletesWhenProviderReturnsNoToolCalls() = runBlocking {
        val provider = FakeAiProvider()
        val engine = AgentEngine(provider, ToolRegistry(emptyMap()))

        val result = engine.run("Leia o arquivo README.md", "Workspace vazio")

        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertEquals("Resposta final sem ferramentas.", result.message)
        assertEquals(1, provider.callCount.get())
        assertNull(result.error)
        assertEquals(AgentEngineState.COMPLETED, engine.currentState)
    }

    @Test
    fun agentCancellationChangesIdleState() {
        val engine = AgentEngine(FakeAiProvider(), ToolRegistry(emptyMap()))

        engine.cancel()

        assertEquals(AgentEngineState.CANCELLED, engine.currentState)
        assertFalse(engine.isRunning)
    }

    @Test
    fun agentStartsInIdleState() {
        val engine = AgentEngine(FakeAiProvider(), ToolRegistry(emptyMap()))

        assertEquals(AgentEngineState.IDLE, engine.currentState)
        assertFalse(engine.isRunning)
    }

    @Test
    fun agentReportsProviderErrors() = runBlocking {
        val provider = FakeAiProvider().apply {
            throwOnCall = true
            throwMessage = "Provedor indisponível"
        }
        val engine = AgentEngine(provider, ToolRegistry(emptyMap()))

        val result = engine.run("Qualquer coisa", "Contexto")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("Provedor indisponível"))
        assertEquals(AgentEngineState.FAILED, engine.currentState)
    }

    @Test
    fun toolRegistryReturnsEmptyDefinitionsForEmptyMap() {
        assertEquals(0, ToolRegistry(emptyMap()).definitions().size)
    }

    @Test
    fun toolRegistryFindReturnsNullForUnknownTool() {
        assertNull(ToolRegistry(emptyMap()).find("nonexistent_tool"))
    }

    @Test
    fun approvalRequestContainsCorrectInformationForDestructiveTool() = runBlocking {
        val provider = FakeAiProvider().apply {
            responses = listOf(
                AiToolTurnResponse(
                    text = "Vou escrever arquivo.",
                    toolCalls = listOf(call("write_file")),
                    finishReason = "tool_calls",
                ),
                AiToolTurnResponse(
                    text = "A operação foi recusada.",
                    toolCalls = emptyList(),
                    finishReason = "stop",
                ),
            )
        }
        val registry = ToolRegistry(
            mapOf("write_file" to tool("write_file", true, true))
        )
        val engine = AgentEngine(provider, registry)
        var captured: AgentApprovalRequest? = null
        engine.setOnApprovalRequest { request ->
            captured = request
            false
        }

        val result = engine.run("Escreva arquivo", "Contexto")

        assertNotNull(captured)
        assertEquals("write_file", captured!!.toolName)
        assertTrue(captured!!.requiresApproval)
        assertTrue(captured!!.isDestructive)
        assertEquals(AgentEngineState.COMPLETED, result.state)
    }

    @Test
    fun agentPreservesEachAssistantToolCallAndMatchingResultIdAcrossTurns() = runBlocking {
        val provider = FakeAiProvider().apply {
            responses = listOf(
                AiToolTurnResponse(
                    text = "Vou ler o README.",
                    toolCalls = listOf(call("read_file", "call_read_1")),
                    finishReason = "tool_calls",
                ),
                AiToolTurnResponse(
                    text = "O README informa o nome do projeto.",
                    toolCalls = emptyList(),
                    finishReason = "stop",
                ),
            )
        }
        val registry = ToolRegistry(
            mapOf(
                "read_file" to tool("read_file", execute = {
                    ToolResult.Ok("NEXCODE Studio")
                })
            )
        )
        val engine = AgentEngine(provider, registry)

        val result = engine.run("Inspecione o README", "Workspace selecionado")

        assertEquals(AgentEngineState.COMPLETED, result.state)
        assertEquals(2, provider.callCount.get())
        val secondTurn = provider.historySnapshots[1]
        assertEquals("user", secondTurn[0].role)
        assertEquals("Inspecione o README", secondTurn[0].content)
        assertEquals("assistant", secondTurn[1].role)
        assertEquals("call_read_1", secondTurn[1].toolCalls.single().id)
        assertEquals("tool", secondTurn[2].role)
        assertEquals("call_read_1", secondTurn[2].toolCallId)
        assertEquals("read_file", secondTurn[2].name)
        assertEquals("NEXCODE Studio", secondTurn[2].content)
        assertEquals("", provider.lastRequest!!.prompt)
    }

    @Test
    fun cancelInterruptsCoroutineCurrentlyWaitingOnProvider() = runBlocking {
        val enteredProvider = CompletableDeferred<Unit>()
        var providerWasCancelled = false
        val provider = FakeAiProvider().apply {
            beforeResponse = {
                enteredProvider.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    providerWasCancelled = true
                }
            }
        }
        val engine = AgentEngine(provider, ToolRegistry(emptyMap()))
        val runJob = launch { engine.run("Tarefa cancelável", "Contexto") }

        enteredProvider.await()
        engine.cancel()
        runJob.join()

        assertTrue(providerWasCancelled)
        assertEquals(AgentEngineState.CANCELLED, engine.currentState)
        assertFalse(engine.isRunning)
    }

    @Test
    fun mutationNamedToolsRequireApprovalEvenWhenRegistryFlagsAreFalse() = runBlocking {
        var executed = false
        var approvalRequested = false
        val provider = FakeAiProvider().apply {
            responses = listOf(
                AiToolTurnResponse("Excluir agora.", listOf(call("delete_file")), "tool_calls"),
                AiToolTurnResponse("Operação recusada.", emptyList(), "stop"),
            )
        }
        val registry = ToolRegistry(
            mapOf(
                "delete_file" to tool("delete_file", execute = {
                    executed = true
                    ToolResult.Ok("deleted")
                })
            )
        )
        val engine = AgentEngine(provider, registry)
        engine.setOnApprovalRequest {
            approvalRequested = true
            false
        }

        val result = engine.run("Exclua um arquivo", "Contexto")

        assertTrue(approvalRequested)
        assertFalse(executed)
        assertEquals(AgentEngineState.COMPLETED, result.state)
        val toolResult = provider.historySnapshots[1].last()
        assertEquals("call_1", toolResult.toolCallId)
        assertTrue(toolResult.content.contains("não aprovada"))
    }

    @Test
    fun allToolsOutsideReadOnlyAllowlistRequireApprovalByDefault() = runBlocking {
        var executed = false
        var approvalRequested = false
        val provider = FakeAiProvider().apply {
            responses = listOf(
                AiToolTurnResponse("Executar operação.", listOf(call("custom_mutation")), "tool_calls"),
                AiToolTurnResponse("Operação recusada.", emptyList(), "stop"),
            )
        }
        val registry = ToolRegistry(
            mapOf(
                "custom_mutation" to tool("custom_mutation", execute = {
                    executed = true
                    ToolResult.Ok("changed")
                })
            )
        )
        val engine = AgentEngine(provider, registry)
        engine.setOnApprovalRequest { request ->
            approvalRequested = request.isDestructive && request.requiresApproval
            false
        }

        engine.run("Execute operação", "Contexto")

        assertTrue(approvalRequested)
        assertFalse(executed)
    }

    @Test
    fun missingApprovalCallbackBlocksMutation() = runBlocking {
        var executed = false
        val provider = FakeAiProvider().apply {
            responses = listOf(
                AiToolTurnResponse("Criar pasta.", listOf(call("create_directory")), "tool_calls"),
                AiToolTurnResponse("Sem aprovação.", emptyList(), "stop"),
            )
        }
        val registry = ToolRegistry(
            mapOf(
                "create_directory" to tool("create_directory", execute = {
                    executed = true
                    ToolResult.Ok("created")
                })
            )
        )

        AgentEngine(provider, registry).run("Crie uma pasta", "Contexto")

        assertFalse(executed)
    }

    @Test
    fun agentRejectsResponseThatExceedsPerTurnToolCallLimit() = runBlocking {
        var executed = false
        val provider = FakeAiProvider().apply {
            responseToReturn = AiToolTurnResponse(
                "Duas operações.", listOf(call("read_file", "call_1"), call("read_file", "call_2")), "tool_calls"
            )
        }
        val registry = ToolRegistry(
            mapOf(
                "read_file" to tool("read_file", execute = {
                    executed = true
                    ToolResult.Ok("read")
                })
            )
        )
        val result = AgentEngine(
            provider, registry, maxToolCallsPerTurn = 1
        ).run("Leia", "Contexto")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertFalse(executed)
    }

    @Test
    fun agentReportsMaxTurnsAsFailureInsteadOfSuccess() = runBlocking {
        val provider = FakeAiProvider().apply {
            responseToReturn = AiToolTurnResponse(
                "Ainda preciso de uma ferramenta.", listOf(call("read_file")), "tool_calls"
            )
        }
        val registry = ToolRegistry(
            mapOf("read_file" to tool("read_file"))
        )

        val result = AgentEngine(provider, registry, maxTurns = 1)
            .run("Leia", "Contexto")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertEquals("Max turns reached", result.error)
    }

    @Test
    fun agentRejectsDuplicateToolCallIds() = runBlocking {
        var executed = false
        val provider = FakeAiProvider().apply {
            responseToReturn = AiToolTurnResponse(
                "Duas chamadas.", listOf(call("read_file", "same"), call("read_file", "same")), "tool_calls"
            )
        }
        val registry = ToolRegistry(
            mapOf("read_file" to tool("read_file", execute = {
                executed = true
                ToolResult.Ok("read")
            }))
        )

        val result = AgentEngine(provider, registry)
            .run("Leia", "Contexto")

        assertEquals(AgentEngineState.FAILED, result.state)
        assertFalse(executed)
    }

    @Test
    fun agentBoundsToolOutputBeforeSendingItBackToProvider() = runBlocking {
        val provider = FakeAiProvider().apply {
            responses = listOf(
                AiToolTurnResponse("Ler arquivo.", listOf(call("read_file")), "tool_calls"),
                AiToolTurnResponse("Concluído.", emptyList(), "stop"),
            )
        }
        val registry = ToolRegistry(
            mapOf(
                "read_file" to tool("read_file", execute = {
                    ToolResult.Ok("abcdefghij")
                })
            )
        )

        AgentEngine(
            provider,
            registry,
            maxToolResultCharsPerCall = 4,
            maxToolResultCharsPerTurn = 4,
        ).run("Leia", "Contexto")

        val returnedToModel = provider.historySnapshots[1].last().content
        assertEquals(4, returnedToModel.length)
    }
}
