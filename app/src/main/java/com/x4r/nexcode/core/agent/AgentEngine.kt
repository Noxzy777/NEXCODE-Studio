package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.AiToolCall
import com.x4r.nexcode.core.ai.AiToolMessage
import com.x4r.nexcode.core.ai.AiToolTurnResponse
import com.x4r.nexcode.core.ai.ToolCallingAiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class AgentEngineState {
    IDLE,
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class AgentApprovalRequest(
    val toolCall: AiToolCall,
    val toolName: String,
    val argumentsJson: String,
    val requiresApproval: Boolean,
    val isDestructive: Boolean,
)

data class AgentEngineResult(
    val state: AgentEngineState,
    val message: String,
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolResults: List<String> = emptyList(),
    val error: String? = null,
)

class AgentEngine(
    private val provider: ToolCallingAiProvider,
    private val registry: ToolRegistry,
    private val maxTurns: Int = 10,
    private val maxToolCallsPerTurn: Int = 5,
) {

    private val state = AtomicInteger(AgentEngineState.IDLE.ordinal)
    private val currentJob = ConcurrentHashMap<String, Job>(1)
    private var onApprovalRequest: ((AgentApprovalRequest) -> Boolean)? = null
    private var onToolResult: ((String, String) -> Unit)? = null
    private var onTurnComplete: ((AgentEngineResult) -> Unit)? = null

    val currentState: AgentEngineState
        get() = AgentEngineState.values()[state.get()]

    val isRunning: Boolean
        get() {
            val s = currentState
            return s == AgentEngineState.RUNNING || s == AgentEngineState.WAITING_APPROVAL
        }

    fun setOnApprovalRequest(callback: (AgentApprovalRequest) -> Boolean) {
        onApprovalRequest = callback
    }

    fun setOnToolResult(callback: (String, String) -> Unit) {
        onToolResult = callback
    }

    fun setOnTurnComplete(callback: (AgentEngineResult) -> Unit) {
        onTurnComplete = callback
    }

    fun cancel() {
        currentJob.values.forEach { it.cancel() }
        currentJob.clear()
        state.set(AgentEngineState.CANCELLED.ordinal)
    }

    suspend fun run(goal: String, initialContext: String): AgentEngineResult {
        if (isRunning) {
            return AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "Agente já está em execução.",
                error = "Agent already running",
            )
        }

        state.set(AgentEngineState.RUNNING.ordinal)
        val job = Job()
        currentJob["main"] = job

        return try {
            coroutineScope {
                executeLoop(goal, initialContext)
            }
        } catch (e: CancellationException) {
            state.set(AgentEngineState.CANCELLED.ordinal)
            AgentEngineResult(
                state = AgentEngineState.CANCELLED,
                message = "Execução cancelada pelo usuário.",
                error = e.message,
            )
        } catch (e: Exception) {
            state.set(AgentEngineState.FAILED.ordinal)
            AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "Erro durante a execução: ${e.message}",
                error = e.message,
            )
        } finally {
            currentJob.remove("main")
            if (state.get() == AgentEngineState.RUNNING.ordinal) {
                state.set(AgentEngineState.IDLE.ordinal)
            }
        }
    }

    private suspend fun executeLoop(goal: String, initialContext: String): AgentEngineResult {
        var context = initialContext
        var turn = 0

        while (state.get() != AgentEngineState.CANCELLED.ordinal) {
            turn++
            if (turn > maxTurns) {
                return AgentEngineResult(
                    state = AgentEngineState.COMPLETED,
                    message = "Limite de turnos atingido ($maxTurns).",
                    error = "Max turns reached",
                )
            }

            val messages = buildMessages(goal, context)

            val turnResponse = withContext(Dispatchers.Default) {
                provider.generateToolTurn(
                    request = AiRequest(
                        prompt = goal,
                        systemInstruction = "Você é um agente de programação NEXCODE. Use as ferramentas disponíveis para ajudar o usuário.",
                        context = listOf(context),
                    ),
                    tools = registry.definitions(),
                    history = messages,
                )
            }

            if (turnResponse.toolCalls.isEmpty()) {
                return AgentEngineResult(
                    state = AgentEngineState.COMPLETED,
                    message = turnResponse.text,
                )
            }

            val callsToProcess = turnResponse.toolCalls.take(maxToolCallsPerTurn)
            val results = mutableListOf<String>()

            for (call in callsToProcess) {
                if (state.get() == AgentEngineState.CANCELLED.ordinal) break

                val registration = registry.find(call.name)
                if (registration == null) {
                    results.add("Erro: ferramenta '${call.name}' não encontrada.")
                    continue
                }

                if (registration.requiresApproval) {
                    val approvalRequest = AgentApprovalRequest(
                        toolCall = call,
                        toolName = registration.name,
                        argumentsJson = call.argumentsJson,
                        requiresApproval = true,
                        isDestructive = registration.isDestructive,
                    )

                    state.set(AgentEngineState.WAITING_APPROVAL.ordinal)

                    val approved = onApprovalRequest?.invoke(approvalRequest) ?: false

                    if (!approved) {
                        results.add("Ferramenta '${registration.name}' não aprovada pelo usuário.")
                        continue
                    }
                }

                state.set(AgentEngineState.RUNNING.ordinal)
                val result = withContext(Dispatchers.Default) {
                    registration.execute(call.argumentsJson)
                }

                val resultJson = when (result) {
                    is ToolResult.Ok -> result.resultJson
                    is ToolResult.Error -> "Erro: ${result.message}"
                    is ToolResult.Failure -> "Erro: ${result.throwable.message ?: result.throwable::class.simpleName}"
                }

                results.add(resultJson)
                onToolResult?.invoke(call.name, resultJson)
            }

            context = buildUpdatedContext(context, turnResponse, results)

            onTurnComplete?.invoke(
                AgentEngineResult(
                    state = AgentEngineState.RUNNING,
                    message = turnResponse.text,
                    toolCalls = callsToProcess,
                    toolResults = results,
                )
            )
        }

        return AgentEngineResult(
            state = AgentEngineState.COMPLETED,
            message = "Execução concluída.",
        )
    }

    private fun buildMessages(goal: String, context: String): List<AiToolMessage> {
        val messages = mutableListOf<AiToolMessage>()

        messages.add(AiToolMessage(
            role = "system",
            content = "Você é um agente de programação do NEXCODE Studio. Seu objetivo é: $goal. " +
                "Use as ferramentas disponíveis para ler, escrever e modificar arquivos no workspace. " +
                "Sempre mostre ao usuário o que está fazendo e peça aprovação para alterações destrutivas.",
        ))

        if (context.isNotEmpty()) {
            messages.add(AiToolMessage(
                role = "user",
                content = "Contexto do workspace:\n$context",
            ))
        }

        return messages
    }

    private fun buildUpdatedContext(
        previousContext: String,
        turnResponse: AiToolTurnResponse,
        toolResults: List<String>,
    ): String {
        val sb = StringBuilder()
        if (previousContext.isNotEmpty()) {
            sb.append(previousContext).append("\n\n")
        }
        sb.append("Turno executado.\n")
        if (turnResponse.text.isNotEmpty()) {
            sb.append("Resposta do agente: ").append(turnResponse.text).append("\n")
        }
        for ((index, result) in toolResults.withIndex()) {
            sb.append("Resultado da ferramenta $index: ").append(result).append("\n")
        }
        return sb.toString()
    }

    fun stop() {
        cancel()
    }
}
