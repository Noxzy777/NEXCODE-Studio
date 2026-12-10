package com.x4r.nexcode.core.editor

/**
 * Pure gutter-window math for the scroll-synced line-number gutter (AUD-H02).
 *
 * The editor reports its vertical scroll offset (px) and line height (px);
 * this computes which logical lines are visible so the gutter only renders
 * that window, aligned to the same offset. Files above [MAX_SYNCED_LINES]
 * fall back to the windowed mode with a "…" marker instead of a fake "5000+".
 */
object GutterWindow {
    const val MAX_SYNCED_LINES = 5_000

    data class VisibleRange(val firstLine: Int, val lastLine: Int, val offsetPx: Int)

    /** [scrollPx] is the editor's scroll offset; [lineHeightPx] the line height; [viewportPx] the visible height. */
    fun visibleRange(scrollPx: Int, lineHeightPx: Int, viewportPx: Int, totalLines: Int): VisibleRange {
        require(lineHeightPx > 0) { "lineHeightPx must be > 0" }
        val total = totalLines.coerceAtLeast(1)
        val first = (scrollPx / lineHeightPx + 1).coerceIn(1, total)
        val offset = scrollPx - (first - 1) * lineHeightPx
        val visibleCount = (viewportPx + offset + lineHeightPx - 1) / lineHeightPx
        val last = (first + visibleCount).coerceAtMost(total)
        return VisibleRange(first, last, offset)
    }

    /** 1-based line number for a text offset, given the line-start offsets. */
    fun lineForOffset(lineStarts: List<Int>, offset: Int): Int {
        if (lineStarts.isEmpty()) return 1
        var lo = 0
        var hi = lineStarts.size - 1
        var result = 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lineStarts[mid] <= offset) { result = mid + 1; lo = mid + 1 } else hi = mid - 1
        }
        return result
    }

    /** Start offset of every line in [text] (0 plus the index after each '\n'). */
    fun lineStarts(text: String): List<Int> {
        val starts = mutableListOf(0)
        var i = 0
        while (i < text.length) {
            if (text[i] == '\n') starts += i + 1
            i++
        }
        return starts
    }
}
