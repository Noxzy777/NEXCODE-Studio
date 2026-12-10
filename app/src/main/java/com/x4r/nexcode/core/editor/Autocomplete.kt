package com.x4r.nexcode.core.editor

/**
 * Completion suggestions for the editor: language keywords plus identifiers
 * already present in the file. Pure Kotlin, no Android classes.
 *
 * Ordering: matching keywords first (in keyword-table order), then matching
 * identifiers in order of first appearance in the file. Results are
 * de-duplicated case-insensitively (first casing wins) and capped at
 * [MAX_SUGGESTIONS].
 */
object Autocomplete {

    const val MAX_SUGGESTIONS = 12
    private const val MIN_IDENTIFIER_LENGTH = 3

    private val IDENTIFIER_REGEX = Regex("[A-Za-z_][A-Za-z0-9_]*")

    /**
     * Returns up to [MAX_SUGGESTIONS] completions for [prefix].
     *
     * [prefix] is the word fragment the user has typed (usually from
     * [currentWord]). Matching is case-insensitive and prefix-based:
     * "va" matches "val" and "value" but not "available".
     * [fileText] is scanned for identifiers (>= [MIN_IDENTIFIER_LENGTH]
     * chars). [language] selects the keyword table ("kotlin", "java",
     * "gradle", "json", "shell", ... — see [SyntaxHighlighter.languageForFileName];
     * unknown values yield no keywords, only file identifiers).
     * An empty [prefix] returns an empty list (no popup on an empty word).
     */
    fun suggest(prefix: String, fileText: String, language: String): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val lang = parseLanguage(language)
        val lowerPrefix = prefix.lowercase()
        val seenLower = HashSet<String>()
        val out = ArrayList<String>(MAX_SUGGESTIONS)

        fun offer(candidate: String) {
            if (out.size >= MAX_SUGGESTIONS) return
            if (!candidate.lowercase().startsWith(lowerPrefix)) return
            if (!seenLower.add(candidate.lowercase())) return // de-dup
            out += candidate
        }

        // Keywords first.
        for (keyword in SyntaxHighlighter.keywordsFor(lang)) {
            offer(keyword)
            if (out.size >= MAX_SUGGESTIONS) return out
        }
        // Then identifiers from the file, in order of first appearance.
        for (match in IDENTIFIER_REGEX.findAll(fileText)) {
            val word = match.value
            if (word.length < MIN_IDENTIFIER_LENGTH) continue
            offer(word)
            if (out.size >= MAX_SUGGESTIONS) break
        }
        return out
    }

    /**
     * The identifier fragment immediately before [cursor] in [text]
     * (letters, digits, '_'). Returns "" when the cursor is at the start of
     * the text or directly after a non-word character. [cursor] is clamped
     * to the text bounds.
     */
    fun currentWord(text: String, cursor: Int): String {
        val end = cursor.coerceIn(0, text.length)
        var start = end
        while (start > 0) {
            val c = text[start - 1]
            if (c.isLetterOrDigit() || c == '_') start-- else break
        }
        return text.substring(start, end)
    }

    private fun parseLanguage(language: String): Language {
        return when (language.trim().lowercase()) {
            "kotlin", "kt", "kts" -> Language.KOTLIN
            "java" -> Language.JAVA
            "gradle", "gradle.kts", "kts-gradle" -> Language.GRADLE
            "xml" -> Language.XML
            "json" -> Language.JSON
            "markdown", "md" -> Language.MARKDOWN
            "shell", "sh", "bash", "zsh" -> Language.SHELL
            else -> Language.PLAIN
        }
    }
}
