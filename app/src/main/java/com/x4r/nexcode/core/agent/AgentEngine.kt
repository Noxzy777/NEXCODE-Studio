package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.AiToolCall
import com.x4r.nexcode.core.ai.AiToolMessage
import com.x4r.nexcode.core.ai.ToolCallingAiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicBoolean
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
) {
    private val state = AtomicReference(AgentEngineState.IDLE)
    private val running = AtomicBoolean(false)
    private val cancellationRequested = AtomicBoolean(false)

    @Volatile
    private var runJob: Job? = null

    @Volatile
    private var onApprovalRequest: (suspend (AgentApprovalRequest) -> Boolean)? = null

    @Volatile
    private var onToolResult: ((String, String) -> Unit)? = null

    @Volatile
    private var onTurnComplete: ((AgentEngineResult) -> Unit)? = null

    init {
        require(maxTurns in 1..30) { "O limite de turnos deve ficar entre 1 e 30." }
        require(maxToolCallsPerTurn in 1..10) { "O limite de chamadas por turno deve ficar entre 1 e 10." }
    }

    val currentState: AgentEngineState
        get() = state.get()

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
     * Cancels the coroutine that owns [run]. The engine deliberately does not
     * create a detached Job: provider calls, approvals and tools all remain
     * children of the caller's structured coroutine.
     */
    fun cancel() {
        cancellationRequested.set(true)
        state.set(AgentEngineState.CANCELLED)
        runJob?.cancel(CancellationException("Execução do agente cancelada pelo usuário."))
    }

    suspend fun run(goal: String, initialContext: String): AgentEngineResult {
        if (!running.compareAndSet(false, true)) {
            return AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "Agente já está em execução.",
                error = "Agent already running",
            )
        }

        cancellationRequested.set(false)
        val callerJob = currentCoroutineContext()[Job]
        runJob = callerJob
        if (cancellationRequested.get()) {
            callerJob?.cancel(CancellationException("Execução do agente cancelada pelo usuário."))
        }
        state.set(AgentEngineState.RUNNING)

        return try {
            require(goal.isNotBlank()) { "A tarefa do agente não pode ficar vazia." }

            val history = mutableListOf(
                AiToolMessage(role = "user", content = goal)
            )
            val allCalls = mutableListOf<AiToolCall>()
            val allResults = mutableListOf<String>()
            val seenCallIds = mutableSetOf<String>()
            var totalToolResultChars = 0
            val definitions = registry.definitions()

            require(definitions.isNotEmpty()) { "Nenhuma ferramenta está disponível para o agente." }

            for (turn in 1..maxTurns) {
                currentCoroutineContext().ensureActive()
                state.set(AgentEngineState.RUNNING)

                val response = provider.generateToolTurn(
                    request = AiRequest(
                        prompt = "",
                        systemInstruction = "Você é o agente de programação do NEXCODE Studio. " +
                            "Trabalhe somente no workspace selecionado e use as ferramentas disponibilizadas. " +
                            "Nunca alegue que uma operação foi feita sem receber o resultado da ferramenta. " +
                            "Peça aprovação antes de qualquer alteração.",
                        context = if (initialContext.isBlank()) emptyList() else listOf(initialContext),
                    ),
                    tools = definitions,
                    history = history,
                )

                currentCoroutineContext().ensureActive()
                if (response.toolCalls.isEmpty()) {
                    state.set(AgentEngineState.COMPLETED)
                    return AgentEngineResult(
                        state = AgentEngineState.COMPLETED,
                        message = response.text,
                        toolCalls = allCalls.toList(),
                        toolResults = allResults.toList(),
                    )
                }

                response.toolCalls.forEach { call ->
                    require(call.id.isNotBlank() && seenCallIds.add(call.id)) {
                        "O provedor retornou um ID de chamada de ferramenta vazio ou duplicado."
                    }
                    require(call.name.isNotBlank()) {
                        "O provedor retornou uma chamada de ferramenta sem nome."
                    }
                }

                // Keep the assistant message and every matching tool result.
                // OpenAI-compatible APIs require this exact call-id round trip.
                history += AiToolMessage(
                    role = "assistant",
                    content = response.text,
                    toolCalls = response.toolCalls,
                )

                val turnResults = mutableListOf<String>()
                for ((index, call) in response.toolCalls.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    allCalls += call

                    val rawResult = when {
                        index >= maxToolCallsPerTurn ->
                            "Bloqueado: o limite de $maxToolCallsPerTurn chamadas por turno foi atingido."
                        call.argumentsJson.length > MAX_TOOL_ARGUMENT_CHARS ->
                            "Bloqueado: os argumentos desta chamada excedem o limite de revisão de $MAX_TOOL_ARGUMENT_CHARS caracteres."
                        totalToolResultChars >= MAX_TOTAL_TOOL_RESULT_CHARS ->
                            "Bloqueado: o limite total de saída das ferramentas foi atingido; nenhuma nova ferramenta foi executada."
                        else -> executeApprovedCall(call)
                    }
                    val remainingBudget = (MAX_TOTAL_TOOL_RESULT_CHARS - totalToolResultChars).coerceAtLeast(0)
                    val resultLimit = minOf(MAX_TOOL_RESULT_CHARS, remainingBudget)
                    val resultText = when {
                        resultLimit == 0 -> "Bloqueado: limite total de saída das ferramentas atingido."
                        rawResult.length <= resultLimit -> rawResult
                        resultLimit > TRUNCATION_NOTICE.length ->
                            rawResult.take(resultLimit - TRUNCATION_NOTICE.length) + TRUNCATION_NOTICE
                        else -> rawResult.take(resultLimit)
                    }
                    totalToolResultChars += resultText.length

                    turnResults += resultText
                    allResults += resultText
                    history += AiToolMessage(
                        role = "tool",
                        content = resultText,
                        toolCallId = call.id,
                        name = call.name,
                    )
                    onToolResult?.invoke(call.name, resultText)
                }

                state.set(AgentEngineState.RUNNING)
                onTurnComplete?.invoke(
                    AgentEngineResult(
                        state = AgentEngineState.RUNNING,
                        message = response.text,
                        toolCalls = response.toolCalls,
                        toolResults = turnResults,
                    )
                )
            }

            state.set(AgentEngineState.FAILED)
            AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "O agente atingiu o limite de $maxTurns turnos sem concluir a tarefa.",
                toolCalls = allCalls.toList(),
                toolResults = allResults.toList(),
                error = "Max turns reached",
            )
        } catch (error: CancellationException) {
            state.set(AgentEngineState.CANCELLED)
            throw error
        } catch (error: Exception) {
            state.set(AgentEngineState.FAILED)
            AgentEngineResult(
                state = AgentEngineState.FAILED,
                message = "Erro durante a execução: ${error.message ?: error::class.simpleName}",
                error = error.message,
            )
        } finally {
            if (runJob === callerJob) runJob = null
            running.set(false)
            if (state.get() == AgentEngineState.RUNNING || state.get() == AgentEngineState.WAITING_APPROVAL) {
                state.set(AgentEngineState.IDLE)
            }
        }
    }

    private suspend fun executeApprovedCall(call: AiToolCall): String {
        val registration = registry.find(call.name)
            ?: return "Erro: ferramenta '${call.name}' não está registrada."

        val requiresExplicitApproval = registration.requiresApproval ||
            call.name in MUTATING_TOOL_NAMES
        if (requiresExplicitApproval) {
            state.set(AgentEngineState.WAITING_APPROVAL)
            val approval = onApprovalRequest?.invoke(
                AgentApprovalRequest(
                    toolCall = call,
                    toolName = registration.name,
                    argumentsJson = call.argumentsJson,
                    requiresApproval = true,
                    isDestructive = registration.isDestructive || call.name in MUTATING_TOOL_NAMES,
                )
            ) ?: false

            currentCoroutineContext().ensureActive()
            if (!approval) return "Operação '${registration.name}' recusada ou não aprovada pelo usuário."
        }

        state.set(AgentEngineState.RUNNING)
        currentCoroutineContext().ensureActive()
        val result = registration.execute(call.argumentsJson)
        currentCoroutineContext().ensureActive()

        return when (result) {
            is ToolResult.Ok -> result.resultJson
            is ToolResult.Error -> "Erro: ${result.message}"
            is ToolResult.Failure -> "Erro: ${result.throwable.message ?: result.throwable::class.simpleName}"
        }
    }

    fun stop() = cancel()

    private companion object {
        const val MAX_TOOL_ARGUMENT_CHARS = 64_000
        const val MAX_TOOL_RESULT_CHARS = 10_000
        const val MAX_TOTAL_TOOL_RESULT_CHARS = 64_000
        const val TRUNCATION_NOTICE = "\n[resultado truncado pelo limite de contexto do agente]"
        val MUTATING_TOOL_NAMES = setOf("write_file", "create_directory", "rename_file", "delete_file")
    }
}
