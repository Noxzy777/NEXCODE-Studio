package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.AiToolCall
import com.x4r.nexcode.core.ai.AiToolMessage
import com.x4r.nexcode.core.ai.ToolCallingAiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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
    private val maxToolResultCharsPerCall: Int = 32_000,
    private val maxToolResultCharsPerTurn: Int = 100_000,
) {
    private val state = AtomicInteger(AgentEngineState.IDLE.ordinal)

    // Keep the Job that actually owns run(). A detached Job() is not its
    // parent and cancelling it does not interrupt the provider or tools.
    private val activeRunJob = AtomicReference<Job?>(null)

    private var onApprovalRequest: (suspend (AgentApprovalRequest) -> Boolean)? = null
    private var onToolResult: ((String, String) -> Unit)? = null
    private var onTurnComplete: ((AgentEngineResult) -> Unit)? = null

    init {
        require(maxTurns > 0) { "O limite de turnos precisa ser positivo." }
        require(maxToolCallsPerTurn > 0) { "O limite de chamadas por turno precisa ser positivo." }
        require(maxToolResultCharsPerCall > 0) { "O limite de resultado por ferramenta precisa ser positivo." }
        require(maxToolResultCharsPerTurn > 0) { "O limite de resultados por turno precisa ser positivo." }
    }

    val currentState: AgentEngineState
        get() = AgentEngineState.values()[state.get()]

    val isRunning: Boolean
        get() = currentState == AgentEngineState.RUNNING ||
            currentState == AgentEngineState.WAITING_APPROVAL

    fun setOnApprovalRequest(callback: suspend (AgentApprovalRequest) -> Boolean) {
        onApprovalRequest = callback
    }

    fun setOnToolResult(callback: (String, String) -> Unit) {
        onToolResult = callback
    }

    fun setOnTurnComplete(callback: (AgentEngineResult) -> Unit) {
        onTurnComplete = callback
    }

    /**
     * Cancels the coroutine that owns the current run, including an in-flight
     * HTTP request, an approval wait, or a suspending workspace operation.
     */
    fun cancel() {
        activeRunJob.get()?.cancel(CancellationException("Execução do agente cancelada."))
        state.set(AgentEngineState.CANCELLED.ordinal)
    }

    suspend fun run(goal: String, initialContext: String): AgentEngineResult {
        if (goal.isBlank()) {
            return AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "O objetivo do agente está vazio.",
                error = "Empty agent goal",
            )
        }

        val runJob = currentCoroutineContext()[Job]
            ?: return AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "A execução precisa pertencer a uma coroutine ativa.",
                error = "Missing coroutine Job",
            )

        if (!activeRunJob.compareAndSet(null, runJob)) {
            return AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "Agente já está em execução.",
                error = "Agent already running",
            )
        }

        state.set(AgentEngineState.RUNNING.ordinal)
        return try {
            executeLoop(goal, initialContext).also { result ->
                state.set(result.state.ordinal)
            }
        } catch (error: CancellationException) {
            state.set(AgentEngineState.CANCELLED.ordinal)
            AgentEngineResult(
                state = AgentEngineState.CANCELLED,
                message = "Execução cancelada pelo usuário.",
                error = error.message,
            )
        } catch (error: Exception) {
            state.set(AgentEngineState.FAILED.ordinal)
            AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "Erro durante a execução: " + (error.message ?: error.javaClass.simpleName),
                error = error.message ?: error.javaClass.simpleName,
            )
        } finally {
            activeRunJob.compareAndSet(runJob, null)
        }
    }

    private suspend fun executeLoop(goal: String, initialContext: String): AgentEngineResult {
        val history = mutableListOf(AiToolMessage(role = "user", content = goal))
        val seenCallIds = mutableSetOf<String>()
        val tools = registry.definitions()
        val request = AiRequest(
            // The original user turn lives in history. Keeping prompt empty
            // prevents it from being appended again on every follow-up turn.
            prompt = "",
            systemInstruction = "Você é um agente de programação do NEXCODE Studio. " +
                "Use somente as ferramentas disponíveis e respeite as aprovações do usuário. " +
                "Nunca afirme que uma alteração foi aplicada se a ferramenta não confirmou o resultado.",
            context = initialContext.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty(),
        )

        for (turn in 1..maxTurns) {
            currentCoroutineContext().ensureActive()
            val response = provider.generateToolTurn(
                request = request,
                tools = tools,
                history = history.toList(),
            )
            currentCoroutineContext().ensureActive()

            if (response.toolCalls.isEmpty()) {
                return AgentEngineResult(
                    state = AgentEngineState.COMPLETED,
                    message = response.text,
                )
            }

            if (response.toolCalls.size > maxToolCallsPerTurn) {
                return AgentEngineResult(
                    state = AgentEngineState.FAILED,
                    message = "O provedor solicitou mais chamadas de ferramentas do que o limite permitido.",
                    toolCalls = response.toolCalls,
                    error = "Max tool calls per turn exceeded",
                )
            }

            val ids = response.toolCalls.map { it.id }
            val hasInvalidCall = response.toolCalls.any { call ->
                call.id.isBlank() ||
                    call.name.isBlank() ||
                    runCatching { JSONObject(call.argumentsJson) }.isFailure
            }
            if (hasInvalidCall || ids.distinct().size != ids.size || ids.any { it in seenCallIds }) {
                return AgentEngineResult(
                    state = AgentEngineState.FAILED,
                    message = "O provedor retornou chamadas de ferramentas inválidas ou com IDs repetidos.",
                    toolCalls = response.toolCalls,
                    error = "Invalid or duplicate tool-call ID/arguments",
                )
            }

            seenCallIds.addAll(ids)
            // Preserve the exact assistant tool-call message. Each following
            // tool message below answers one of these IDs, in original order.
            history += AiToolMessage(
                role = "assistant",
                content = response.text,
                toolCalls = response.toolCalls,
            )

            var remainingOutputChars = maxToolResultCharsPerTurn
            val results = mutableListOf<String>()

            for (call in response.toolCalls) {
                currentCoroutineContext().ensureActive()
                val registration = registry.find(call.name)
                val rawResult = if (registration == null) {
                    "Erro: ferramenta '" + call.name + "' não registrada; execução bloqueada."
                } else {
                    executeTool(call, registration)
                }
                currentCoroutineContext().ensureActive()

                val bounded = boundToolResult(rawResult, remainingOutputChars)
                remainingOutputChars = (remainingOutputChars - bounded.length).coerceAtLeast(0)
                results += bounded

                history += AiToolMessage(
                    role = "tool",
                    content = bounded,
                    toolCallId = call.id,
                    name = call.name,
                )
                onToolResult?.invoke(call.name, bounded)
            }

            onTurnComplete?.invoke(
                AgentEngineResult(
                    state = AgentEngineState.RUNNING,
                    message = response.text,
                    toolCalls = response.toolCalls,
                    toolResults = results,
                )
            )
        }

        return AgentEngineResult(
            state = AgentEngineState.FAILED,
            message = "O agente atingiu o limite de $maxTurns turnos sem produzir uma resposta final.",
            error = "Max turns reached",
        )
    }

    private suspend fun executeTool(
        call: AiToolCall,
        registration: ToolRegistration,
    ): String {
        // Only the explicit read-only allowlist bypasses confirmation.
        // New tools default to approval-required, even if their registry
        // metadata accidentally omits the flag.
        val readOnlyTool = call.name.lowercase() in READ_ONLY_TOOL_NAMES
        val requiresApproval = registration.requiresApproval ||
            registration.isDestructive ||
            !readOnlyTool

        if (requiresApproval) {
            state.set(AgentEngineState.WAITING_APPROVAL.ordinal)
            val approved = onApprovalRequest?.invoke(
                AgentApprovalRequest(
                    toolCall = call,
                    toolName = registration.name,
                    argumentsJson = call.argumentsJson,
                    requiresApproval = true,
                    isDestructive = registration.isDestructive || !readOnlyTool,
                )
            ) ?: false
            currentCoroutineContext().ensureActive()
            if (!approved) {
                state.set(AgentEngineState.RUNNING.ordinal)
                return "Operação '" + registration.name + "' não aprovada pelo usuário; nenhuma alteração foi aplicada."
            }
        }

        currentCoroutineContext().ensureActive()
        state.set(AgentEngineState.RUNNING.ordinal)
        val result = try {
            registration.execute(call.argumentsJson)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return "Erro: " + (error.message ?: error.javaClass.simpleName)
        }

        return when (result) {
            is ToolResult.Ok -> result.resultJson
            is ToolResult.Error -> "Erro: " + result.message
            is ToolResult.Failure -> {
                val failure = result.throwable
                if (failure is CancellationException) throw failure
                "Erro: " + (failure.message ?: failure.javaClass.simpleName)
            }
        }
    }

    private fun boundToolResult(result: String, remainingChars: Int): String {
        val limit = minOf(maxToolResultCharsPerCall, remainingChars)
        if (result.length <= limit) return result
        if (limit <= 0) return ""
        val marker = "\n[resultado truncado pelo limite do agente]"
        val contentLimit = (limit - marker.length).coerceAtLeast(0)
        return result.take(contentLimit) + marker.take(limit)
    }

    private companion object {
        // All registered tools require explicit approval unless they are
        // explicitly classified here as non-mutating. This avoids relying
        // on tool-name prefixes that a future mutating tool could bypass.
        val READ_ONLY_TOOL_NAMES = setOf("read_file", "list_files")
    }

    fun stop() {
        cancel()
    }
}
