package com.x4r.nexcode.core.ai

/** Contract for remote or on-device AI providers. No provider is connected in MVP 0.2.0. */
interface AiProvider {
    val id: String
    val displayName: String

    suspend fun generate(request: AiRequest): AiResponse
}

/**
 * Providers that can stream tokens as they arrive. [onChunk] is invoked on the
 * calling coroutine; cancelling the caller's job aborts the stream.
 * The default implementation buffers the whole response via [generate].
 */
interface StreamingAiProvider : AiProvider {
    suspend fun stream(request: AiRequest, onChunk: (String) -> Unit) {
        val response = generate(request)
        if (response.text.isNotEmpty()) onChunk(response.text)
    }
}

data class AiRequest(
    val prompt: String,
    val systemInstruction: String? = null,
    val context: List<String> = emptyList()
)

data class AiResponse(
    val text: String,
    val model: String? = null
)
