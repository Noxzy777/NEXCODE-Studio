package com.x4r.nexcode.core.diff

import com.x4r.nexcode.core.text.splitLines

/**
 * Line diff (old text -> new text) for the diff-review UI, in the style of
 * Aider hunks: each hunk carries 3 context lines around a change, and hunks
 * can be applied or discarded individually.
 *
 * Pure Kotlin, no Android classes. The diff is computed with a classic LCS
 * dynamic program; inputs are capped ([MAX_DIFF_LINES]) so a pathological
 * file cannot blow up memory — above the cap the whole file becomes one hunk.
 */
data class DiffLine(val kind: DiffKind, val oldLine: Int?, val newLine: Int?, val text: String)

enum class DiffKind { CONTEXT, ADDED, REMOVED }

data class DiffHunk(
    val oldStart: Int, // 1-based, 0 when the hunk only adds lines
    val oldCount: Int,
    val newStart: Int, // 1-based, 0 when the hunk only removes lines
    val newCount: Int,
    val lines: List<DiffLine>
) {
    val header: String get() = "@@ -$oldStart,$oldCount +$newStart,$newCount @@"
}

object TextDiff {
    const val CONTEXT_LINES = 3
    const val MAX_DIFF_LINES = 4_000

    /** Computes hunks turning [oldText] into [newText]. Empty when the texts are identical. */
    fun computeDiff(oldText: String, newText: String): List<DiffHunk> {
        if (oldText == newText) return emptyList()
        val oldLines = splitLines(oldText)
        val newLines = splitLines(newText)
        if (oldLines.size + newLines.size > MAX_DIFF_LINES) {
            return listOf(
                DiffHunk(
                    oldStart = if (oldLines.isEmpty()) 0 else 1,
                    oldCount = oldLines.size,
                    newStart = if (newLines.isEmpty()) 0 else 1,
                    newCount = newLines.size,
                    lines = oldLines.mapIndexed { i, t -> DiffLine(DiffKind.REMOVED, i + 1, null, t) } +
                        newLines.mapIndexed { i, t -> DiffLine(DiffKind.ADDED, null, i + 1, t) }
                )
            )
        }
        val ops = lcsOps(oldLines, newLines)
        return groupHunks(ops, oldLines, newLines)
    }

    /** Applies only [hunk] to [oldText]. Other hunks are ignored. */
    fun applyHunk(oldText: String, hunk: DiffHunk): String {
        val oldLines = splitLines(oldText).toMutableList()
        val trailingNewline = oldText.endsWith("\n") || oldText.endsWith("\r")
        applyHunkToLines(oldLines, hunk)
        if (oldLines.isEmpty()) return ""
        val joined = oldLines.joinToString("\n")
        return if (trailingNewline) "$joined\n" else joined
    }

    /** Applies every hunk in [hunks] to [oldText] (equivalent to the new text). */
    fun applyAll(oldText: String, hunks: List<DiffHunk>): String {
        val oldLines = splitLines(oldText).toMutableList()
        val trailingNewline = oldText.endsWith("\n") || oldText.endsWith("\r")
        // Apply from the bottom up so earlier line numbers stay valid.
        for (hunk in hunks.sortedByDescending { it.oldStart.coerceAtLeast(1) }) {
            applyHunkToLines(oldLines, hunk)
        }
        if (oldLines.isEmpty()) return ""
        val joined = oldLines.joinToString("\n")
        return if (trailingNewline) "$joined\n" else joined
    }

