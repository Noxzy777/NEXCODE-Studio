package com.x4r.nexcode.core.ai

import com.x4r.nexcode.core.providers.ProviderConfig
import com.x4r.nexcode.core.providers.ProviderKind
import com.x4r.nexcode.core.tools.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Streaming AI provider over plain HttpURLConnection (no new dependencies).
 *
 * - OpenAI / OpenAI-compatible: POST {baseUrl}/chat/completions, SSE `data: {...}`
 *   chunks with `choices[0].delta.content`.
 * - Anthropic: POST {baseUrl}/messages with `x-api-key` + `anthropic-version`,
 *   SSE `content_block_delta` events.
 * - Ollama: POST {baseUrl}/chat with `"stream": true`, newline-delimited JSON
 *   `message.content` chunks (OpenAI-compatible path also works when Ollama is
 *   reached through its /v1 endpoint).
 *
 * Cancellation: the coroutine is checked between chunks; cancelling the caller's
 * job aborts the read and disconnects. API keys come from the caller (Keystore
 * vault) and are never logged; every response body is passed through
 * SecretRedactor by the caller before it reaches the chat UI.
 */
class HttpAiProvider(
    private val config: ProviderConfig,
    private val apiKey: String? = null
) : StreamingAiProvider, ToolCallingAiProvider {

    override val id: String get() = config.id
    override val displayName: String get() = config.displayName

    override suspend fun generate(request: AiRequest): AiResponse {
        val sb = StringBuilder()
        stream(request) { sb.append(it) }
        return AiResponse(text = SecretRedactor.redact(sb.toString()), model = config.model)
    }

    override suspend fun stream(request: AiRequest, onChunk: (String) -> Unit) = withContext(Dispatchers.IO) {
        config.validate()?.let { throw IllegalArgumentException(it) }
        if (config.kind != ProviderKind.OLLAMA && apiKey.isNullOrBlank()) {
            throw IllegalStateException("A chave de API deste provedor não está disponível no armazenamento seguro.")
        }
        // 0.9.9 (coordenador, segunda auditoria M-01): a provider (or a
        // MITM on a custom host) could otherwise stream forever and grow
        // the response without bound until the app OOMs — the per-read
        // timeout (120 s) does not bound total time or total size. Cap the
        // accumulated response and the total wall-clock time of one stream.
        // The cap is enforced here, at the provider boundary, so both
        // stream() callers and generate() are covered; the guarded callback
        // throws a plain IllegalStateException (never swallowed: every
        // onChunk call site below runs OUTSIDE its runCatching).
        var receivedChars = 0
        val guarded: (String) -> Unit = { chunk ->
            receivedChars += chunk.length
            if (receivedChars > MAX_RESPONSE_CHARS) {
                throw IllegalStateException(
                    "A resposta do provedor excedeu o limite de $MAX_RESPONSE_CHARS caracteres e foi interrompida."
                )
            }
            onChunk(chunk)
        }
        try {
            withTimeout(MAX_STREAM_TOTAL_MS) {
                when (config.kind) {
                    ProviderKind.ANTHROPIC -> streamAnthropic(request, guarded)
                    ProviderKind.OLLAMA -> streamOllama(request, guarded)
                    else -> streamOpenAiCompatible(request, guarded)
                }
            }
        } catch (error: TimeoutCancellationException) {
            throw IllegalStateException(
                "A resposta do provedor excedeu o tempo máximo de ${MAX_STREAM_TOTAL_MS / 1000} segundos e foi interrompida."
            )
        }
    }

    /**
     * Non-streaming native function-call turn for OpenAI Chat Completions
     * compatible endpoints. This method does not execute returned calls;
     * the agent host must validate names/arguments, apply permission checks,
     * execute one tool, and append its result to the conversation history.
     *
     * Anthropic's native tool-use content blocks and Ollama's native /api/chat
     * shape are not wired in this release. Ollama is supported here only when
     * configured through its OpenAI-compatible /v1 endpoint.
     */
    override val supportsToolCalling: Boolean
        get() = config.kind == ProviderKind.OPENAI ||
            config.kind == ProviderKind.OPENAI_COMPATIBLE ||
            (config.kind == ProviderKind.OLLAMA && config.baseUrl.trimEnd('/').endsWith("/v1"))

    @OptIn(InternalCoroutinesApi::class)
    override suspend fun generateToolTurn(
        request: AiRequest,
        tools: List<AiToolDefinition>,
        history: List<AiToolMessage>
    ): AiToolTurnResponse = withContext(Dispatchers.IO) {
        config.validate()?.let { throw IllegalArgumentException(it) }
        check(supportsToolCalling) {
            "Chamadas nativas de ferramentas ainda não estão disponíveis para " + config.displayName +
                ". Use OpenAI, OpenAI-compatível ou Ollama pelo endpoint /v1."
        }
        if (config.kind != ProviderKind.OLLAMA && apiKey.isNullOrBlank()) {
            throw IllegalStateException("A chave de API deste provedor não está disponível no armazenamento seguro.")
        }
        require(tools.isNotEmpty()) { "Nenhuma ferramenta foi registrada para o agente." }

        try {
            withTimeout(MAX_TOOL_REQUEST_TOTAL_MS) {
                val body = OpenAiToolProtocol.buildRequestBody(config.model, request, tools, history)
                val connection = openConnection(config.baseUrl.trimEnd('/') + "/chat/completions")
                // HttpURLConnection reads are blocking. Disconnect the socket
                // when this coroutine is cancelled or the total request times out.
                val cancellationHandle = currentCoroutineContext()[Job]
                    ?.invokeOnCompletion(
                        onCancelling = true,
                        invokeImmediately = true
                    ) { cause ->
                        if (cause != null) connection.disconnect()
                    }
                try {
                    connection.setRequestProperty("Accept", "application/json")
                    if (apiKey != null) connection.setRequestProperty("Authorization", "Bearer $apiKey")
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    currentCoroutineContext().ensureActive()
                    val status = connection.responseCode
                    if (status !in 200..299) {
                        val detail = readErrorBody(connection)?.let { " " + SecretRedactor.redact(it) }.orEmpty()
                        throw IllegalStateException("HTTP $status do provedor " + config.displayName + "." + detail)
                    }
                    val response = StringBuilder()
                    connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val buffer = CharArray(4_096)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = reader.read(buffer)
                            if (count < 0) break
                            if (response.length + count > MAX_TOOL_RESPONSE_CHARS) {
                                throw IllegalStateException("A resposta de chamadas de ferramentas excedeu o limite permitido e foi interrompida.")
                            }
                            response.append(buffer, 0, count)
                        }
                    }
                    OpenAiToolProtocol.parseResponse(response.toString())
                } finally {
                    cancellationHandle?.dispose()
                    connection.disconnect()
                }
            }
        } catch (error: TimeoutCancellationException) {
            throw IllegalStateException(
                "A chamada de ferramenta excedeu o limite de ${MAX_TOOL_REQUEST_TOTAL_MS / 1000} segundos."
            )
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        val parsed = URL(url)
        require(parsed.protocol.equals("https", ignoreCase = true) || parsed.protocol.equals("http", ignoreCase = true)) {
            "Protocolo de rede não suportado pelo provedor."
        }
        val connection = parsed.openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 30_000
        connection.readTimeout = 120_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "text/event-stream")
        return connection
    }

    private suspend fun streamOpenAiCompatible(request: AiRequest, onChunk: (String) -> Unit) {
        val body = JSONObject().apply {
            put("model", config.model)
            put("stream", true)
            val messages = JSONArray()
            request.systemInstruction?.let {
                messages.put(JSONObject().apply { put("role", "system"); put("content", it) })
            }
            request.context.forEach { ctx ->
                messages.put(JSONObject().apply { put("role", "system"); put("content", ctx) })
            }
            messages.put(JSONObject().apply { put("role", "user"); put("content", request.prompt) })
            put("messages", messages)
        }
        val connection = openConnection(config.baseUrl.trimEnd('/') + "/chat/completions")
        try {
            if (apiKey != null) connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            readSse(connection) { data ->
                if (data == "[DONE]") return@readSse
                // M-01: onChunk runs outside the runCatching so the provider
                // cap guard can abort the stream (a throw inside runCatching
                // would be swallowed and the stream would run forever).
                var delta = ""
                runCatching {
                    val choice = JSONObject(data).optJSONArray("choices")?.optJSONObject(0) ?: return@runCatching
                    delta = choice.optJSONObject("delta")?.optString("content")
                        ?: choice.optJSONObject("message")?.optString("content")
                        ?: ""
                }
                if (delta.isNotEmpty()) onChunk(delta)
            }
        } finally { connection.disconnect() }
    }

    private suspend fun streamAnthropic(request: AiRequest, onChunk: (String) -> Unit) {
        val body = JSONObject().apply {
            put("model", config.model)
            put("max_tokens", 4096)
            put("stream", true)
            val system = buildString {
                request.systemInstruction?.let { append(it).append("\n") }
                request.context.forEach { append(it).append("\n") }
            }.trim()
            if (system.isNotEmpty()) put("system", system)
            put("messages", JSONArray().put(JSONObject().apply { put("role", "user"); put("content", request.prompt) }))
        }
        val connection = openConnection(config.baseUrl.trimEnd('/') + "/messages")
        try {
            if (apiKey != null) connection.setRequestProperty("x-api-key", apiKey)
            connection.setRequestProperty("anthropic-version", "2023-06-01")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            readSse(connection) { data ->
                // M-01: onChunk runs outside the runCatching (see above).
                var text = ""
                runCatching {
                    val obj = JSONObject(data)
                    if (obj.optString("type") == "content_block_delta") {
                        text = obj.optJSONObject("delta")?.optString("text").orEmpty()
                    }
                }
                if (text.isNotEmpty()) onChunk(text)
            }
        } finally { connection.disconnect() }
    }

    private suspend fun streamOllama(request: AiRequest, onChunk: (String) -> Unit) {
        val body = JSONObject().apply {
            put("model", config.model)
            put("stream", true)
            val messages = JSONArray()
            request.systemInstruction?.let {
                messages.put(JSONObject().apply { put("role", "system"); put("content", it) })
            }
            request.context.forEach { ctx ->
                messages.put(JSONObject().apply { put("role", "system"); put("content", ctx) })
            }
            messages.put(JSONObject().apply { put("role", "user"); put("content", request.prompt) })
            put("messages", messages)
        }
        val base = config.baseUrl.trimEnd('/')
        // Ollama's native endpoint is /api/chat; its OpenAI-compatible surface is /v1/chat/completions.
        val url = if (base.endsWith("/v1")) "$base/chat/completions" else "$base/api/chat"
        val connection = openConnection(url)
        try {
            if (base.endsWith("/v1") && apiKey != null) connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val responseCode = connection.responseCode
            check(responseCode in 200..299) {
                val errorBody = readErrorBody(connection)
                "HTTP $responseCode do provedor ${config.displayName}.${errorBody?.let { " ${SecretRedactor.redact(it)}" } ?: ""}"
            }
            val reader = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8))
            reader.useLines { lines ->
                for (line in lines) {
                    currentCoroutineContext().ensureActive()
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    // M-01: onChunk runs outside the runCatching (see above).
                    var text = ""
                    runCatching {
                        val obj = JSONObject(trimmed.removePrefix("data:").trim())
                        text = obj.optJSONObject("message")?.optString("content")
                            ?: obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content")
                            ?: obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                            ?: ""
                    }
                    if (text.isNotEmpty()) onChunk(text)
                }
            }
        } finally { connection.disconnect() }
    }

    /** Reads an SSE stream, invoking [onData] per `data:` line. Throws on non-2xx. */
    private fun readErrorBody(connection: HttpURLConnection): String? = runCatching {
        val stream = connection.errorStream ?: return@runCatching null
        stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val result = StringBuilder()
            val buffer = CharArray(128)
            while (result.length < MAX_ERROR_CHARS) {
                val count = reader.read(buffer, 0, minOf(buffer.size, MAX_ERROR_CHARS - result.length))
                if (count < 0) break
                if (count > 0) result.append(buffer, 0, count)
            }
            result.toString()
        }
    }.getOrNull()

    private suspend fun readSse(connection: HttpURLConnection, onData: (String) -> Unit) {
        check(connection.responseCode in 200..299) {
            val errorBody = readErrorBody(connection)
            "HTTP ${connection.responseCode} do provedor ${config.displayName}.${errorBody?.let { " ${SecretRedactor.redact(it)}" } ?: ""}"
        }
        val reader = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8))
        reader.useLines { lines ->
            for (line in lines) {
                currentCoroutineContext().ensureActive()
                if (line.startsWith("data:")) onData(line.removePrefix("data:").trim())
            }
        }
    }

    private companion object {
        const val MAX_ERROR_CHARS = 400

        /**
         * M-01: bounds for one streamed provider response. 200 000 chars is
         * ~50k tokens — far above any legitimate IDE-assistant answer
         * (Anthropic is requested with max_tokens=4096) and far below
         * anything that threatens memory. 10 minutes total bounds a
         * slow-drip stream the 120 s per-read timeout cannot bound; a
         * stalled read can still delay the timeout by up to one readTimeout.
         */
        const val MAX_RESPONSE_CHARS = 200_000
        const val MAX_TOOL_RESPONSE_CHARS = 200_000
        const val MAX_TOOL_REQUEST_TOTAL_MS = 180_000L
        const val MAX_STREAM_TOTAL_MS = 600_000L
    }
}
