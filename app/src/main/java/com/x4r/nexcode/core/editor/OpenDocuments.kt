package com.x4r.nexcode.core.editor

import java.security.MessageDigest

/**
 * One open file in the editor, as pure state. No Android classes, no I/O:
 * the caller (ViewModel / repository) loads the bytes and supplies the
 * fields; this class only tracks content vs. saved content and identity.
 *
 * [contentSha256] is the SHA-256 hex of [content] at open time (or at the
 * last save); [updateContent] recomputes it. [isDirty] is derived from
 * [content] vs [savedContent] and is the source of truth for the "unsaved
 * changes" dot — the hash is informational / for external sync checks.
 */
data class OpenDocument(
    val documentId: String,
    val name: String,
    val content: String,
    val savedContent: String,
    val contentSha256: String,
    val canWrite: Boolean,
    val lastModifiedMillis: Long,
    val sizeBytes: Long
) {
    /** True when the in-memory content differs from the last saved content. */
    val isDirty: Boolean get() = content != savedContent

    companion object {
        /** SHA-256 hex of [text] as UTF-8. */
        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Pure in-memory tab strip state: which documents are open, their order,
 * and which one is active. The ViewModel owns one instance and calls these
 * methods from UI events; persistence (saving files) stays outside.
 *
 * Tab order is opening order. Closing the active tab activates the most
 * recently opened remaining tab (or none when the strip becomes empty).
 */
class DocumentTabs {

    private val tabsById = LinkedHashMap<String, OpenDocument>()
    private var activeId: String? = null

    /** The active document, or null when no tab is open. */
    val active: OpenDocument? get() = activeId?.let { tabsById[it] }

    /** Open tabs in opening order. */
    val tabs: List<OpenDocument> get() = tabsById.values.toList()

    val size: Int get() = tabsById.size

    fun isOpen(documentId: String): Boolean = documentId in tabsById

    fun get(documentId: String): OpenDocument? = tabsById[documentId]

    /** Opens [doc] (replacing any tab with the same id) and makes it active. */
    fun open(doc: OpenDocument) {
        tabsById[doc.documentId] = doc
        activeId = doc.documentId
    }

    /**
     * Closes the tab, returning the removed document or null when there was
     * no such tab. If the closed tab was active, the most recently opened
     * remaining tab becomes active.
     */
    fun close(documentId: String): OpenDocument? {
        val removed = tabsById.remove(documentId) ?: return null
        if (activeId == documentId) {
            activeId = tabsById.keys.lastOrNull()
        }
        return removed
    }

    /** Makes the tab active. No-op when the id is not open. */
    fun setActive(documentId: String) {
        if (documentId in tabsById) activeId = documentId
    }

    /**
     * Replaces the content of an open tab (typing), refreshing its hash,
     * size and modification time. No-op when the id is not open.
     * The saved content is untouched, so [OpenDocument.isDirty] flips to
     * true as soon as the content diverges from the saved version.
     */
    fun updateContent(documentId: String, content: String) {
        val current = tabsById[documentId] ?: return
        if (current.content == content) return
        tabsById[documentId] = current.copy(
            content = content,
            contentSha256 = OpenDocument.sha256Hex(content),
            lastModifiedMillis = System.currentTimeMillis(),
            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
        )
    }

    /**
     * Marks the tab as saved: the current content becomes the saved content
     * (dirty flag clears). No-op when the id is not open.
     */
    fun markSaved(
        documentId: String,
        lastModifiedMillis: Long? = null,
        sizeBytes: Long? = null
    ) {
        val current = tabsById[documentId] ?: return
        tabsById[documentId] = current.copy(
            savedContent = current.content,
            contentSha256 = OpenDocument.sha256Hex(current.content),
            lastModifiedMillis = lastModifiedMillis ?: current.lastModifiedMillis,
            sizeBytes = sizeBytes ?: current.content.toByteArray(Charsets.UTF_8).size.toLong()
        )
    }

    fun isDirty(documentId: String): Boolean =
        tabsById[documentId]?.isDirty ?: false

    fun closeAll() {
        tabsById.clear()
        activeId = null
    }
}