    private fun applyHunkToLines(lines: MutableList<String>, hunk: DiffHunk) {
        // oldStart is 1-based; for pure additions (oldCount == 0) oldStart is
        // the 0-based insertion index used by unified diffs (line after which
        // to insert, in 1-based "previous line" terms).
        val start = if (hunk.oldCount == 0) hunk.oldStart else hunk.oldStart - 1
        val at = start.coerceIn(0, lines.size)
        val replacement = mutableListOf<String>()
        for (line in hunk.lines) {
            when (line.kind) {
                DiffKind.CONTEXT, DiffKind.ADDED -> replacement += line.text
                DiffKind.REMOVED -> Unit
            }
        }
        val removeCount = hunk.lines.count { it.kind == DiffKind.CONTEXT || it.kind == DiffKind.REMOVED }
        repeat(removeCount.coerceAtMost(lines.size - at)) { lines.removeAt(at) }
        lines.addAll(at, replacement)
    }

    private sealed interface Op {
        data class Keep(val oldIdx: Int, val newIdx: Int) : Op
        data class Del(val oldIdx: Int) : Op
        data class Ins(val newIdx: Int) : Op
    }

    private fun lcsOps(oldLines: List<String>, newLines: List<String>): List<Op> {
        val n = oldLines.size
        val m = newLines.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (oldLines[i] == newLines[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val ops = mutableListOf<Op>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                oldLines[i] == newLines[j] -> { ops += Op.Keep(i, j); i++; j++ }
                dp[i + 1][j] >= dp[i][j + 1] -> { ops += Op.Del(i); i++ }
                else -> { ops += Op.Ins(j); j++ }
            }
        }
        while (i < n) { ops += Op.Del(i); i++ }
        while (j < m) { ops += Op.Ins(j); j++ }
        return ops
    }

    private fun groupHunks(ops: List<Op>, oldLines: List<String>, newLines: List<String>): List<DiffHunk> {
        // Change runs (maximal Del/Ins sequences); merge runs separated by
        // at most 2 * CONTEXT_LINES unchanged lines so one hunk covers them.
        data class Run(val startOp: Int, val endOp: Int)
        val runs = mutableListOf<Run>()
        var idx = 0
        while (idx < ops.size) {
            if (ops[idx] is Op.Keep) { idx++; continue }
            val start = idx
            while (idx < ops.size && ops[idx] !is Op.Keep) idx++
            runs += Run(start, idx - 1)
        }
        if (runs.isEmpty()) return emptyList()
        val merged = mutableListOf<Run>()
        for (run in runs) {
            val last = merged.lastOrNull()
            if (last != null && run.startOp - last.endOp - 1 <= 2 * CONTEXT_LINES) {
                merged[merged.lastIndex] = Run(last.startOp, run.endOp)
            } else merged += run
        }
        val hunks = mutableListOf<DiffHunk>()
        for (run in merged) {
            val from = maxOf(0, run.startOp - CONTEXT_LINES)
            val to = minOf(ops.size - 1, run.endOp + CONTEXT_LINES)
            val lines = mutableListOf<DiffLine>()
            var oldStart = 0
            var newStart = 0
            var oldCount = 0
            var newCount = 0
            var oi = 0
            var ni = 0
            for (k in ops.indices) {
                val op = ops[k]
                if (k in from..to) {
                    when (op) {
                        is Op.Keep -> {
                            if (lines.isEmpty()) { oldStart = oi + 1; newStart = ni + 1 }
                            lines += DiffLine(DiffKind.CONTEXT, oi + 1, ni + 1, oldLines[oi])
                            oldCount++; newCount++
                        }
                        is Op.Del -> {
                            if (lines.isEmpty()) { oldStart = oi + 1; newStart = ni }
                            lines += DiffLine(DiffKind.REMOVED, oi + 1, null, oldLines[oi])
                            oldCount++
                        }
                        is Op.Ins -> {
                            if (lines.isEmpty()) { oldStart = oi; newStart = ni + 1 }
                            lines += DiffLine(DiffKind.ADDED, null, ni + 1, newLines[ni])
                            newCount++
                        }
                    }
                }
                when (op) {
                    is Op.Keep -> { oi++; ni++ }
                    is Op.Del -> oi++
                    is Op.Ins -> ni++
                }
            }
            hunks += DiffHunk(oldStart, oldCount, newStart, newCount, lines)
        }
        return hunks
    }
}
