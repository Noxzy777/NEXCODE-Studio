package com.x4r.nexcode.core.ai

import org.json.JSONArray
import org.json.JSONObject

/**
 * A function the model may request during a coding-agent turn.
 *
 * [parametersJson] must be a JSON Schema object. It is kept as text at the
 * boundary so callers can build schemas without sharing mutable JSON objects.
 */
data class AiToolDefinition(
    val name: String,
    val description: String,
    val parametersJson: String
) {
    init {
        require(name.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Nome de ferramenta inválido." }
        require(description.isNotBlank()) { "A descrição da ferramenta não pode ficar vazia." }
        require(JSONObject(parametersJson).optString("type") == "object") {
            "O schema da ferramenta precisa ser um objeto JSON Schema."
        }
    }
}

/** A tool invocation returned by a provider. Arguments are an object encoded as JSON. */
data class AiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

/**
 * One message in a tool-calling conversation.
 *
 * Roles are intentionally restricted to user, assistant and tool. A tool
 * result must carry the id of the call it answers.
 */
data class AiToolMessage(
    val role: String,
    val content: String = "",
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolCallId: String? = null,
    val name: String? = null
) {
    init {
        require(role in setOf("user", "assistant", "tool", "system")) { "Papel de mensagem de ferramenta inválido." }
        if (role == "tool") require(!toolCallId.isNullOrBlank()) {
            "Uma resposta de ferramenta precisa identificar a chamada correspondente."
        }
        if (role != "assistant") require(toolCalls.isEmpty()) {
            "Somente mensagens do assistant podem conter chamadas de ferramentas."
        }
    }
}

data class AiToolTurnResponse(
    val text: String,
    val toolCalls: List<AiToolCall>,
    val finishReason: String?
) {
    val requestsTools: Boolean get() = toolCalls.isNotEmpty()
}

/** Implemented by providers that support native model-to-tool calls. */
interface ToolCallingAiProvider {
    /** Whether this configured provider can execute the native tool-call protocol. */
    val supportsToolCalling: Boolean

    suspend fun generateToolTurn(
        request: AiRequest,
        tools: List<AiToolDefinition>,
        history: List<AiToolMessage> = emptyList()
    ): AiToolTurnResponse
}

/**
 * OpenAI Chat Completions-compatible request/response codec.
 *
 * This is deliberately only the protocol codec. It does not execute tools,
 * authorize writes, or provide a workspace boundary.
 */
object OpenAiToolProtocol {
    fun buildRequestBody(
        model: String,
        request: AiRequest,
        tools: List<AiToolDefinition>,
        history: List<AiToolMessage> = emptyList()
    ): JSONObject {
        require(model.isNotBlank()) { "Modelo não informado." }
        require(tools.isNotEmpty()) { "Pelo menos uma ferramenta precisa ser informada." }
        require(tools.map { it.name }.distinct().size == tools.size) { "Há nomes de ferramentas duplicados." }

        val messages = JSONArray()
        request.systemInstruction?.takeIf { it.isNotBlank() }?.let {
            messages.put(JSONObject().put("role", "system").put("content", it))
        }
        request.context.filter { it.isNotBlank() }.forEach {
            messages.put(JSONObject().put("role", "system").put("content", it))
        }
        history.forEach { message ->
            when (message.role) {
                "system" -> messages.put(JSONObject().put("role", "system").put("content", message.content))
                "user" -> messages.put(JSONObject().put("role", "user").put("content", message.content))
                "assistant" -> {
                    val item = JSONObject().put("role", "assistant")
                    item.put("content", message.content.ifEmpty { JSONObject.NULL })
                    if (message.toolCalls.isNotEmpty()) {
                        item.put("tool_calls", JSONArray().apply {
                            message.toolCalls.forEach { call ->
                                put(JSONObject()
                                    .put("id", call.id)
                                    .put("type", "function")
                                    .put("function", JSONObject()
                                        .put("name", call.name)
                                        .put("arguments", JSONObject(call.argumentsJson).toString())))
                            }
                        })
                    }
                    messages.put(item)
                }
                "tool" -> {
                    val item = JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", requireNotNull(message.toolCallId))
                        .put("content", message.content)
                    message.name?.takeIf { it.isNotBlank() }?.let { item.put("name", it) }
                    messages.put(item)
                }
            }
        }
        request.prompt.takeIf { it.isNotBlank() }?.let {
            messages.put(JSONObject().put("role", "user").put("content", it))
        }

        val toolArray = JSONArray().apply {
            tools.forEach { tool ->
                put(JSONObject()
                    .put("type", "function")
                    .put("function", JSONObject()
                        .put("name", tool.name)
                        .put("description", tool.description)
                        .put("parameters", JSONObject(tool.parametersJson))))
            }
        }
        return JSONObject()
            .put("model", model)
            .put("stream", false)
            .put("messages", messages)
            .put("tools", toolArray)
            .put("tool_choice", "auto")
    }

    /** Parses a non-streaming Chat Completions response and validates every argument object. */
    fun parseResponse(raw: String): AiToolTurnResponse {
        require(raw.isNotBlank()) { "Resposta vazia do provedor." }
        val root = JSONObject(raw)
        val choices = root.optJSONArray("choices")
            ?: throw IllegalArgumentException("Resposta do provedor sem choices.")
        val choice = choices.optJSONObject(0)
            ?: throw IllegalArgumentException("Resposta do provedor sem a primeira choice.")
        val message = choice.optJSONObject("message")
            ?: throw IllegalArgumentException("Resposta do provedor sem message.")
        val text = message.opt("content").let { value ->
            if (value == null || value == JSONObject.NULL) "" else value.toString()
        }
        val calls = mutableListOf<AiToolCall>()
        val rawCalls = message.optJSONArray("tool_calls") ?: JSONArray()
        for (index in 0 until rawCalls.length()) {
            val item = rawCalls.optJSONObject(index)
                ?: throw IllegalArgumentException("Chamada de ferramenta inválida na posição $index.")
            val function = item.optJSONObject("function")
                ?: throw IllegalArgumentException("Chamada de ferramenta sem function na posição $index.")
            val id = item.optString("id")
            val name = function.optString("name")
            val arguments = function.optString("arguments")
            require(id.isNotBlank() && name.isNotBlank()) {
                "Chamada de ferramenta sem id ou nome."
            }
            val parsedArguments = JSONObject(arguments)
            calls += AiToolCall(id, name, parsedArguments.toString())
        }
        return AiToolTurnResponse(
            text = text,
            toolCalls = calls,
            finishReason = choice.optString("finish_reason").takeIf { it.isNotBlank() && it != "null" }
        )
    }
}
