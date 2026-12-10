// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — core/TextLines.kt

package com.x4r.nexcode.core.text

/**
 * Splits text into lines using the POSIX convention: a trailing newline is a
 * line TERMINATOR, not a separator.
 *
 * Kotlin's [String.lines] treats "a\nb\n" as THREE lines ("a", "b", ""), the
 * trailing empty element leaks into line numbers, greps, diffs and patch
 * matching, where it shows up as a phantom extra line (it made apply_patch
 * fail on files without a trailing newline and append a stray newline to files
 * that had one). This helper matches git's model instead:
 *
 *   "a\nb\n" → ["a", "b"]
 *   "a\nb"   → ["a", "b"]
 *   "a\n\n"  → ["a", ""]  (one empty line + terminator)
 *   ""       → []         (no lines at all)
 */
fun splitLines(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    var s = text
    if (s.endsWith("\r\n")) {
        s = s.substring(0, s.length - 2)
    } else if (s.endsWith("\n") || s.endsWith("\r")) {
        s = s.substring(0, s.length - 1)
    }
    if (s.isEmpty()) return listOf("")
    return s.split("\r\n", "\n", "\r")
}

/** Returns the UTF-16 offset of a one-based line start, or null when the line is invalid. */
fun lineStartOffset(text: String, oneBasedLine: Int): Int? {
    if (oneBasedLine < 1) return null
    if (oneBasedLine == 1) return 0

    var currentLine = 1
    var offset = 0
    while (offset < text.length) {
        val char = text[offset]
        when (char) {
            '\n' -> {
                offset += 1
                currentLine += 1
            }
            '\r' -> {
                offset += if (offset + 1 < text.length && text[offset + 1] == '\n') 2 else 1
                currentLine += 1
            }
            else -> offset += 1
        }
        if (currentLine == oneBasedLine) return offset
    }
    return null
}
