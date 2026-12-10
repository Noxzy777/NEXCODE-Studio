package com.x4r.nexcode.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.x4r.nexcode.core.model.ChatMessage
import com.x4r.nexcode.core.model.MessageRole
import com.x4r.nexcode.core.providers.ChatSession
import com.x4r.nexcode.core.providers.ChatSessionStore
import com.x4r.nexcode.core.tools.SecretRedactor
import org.json.JSONArray
import org.json.JSONObject

/**
 * SharedPreferences-backed chat session store (org.json, no new dependency).
 * Sessions store messages only — never API keys. A session holds at most
 * [MAX_MESSAGES] messages; older ones are dropped on save.
 *
 * 0.9.9, H-03: message content (and the title, which is derived from the
 * first user message) is redacted with [SecretRedactor] BEFORE it is written
 * to disk, so a key/token pasted into the chat never lands in cleartext in
 * `nexcode_chat_sessions`. Sessions saved by 0.9.3 in cleartext are migrated
 * by [redactStoredSessions] (run once at startup): their stored messages are
 * rewritten redacted — the pre-0.9.9 cleartext bytes cannot be un-written
 * from flash, only overwritten, which is the same logical-wipe limitation
 * as any prefs deletion on this platform.
 */
class SharedPreferencesChatSessionStore(context: Context) : ChatSessionStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun listSessions(): List<ChatSession> {
        return prefs.getStringSet(SESSION_IDS, emptySet()).orEmpty()
            .mapNotNull { id -> loadSession(id) }
            .sortedByDescending { it.updatedAtMillis }
    }

    override fun saveSession(session: ChatSession) {
        // Defense in depth (H-03): the ViewModel already redacts the user
        // prompt before it reaches the state; the store redacts again so no
        // future caller can persist a secret in cleartext through this class.
        // Redaction is idempotent, so double-redacting is a no-op.
        val redacted = session.copy(
            title = SecretRedactor.redact(session.title),
            messages = session.messages.map { it.copy(content = SecretRedactor.redact(it.content)) }
        )
        val trimmed = redacted.copy(messages = redacted.messages.takeLast(MAX_MESSAGES))
        val json = JSONObject().apply {
            put("id", trimmed.id)
            put("providerId", trimmed.providerId)
            put("title", trimmed.title)
            put("updatedAtMillis", trimmed.updatedAtMillis)
            val messages = JSONArray()
            trimmed.messages.forEach { msg ->
                messages.put(JSONObject().apply {
                    put("role", msg.role.name)
                    put("content", msg.content)
                })
            }
            put("messages", messages)
        }
        val ids = prefs.getStringSet(SESSION_IDS, emptySet()).orEmpty().toMutableSet()
        ids += trimmed.id
        prefs.edit()
            .putStringSet(SESSION_IDS, ids)
            .putString(SESSION_PREFIX + trimmed.id, json.toString())
            .apply()
    }

    override fun deleteSession(id: String) {
        val ids = prefs.getStringSet(SESSION_IDS, emptySet()).orEmpty().toMutableSet()
        ids -= id
        prefs.edit().putStringSet(SESSION_IDS, ids).remove(SESSION_PREFIX + id).apply()
    }

    /**
     * One-time migration for sessions persisted in cleartext by 0.9.3
     * (0.9.9, H-03): rewrites every stored session with its messages (and
     * title) redacted. Returns the number of sessions rewritten; sessions
     * without any redactable content are left untouched.
     */
    fun redactStoredSessions(): Int {
        var rewritten = 0
        listSessions().forEach { session ->
            val redactedMessages = session.messages.map { it.copy(content = SecretRedactor.redact(it.content)) }
            val redactedTitle = SecretRedactor.redact(session.title)
            if (redactedMessages != session.messages || redactedTitle != session.title) {
                saveSession(session.copy(title = redactedTitle, messages = redactedMessages))
                rewritten++
            }
        }
        return rewritten
    }

    override fun loadSession(id: String): ChatSession? {
        val raw = prefs.getString(SESSION_PREFIX + id, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val messages = mutableListOf<ChatMessage>()
            val array = json.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                messages += ChatMessage(
                    MessageRole.valueOf(item.optString("role", MessageRole.SYSTEM.name)),
                    item.optString("content", "")
                )
            }
            ChatSession(
                id = json.optString("id", id),
                providerId = if (json.isNull("providerId")) null else json.optString("providerId"),
                title = json.optString("title", "Conversa"),
                messages = messages,
                updatedAtMillis = json.optLong("updatedAtMillis", 0L)
            )
        }.getOrNull()
    }

    companion object {
        const val PREFS_NAME = "nexcode_chat_sessions"
        const val SESSION_IDS = "session_ids"
        const val SESSION_PREFIX = "session:"
        const val MAX_MESSAGES = 200
    }
}
