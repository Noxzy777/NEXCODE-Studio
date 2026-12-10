package com.x4r.nexcode.core.editor

/**
 * Pure, offline static checks over editor text. No file I/O, no Android
 * classes, no network.
 *
 * Bracket checking ignores brackets that appear inside line comments (//),
 * block comments (slash-star ... star-slash), double-quoted strings,
 * char literals and Kotlin raw strings (triple quotes). It is a best-effort
 * single-pass scanner, with these documented limitations:
 *   - '#' comments (shell) are NOT skipped: a '(' inside a shell comment
 *     would be counted. Use the shell highlighter's view for shell files.
 *   - String interpolation ("${...}") is treated as opaque string content,
 *     so a bracket inside an interpolation is ignored.
 *   - A '/' that is a division operator immediately followed by '*' (e.g.
 *     `a / *b`) is misread as a block-comment start, like in most simple
 *     highlighters.
 *   - Unterminated strings/comments swallow the rest of the file, which is
 *     the graceful behaviour (the rest is treated as string/comment).
 *
 * Diagnostics are capped (see [MAX_BRACKET_DIAGNOSTICS],
 * [MAX_LINE_DIAGNOSTICS]) so a pathological file cannot produce an
 * unbounded list.
 */
enum class DiagnosticSeverity { ERROR, WARNING, INFO }

data class Diagnostic(
    val severity: DiagnosticSeverity,
    /** 1-based line number. */
    val line: Int,
    /** 1-based column number (character offset within the line). */
    val column: Int,
    val message: String
)

object EditorDiagnostics {

    const val MAX_LINE_LENGTH = 200
    const val MAX_LINE_DIAGNOSTICS = 20
    const val MAX_BRACKET_DIAGNOSTICS = 20

    private val OPENERS = mapOf('(' to ')', '[' to ']', '{' to '}')
    private val CLOSERS = mapOf(')' to '(', ']' to '[', '}' to '{')

    /**
     * Runs all checks and returns the diagnostics in file order (bracket
     * errors first in scan order, then long-line / trailing-whitespace
     * warnings in line order, then the missing-final-newline info).
     * Returns an empty list when the text is clean.
     */
    fun analyze(text: String): List<Diagnostic> {
        val out = ArrayList<Diagnostic>()
        out += checkBrackets(text)
        out += checkLines(text)
        if (text.isNotEmpty() && !text.endsWith('\n')) {
            val lastLine = text.count { it == '\n' } + 1
            val lastLineStart = text.lastIndexOf('\n') + 1
            out += Diagnostic(
                severity = DiagnosticSeverity.INFO,
                line = lastLine,
                column = text.length - lastLineStart + 1,
                message = "File does not end with a newline"
            )
        }
        return out
    }

