// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — tools/PatchTools.kt
// (parsePatch / applyHunks / findPosition logic).
// Adaptations for NEXCODE: the Tool/JSON-Schema envelope and the WorkspaceFs
// filesystem calls were removed. This is a pure, in-memory unified-diff engine:
// callers supply file contents as a Map and receive the new contents (or a
// per-hunk failure report). Nothing is written here — writing stays with the
// ViewModel/repository, which also enforces SAF staging and checkpoints.
// New-file (`--- /dev/null`) and delete (`+++ /dev/null`) sections are supported.

package com.x4r.nexcode.core.tools

import com.x4r.nexcode.core.text.splitLines
import com.x4r.nexcode.core.storage.WorkspaceFileRules

class PatchException(message: String) : IllegalArgumentException(message)

/** One hunk of a unified diff, as parsed. `lines` keeps the ordered (' ', '-', '+') body. */
data class PatchHunk(
    val oldStart: Int,
    val removed: List<String>,
    val added: List<String>,
    val lines: List<Pair<Char, String>>
)

data class FilePatch(
    val path: String,
    val isNewFile: Boolean,
    val isDelete: Boolean,
    val hunks: List<PatchHunk>,
    val newFileHasNewline: Boolean
)

sealed interface PatchApplyResult {
    /** Every section validated and applied. `newContents` holds the full new text per path. */
    data class Applied(val newContents: Map<String, String>, val deleted: List<String>) : PatchApplyResult

    /** Atomic failure: nothing was applied. One entry per failed section/hunk. */
    data class Failed(val failures: List<String>) : PatchApplyResult
}

object UnifiedPatch {

    /**
     * Validates [patch] against [currentContents] and, when every section
     * matches, returns the new contents. Create/delete sections are handled
     * too ([Applied.deleted] lists deleted paths; created files appear in
     * [Applied.newContents]). Never partially applies.
     */
    fun applyPatch(currentContents: Map<String, String>, patch: String): PatchApplyResult {
        val files = parsePatch(patch)
        if (files.isEmpty()) {
            return PatchApplyResult.Failed(listOf("No file sections found in the patch. Expected '--- a/path' / '+++ b/path' headers."))
        }
        val repeated = files.groupBy { it.path }.filterValues { it.size > 1 }.keys
        if (repeated.isNotEmpty()) {
            return PatchApplyResult.Failed(listOf("Patch NOT applied: repeated file sections for ${repeated.joinToString()}. Combine each file's changes into one section."))
        }
        val newContents = currentContents.toMutableMap()
        val deleted = mutableListOf<String>()
        val failures = mutableListOf<String>()
        for (filePatch in files) {
            when {
                filePatch.isNewFile -> {
                    if (filePatch.path in newContents) {
                        failures += "${filePatch.path}: cannot create, it already exists (patch it instead or delete it first)"
                    } else {
                        val newline = if (patch.contains("\r\n")) "\r\n" else "\n"
                        val content = filePatch.hunks.flatMap { it.added }.joinToString(newline)
                        newContents[filePatch.path] =
                            if (content.isNotEmpty() && filePatch.newFileHasNewline) "$content$newline" else content
                    }
                }
                filePatch.isDelete -> {
                    if (filePatch.path !in newContents) {
                        failures += "${filePatch.path}: does not exist (cannot delete)"
                    } else {
                        newContents.remove(filePatch.path)
                        deleted += filePatch.path
                    }
                }
                else -> {
                    val current = currentContents[filePatch.path]
                    if (current == null) {
                        failures += "${filePatch.path}: does not exist (create it first or use --- /dev/null)"
                    } else {
                        try {
                            newContents[filePatch.path] = applyHunks(current, filePatch.hunks, filePatch.path)
                        } catch (e: PatchException) {
                            failures += e.message ?: "unknown hunk failure in ${filePatch.path}"
                        }
                    }
                }
            }
        }
        return if (failures.isNotEmpty()) PatchApplyResult.Failed(failures)
        else PatchApplyResult.Applied(newContents, deleted)
    }

