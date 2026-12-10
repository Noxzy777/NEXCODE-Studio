package com.x4r.nexcode.core.model

enum class MessageRole { USER, ASSISTANT, SYSTEM }

data class ChatMessage(
    val role: MessageRole,
    val content: String
)
