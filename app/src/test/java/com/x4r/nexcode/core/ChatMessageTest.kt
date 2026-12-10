package com.x4r.nexcode.core

import com.x4r.nexcode.core.model.ChatMessage
import com.x4r.nexcode.core.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMessageTest {
    @Test
    fun messageKeepsRoleAndContent() {
        val message = ChatMessage(MessageRole.USER, "Build this project")
        assertEquals(MessageRole.USER, message.role)
        assertEquals("Build this project", message.content)
    }
}