    /** Parses a unified diff into file sections. Throws [PatchException] on malformed input. */
    fun parsePatch(patch: String): List<FilePatch> {
        val lines = splitLines(patch)
        val files = mutableListOf<FilePatch>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("--- ")) {
                val oldPath = normalizePath(line.removePrefix("--- ").substringBefore('\t'))
                var newPath: String? = null
                if (i + 1 < lines.size && lines[i + 1].startsWith("+++ ")) {
                    newPath = normalizePath(lines[i + 1].removePrefix("+++ ").substringBefore('\t'))
                    i += 2
                } else {
                    i++
                }
                val hunks = mutableListOf<PatchHunk>()
                var pendingNoNewline = false
                var newFileHasNewline = true
                while (i < lines.size && lines[i].startsWith("@@")) {
                    val hunkHeader = lines[i]
                    val header = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@(?:.*)$")
                        .matchEntire(hunkHeader) ?: throw PatchException("Invalid hunk header: $hunkHeader")
                    fun number(index: Int, default: Int? = null): Int =
                        header.groupValues[index].let { value ->
                            if (value.isEmpty() && default != null) default
                            else value.toIntOrNull() ?: throw PatchException("Invalid hunk range: $hunkHeader")
                        }
                    val oldStart = number(1)
                    val oldCount = number(2, 1)
                    val newStart = number(3)
                    val newCount = number(4, 1)
                    if ((oldStart == 0 && oldCount != 0) || (newStart == 0 && newCount != 0)) {
                        throw PatchException("Invalid hunk range: $hunkHeader")
                    }
                    i++
                    val hunkLines = mutableListOf<Pair<Char, String>>()
                    while (i < lines.size) {
                        val l = lines[i]
                        when {
                            l.startsWith("@@") || l.startsWith("--- ") -> break
                            l.startsWith("+") -> { hunkLines += '+' to l.removePrefix("+"); pendingNoNewline = false }
                            l.startsWith("-") -> { hunkLines += '-' to l.removePrefix("-"); pendingNoNewline = false }
                            l.startsWith(" ") -> { hunkLines += ' ' to l.removePrefix(" "); pendingNoNewline = false }
                            l.startsWith("\\") -> pendingNoNewline = true
                            else -> { hunkLines += ' ' to l; pendingNoNewline = false }
                        }
                        i++
                    }
                    val actualOld = hunkLines.count { it.first != '+' }
                    val actualNew = hunkLines.count { it.first != '-' }
                    if (actualOld != oldCount || actualNew != newCount) {
                        throw PatchException(
                            "Hunk $hunkHeader declares $oldCount old / $newCount new lines but its body " +
                                "has $actualOld old / $actualNew new; fix the @@ counts or the hunk body"
                        )
                    }
                    hunks += PatchHunk(
                        oldStart = oldStart,
                        removed = hunkLines.filter { it.first == '-' }.map { it.second },
                        added = hunkLines.filter { it.first == '+' }.map { it.second },
                        lines = hunkLines
                    )
                }
                if (pendingNoNewline && hunks.isNotEmpty()) {
                    val lastMark = hunks.last().lines.lastOrNull()?.first
                    if (lastMark == '+') newFileHasNewline = false
                }
                val isNewFile = oldPath == "/dev/null"
                val isDelete = newPath == "/dev/null"
                if (!isNewFile && !isDelete && newPath != null && oldPath != newPath) {
                    throw PatchException("Renaming files is not supported by the workspace patch engine: $oldPath -> $newPath")
                }
                val path = when {
                    isNewFile -> newPath ?: throw PatchException("New-file patch is missing the +++ b/path header")
                    isDelete -> oldPath
                    else -> newPath ?: oldPath
                }
                files += FilePatch(path, isNewFile, isDelete, hunks, newFileHasNewline)
            } else {
                i++
            }
        }
        return files
    }

    private fun normalizePath(p: String): String {
        val trimmed = p.trim()
        if (trimmed == "/dev/null") return trimmed
        val relative = when {
            trimmed.startsWith("a/") -> trimmed.removePrefix("a/")
            trimmed.startsWith("b/") -> trimmed.removePrefix("b/")
            else -> trimmed
        }
        return try {
            WorkspaceFileRules.normalizeRelativePath(relative)
        } catch (error: IllegalArgumentException) {
            throw PatchException(error.message ?: "Unsafe patch path: $p")
        }
    }

    /** Applies [hunks] to [text] atomically: any mismatch throws and nothing is returned. */
    fun applyHunks(text: String, hunks: List<PatchHunk>, path: String): String {
        val newline = when {
            text.contains("\r\n") -> "\r\n"
            text.contains("\n") -> "\n"
            text.contains("\r") -> "\r"
            else -> "\n"
        }
        val trailingSep = when {
            text.endsWith("\r\n") -> "\r\n"
            text.endsWith("\n") -> "\n"
            text.endsWith("\r") -> "\r"
            else -> ""
        }
        val endsWithNewline = trailingSep.isNotEmpty()
        val current = splitLines(text).toMutableList()

        data class Resolved(val lines: List<Pair<Char, String>>, val expectedOld: List<String>, val position: Int)

        val resolved = mutableListOf<Resolved>()
        val hunkFailures = mutableListOf<String>()
        for ((hunkIdx, hunk) in hunks.withIndex()) {
            var hunkLines = hunk.lines
            var expectedOld = hunkLines.filter { it.first != '+' }.map { it.second }
            var position = findPosition(current, expectedOld, hunk.oldStart - 1)
            if (position == null && expectedOld.size > 1 && expectedOld.last() == "") {
                val trimmedExpected = expectedOld.dropLast(1)
                val trimmedPos = findPosition(current, trimmedExpected, hunk.oldStart - 1)
                if (trimmedPos != null) {
                    position = trimmedPos
                    hunkLines = dropLastOldEntry(hunkLines)
                    expectedOld = trimmedExpected
                }
            }
            if (position == null) {
                val newlineHint = if (!endsWithNewline) {
                    " Note: $path does not end with a newline, so make sure the hunk's last " +
                        "context/removed line matches the final line exactly and there is no extra " +
                        "empty context line at the end of the hunk."
                } else ""
                hunkFailures += "Hunk ${hunkIdx + 1} of $path does not match the file contents " +
                    "(context mismatch near line ${hunk.oldStart}). Re-read the file and rebuild the patch " +
                    "against its current contents.$newlineHint"
                continue
            }
            resolved += Resolved(hunkLines, expectedOld, position)
        }

        resolved.sortedBy { it.position }.zipWithNext().forEach { (first, second) ->
            if (second.position < first.position + first.expectedOld.size || second.position == first.position) {
                hunkFailures += "Overlapping hunks in $path near line ${second.position + 1}. Combine them into one hunk; no changes were written."
            }
        }
        if (hunkFailures.isNotEmpty()) {
            throw PatchException(
                "Patch NOT applied to $path (${hunks.size} hunk(s), ${hunkFailures.size} failed; " +
                    "no hunk was written):\n" + hunkFailures.joinToString("\n")
            )
        }

        for (r in resolved.sortedByDescending { it.position }) {
            val newRegion = mutableListOf<String>()
            var oldCursor = r.position
            for ((mark, line) in r.lines) {
                when (mark) {
                    ' ' -> { newRegion += current[oldCursor]; oldCursor++ }
                    '-' -> oldCursor++
                    '+' -> newRegion += line
                }
            }
            val endExclusive = r.position + r.expectedOld.size
            for (k in endExclusive - 1 downTo r.position) current.removeAt(k)
            current.addAll(r.position, newRegion)
        }

        if (current.isEmpty()) return ""
        return current.joinToString(newline) + trailingSep
    }

    private fun dropLastOldEntry(lines: List<Pair<Char, String>>): List<Pair<Char, String>> {
        val idx = lines.indexOfLast { it.first != '+' }
        if (idx < 0) return lines
        return lines.subList(0, idx) + lines.subList(idx + 1, lines.size)
    }

    /**
     * Finds where [expected] matches [lines], sliding a +-40-line window around
     * [around]. Falls back to whitespace-tolerant comparison; the rebuild keeps
     * the file's own context lines, so tolerated whitespace is preserved.
     */
    private fun findPosition(lines: List<String>, expected: List<String>, around: Int): Int? {
        if (expected.isEmpty()) return around.coerceIn(0, lines.size)
        val searchWindow = 40
        for (level in listOf(FuzzyEdit.Level.EXACT, FuzzyEdit.Level.LINE_ENDINGS)) {
            for (offset in 0..searchWindow) {
                for (dir in listOf(-1, 1)) {
                    val start = if (offset == 0 && dir == -1) continue else around + offset * dir
                    if (start < 0 || start + expected.size > lines.size) continue
                    var match = true
                    for (j in expected.indices) {
                        if (!FuzzyEdit.lineEquals(lines[start + j], expected[j], level)) { match = false; break }
                    }
                    if (match) return start
                    if (offset == 0) break
                }
            }
        }
        return null
    }
}
