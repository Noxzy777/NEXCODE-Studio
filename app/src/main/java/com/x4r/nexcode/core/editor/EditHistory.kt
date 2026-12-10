package com.x4r.nexcode.core.editor

/**
 * One snapshot of the editor's text plus caret/selection.
 *
 * [selectionStart] / [selectionEnd] are offsets into [text]; when they are
 * equal the selection is a plain caret. Offsets are clamped to the text
 * length on construction so a stale selection can never point past the end.
 */
data class EditState(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
) {
    init {
        require(selectionStart in 0..text.length) {
            "selectionStart $selectionStart out of range for text of length ${text.length}"
        }
        require(selectionEnd in 0..text.length) {
            "selectionEnd $selectionEnd out of range for text of length ${text.length}"
        }
        require(selectionStart <= selectionEnd) {
            "selectionStart ($selectionStart) must be <= selectionEnd ($selectionEnd)"
        }
    }
}

/**
 * Bounded undo/redo history for the editor.
 *
 * Pure Kotlin: no Android classes, no coroutines. The caller (ViewModel)
 * pushes a snapshot after each edit and applies the [EditState] returned by
 * [undo]/[redo] to the text field. Time comes from [clock] so unit tests can
 * control it; defaults to the wall clock.
 *
 * Coalescing: consecutive [push] calls less than [coalesceWindowMs] apart
 * that only APPEND text at the end of the previous snapshot (i.e. the new
 * text starts with the old text and the caret sits at the very end) are
 * merged into a single entry. This turns a typing run into one undo step
 * instead of one step per keystroke. Any other kind of edit (deletion,
 * paste in the middle, selection change, a pause longer than the window)
 * starts a new entry.
 *
 * Bound: at most [maxEntries] entries are kept; the oldest entry is dropped
 * when the limit is exceeded.
 */
class EditHistory(
    private val maxEntries: Int = 100,
    private val coalesceWindowMs: Long = 1500L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be >= 1, was $maxEntries" }
        require(coalesceWindowMs >= 0) { "coalesceWindowMs must be >= 0" }
    }

    private val entries = ArrayList<EditState>()
    private var index = -1 // Index of the current entry in [entries]; -1 = empty.
    private var lastPushMillis: Long = Long.MIN_VALUE

    val canUndo: Boolean get() = index > 0
    val canRedo: Boolean get() = index >= 0 && index < entries.size - 1
    val size: Int get() = entries.size

    /** Current snapshot, or null when the history is empty. */
    val current: EditState? get() = entries.getOrNull(index)

    /**
     * Records a new snapshot. Clears the redo stack. May merge into the
     * current entry when it is a fast append-at-end (see class doc).
     */
    fun push(text: String, selectionStart: Int, selectionEnd: Int) {
        val state = EditState(text, selectionStart, selectionEnd)
        val now = clock()
        val currentEntry = entries.getOrNull(index)
        val isAppendAtEnd = currentEntry != null &&
            index == entries.size - 1 && // only merge into the newest entry
            text.startsWith(currentEntry.text) &&
            text.length > currentEntry.text.length &&
            selectionStart == text.length &&
            selectionEnd == text.length &&
            currentEntry.selectionStart == currentEntry.text.length &&
            currentEntry.selectionEnd == currentEntry.text.length &&
            lastPushMillis != Long.MIN_VALUE &&
            now - lastPushMillis <= coalesceWindowMs

        if (isAppendAtEnd) {
            // Merge: replace the current entry in place; redo tail is
            // already empty because index points at the last entry here
            // (a coalesced push can only follow the current entry).
            entries[index] = state
        } else {
            // Drop any redo tail, then append.
            if (index < entries.size - 1) {
                entries.subList(index + 1, entries.size).clear()
            }
            entries.add(state)
            index = entries.size - 1
            // Enforce the bound by dropping the oldest entries.
            while (entries.size > maxEntries) {
                entries.removeAt(0)
                index--
            }
        }
        lastPushMillis = now
    }

    /** Steps one entry back and returns it, or null when nothing to undo. */
    fun undo(): EditState? {
        if (!canUndo) return null
        index--
        return entries[index]
    }

    /** Steps one entry forward and returns it, or null when nothing to redo. */
    fun redo(): EditState? {
        if (!canRedo) return null
        index++
        return entries[index]
    }

    /** Clears all history (e.g. when a different file is opened). */
    fun clear() {
        entries.clear()
        index = -1
        lastPushMillis = Long.MIN_VALUE
    }
}
