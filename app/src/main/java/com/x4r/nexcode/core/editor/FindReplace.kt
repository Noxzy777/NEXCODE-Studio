package com.x4r.nexcode.core.editor

/**
 * Find / replace over editor text. Pure Kotlin, no Android classes.
 *
 * Matching is a plain substring search (no regex): [matchCase] controls
 * case sensitivity via [String.regionMatches] with ignoreCase, which is
 * Unicode-safe (unlike lower-casing the whole text, which can change
 * offsets for characters such as 'İ').
 */
data class FindResult(
    /** Number of matches. */
    val count: Int,
    /** Start offset of each match, in file order. */
    val positions: List<Int>
)

object FindReplace {

    /**
     * All non-overlapping occurrences of [query] in [text], as half-open
     * [IntRange]s (start..end-1, i.e. [IntRange] covering the matched
     * characters). Returns an empty list for an empty query.
     * When [wholeWord] is true, a match only counts when the characters
     * immediately before and after it are not word characters
     * (letters, digits, '_').
     */
    fun findAll(
        text: String,
        query: String,
        matchCase: Boolean,
        wholeWord: Boolean = false
    ): List<IntRange> {
        if (query.isEmpty() || query.length > text.length) return emptyList()
        val ignoreCase = !matchCase
        val out = ArrayList<IntRange>()
        var from = 0
        while (from <= text.length - query.length) {
            val at = indexOf(text, query, from, ignoreCase)
            if (at == -1) break
            val end = at + query.length
            if (!wholeWord || isWholeWord(text, at, end)) {
                out += IntRange(at, end - 1)
            }
            from = end // Non-overlapping: continue after this match.
        }
        return out
    }

    /** Convenience wrapper returning count + start positions. */
    fun find(text: String, query: String, matchCase: Boolean, wholeWord: Boolean = false): FindResult {
        val ranges = findAll(text, query, matchCase, wholeWord)
        return FindResult(count = ranges.size, positions = ranges.map { it.first })
    }

    /**
     * Replaces every (non-overlapping) occurrence of [query] with
     * [replacement] and returns the new text plus the number of
     * replacements made. Returns the original text with count 0 for an
     * empty query. The replacement is literal: '$' and '\' have no special
     * meaning.
     */
    fun replaceAll(
        text: String,
        query: String,
        replacement: String,
        matchCase: Boolean
    ): Pair<String, Int> {
        val matches = findAll(text, query, matchCase)
        if (matches.isEmpty()) return text to 0
        val out = StringBuilder(text.length)
        var cursor = 0
        for (range in matches) {
            out.append(text, cursor, range.first)
            out.append(replacement)
            cursor = range.last + 1
        }
        out.append(text, cursor, text.length)
        return out.toString() to matches.size
    }

    /**
     * Start offset of the next match at or after [cursor], or — when [wrap]
     * is true and there is no later match — the first match in the list
     * (wrap-around). Returns null when [positions] is empty, or when there
     * is no later match and [wrap] is false.
     */
    fun nextPosition(
        positions: List<IntRange>,
        cursor: Int,
        wrap: Boolean = true
    ): Int? {
        if (positions.isEmpty()) return null
        for (range in positions) {
            if (range.first >= cursor) return range.first
        }
        return if (wrap) positions.first().first else null
    }

    /**
     * Start offset of the previous match strictly before [cursor], or —
     * when [wrap] is true and there is no earlier match — the last match in
     * the list. Returns null when [positions] is empty, or when there is no
     * earlier match and [wrap] is false.
     */
    fun previousPosition(
        positions: List<IntRange>,
        cursor: Int,
        wrap: Boolean = true
    ): Int? {
        if (positions.isEmpty()) return null
        var result: Int? = null
        for (range in positions) {
            if (range.first < cursor) result = range.first else break
        }
        if (result != null) return result
        return if (wrap) positions.last().first else null
    }

    // ------------------------------------------------------------------

    private fun indexOf(text: String, query: String, from: Int, ignoreCase: Boolean): Int {
        val limit = text.length - query.length
        var i = from
        while (i <= limit) {
            if (text.regionMatches(i, query, 0, query.length, ignoreCase)) return i
            i++
        }
        return -1
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun isWholeWord(text: String, start: Int, end: Int): Boolean {
        if (start > 0 && isWordChar(text[start - 1])) return false
        if (end < text.length && isWordChar(text[end])) return false
        return true
    }
}