    /**
     * Finds unbalanced (), [], {} and reports the line/column of the first
     * mismatch(es): every closing bracket with no matching opener, and every
     * opener left unclosed at end of file. Brackets inside strings and
     * comments are ignored (see file doc for limitations).
     */
    fun checkBrackets(text: String): List<Diagnostic> {
        val diagnostics = ArrayList<Diagnostic>()
        val stack = ArrayDeque<Triple<Char, Int, Int>>() // (opener, line, column)
        var line = 1
        var column = 1
        var i = 0
        val n = text.length

        fun advance() {
            if (i < n && text[i] == '\n') {
                line++
                column = 1
            } else {
                column++
            }
            i++
        }

        while (i < n) {
            val c = text[i]
            when {
                // Line comment: skip to end of line.
                c == '/' && i + 1 < n && text[i + 1] == '/' -> {
                    while (i < n && text[i] != '\n') advance()
                }
                // Block comment: skip to */ (unterminated -> rest of file).
                c == '/' && i + 1 < n && text[i + 1] == '*' -> {
                    advance(); advance()
                    while (i < n && !(text[i] == '*' && i + 1 < n && text[i + 1] == '/')) {
                        advance()
                    }
                    if (i < n) {
                        advance(); advance()
                    }
                }
                // Kotlin raw string """...""" (unterminated -> rest of file).
                c == '"' && i + 2 < n && text[i + 1] == '"' && text[i + 2] == '"' -> {
                    advance(); advance(); advance()
                    while (i < n && !(text[i] == '"' && i + 2 < n &&
                            text[i + 1] == '"' && text[i + 2] == '"')) {
                        advance()
                    }
                    if (i < n) {
                        advance(); advance(); advance()
                    }
                }
                // Double-quoted string, backslash escapes, ends at newline.
                c == '"' -> {
                    advance()
                    while (i < n && text[i] != '"' && text[i] != '\n') {
                        if (text[i] == '\\' && i + 1 < n) advance()
                        advance()
                    }
                    if (i < n && text[i] == '"') advance()
                }
                // Char literal, single line.
                c == '\'' -> {
                    advance()
                    while (i < n && text[i] != '\'' && text[i] != '\n') {
                        if (text[i] == '\\' && i + 1 < n) advance()
                        advance()
                    }
                    if (i < n && text[i] == '\'') advance()
                }
                c in OPENERS -> {
                    stack.addLast(Triple(c, line, column))
                    advance()
                }
                c in CLOSERS -> {
                    val expectedOpener = CLOSERS.getValue(c)
                    val top = stack.lastOrNull()
                    if (top == null || top.first != expectedOpener) {
                        if (diagnostics.size < MAX_BRACKET_DIAGNOSTICS) {
                            diagnostics += Diagnostic(
                                severity = DiagnosticSeverity.ERROR,
                                line = line,
                                column = column,
                                message = if (top == null) {
                                    "Unmatched closing '$c'"
                                } else {
                                    "Mismatched closing '$c': expected '${OPENERS.getValue(top.first)}' " +
                                        "to close '${top.first}' opened at line ${top.second}"
                                }
                            )
                        }
                        // Do not pop on a mismatch: the opener may still be
                        // closed correctly later in the file.
                    } else {
                        stack.removeLast()
                    }
                    advance()
                }
                else -> advance()
            }
        }

        // Anything left on the stack was never closed. Report the earliest
        // (outermost) ones first; cap the total.
        for ((opener, openLine, openColumn) in stack) {
            if (diagnostics.size >= MAX_BRACKET_DIAGNOSTICS) break
            diagnostics += Diagnostic(
                severity = DiagnosticSeverity.ERROR,
                line = openLine,
                column = openColumn,
                message = "Unclosed '$opener': missing '${OPENERS.getValue(opener)}'"
            )
        }
        return diagnostics.sortedWith(compareBy({ it.line }, { it.column }))
    }

    /** Lines longer than [MAX_LINE_LENGTH] and lines with trailing whitespace. */
    fun checkLines(text: String): List<Diagnostic> {
        val diagnostics = ArrayList<Diagnostic>()
        if (text.isEmpty()) return diagnostics
        val lines = text.split('\n')
        var longCount = 0
        var trailingCount = 0
        for ((index, lineText) in lines.withIndex()) {
            val lineNo = index + 1
            if (lineText.length > MAX_LINE_LENGTH && longCount < MAX_LINE_DIAGNOSTICS) {
                diagnostics += Diagnostic(
                    severity = DiagnosticSeverity.WARNING,
                    line = lineNo,
                    column = MAX_LINE_LENGTH + 1,
                    message = "Line exceeds $MAX_LINE_LENGTH characters (${lineText.length})"
                )
                longCount++
            }
            if (lineText.isNotEmpty() &&
                (lineText.last() == ' ' || lineText.last() == '\t') &&
                trailingCount < MAX_LINE_DIAGNOSTICS
            ) {
                diagnostics += Diagnostic(
                    severity = DiagnosticSeverity.WARNING,
                    line = lineNo,
                    column = lineText.length,
                    message = "Trailing whitespace"
                )
                trailingCount++
            }
        }
        return diagnostics
    }
}
