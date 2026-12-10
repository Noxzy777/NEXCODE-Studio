package com.x4r.nexcode.core.agent

/** A bounded plan explanation followed by one complete unified-diff response. */
data class ParsedAgentResponse(
    val planSummary: String,
    val unifiedDiff: String,
    val fileSectionCount: Int
)

object AgentResponseParser {
    private const val MAX_RESPONSE_CHARS = 160_000
    private const val MAX_SUMMARY_CHARS = 4_000

    /** Extracts untrusted AI text without interpreting it as executable instructions. */
    fun parse(raw: String): ParsedAgentResponse? {
        if (raw.isBlank() || raw.length > MAX_RESPONSE_CHARS) return null
        val fencedMatches = Regex("```[^\\r\\n]*\\r?\\n([\\s\\S]*?)```").findAll(raw)
        val fencedDiff = fencedMatches.firstOrNull { match ->
            val body = match.groupValues[1].trim()
            body.startsWith("--- ") &&
                Regex("(?m)^\\+\\+\\+ ").containsMatchIn(body) &&
                Regex("(?m)^@@ ").containsMatchIn(body)
        }
        val diffStart = fencedDiff?.range?.first
            ?: raw.indexOfFirstDiffHeader().takeIf { it >= 0 }
            ?: return null
        val diff = (fencedDiff?.groupValues?.get(1) ?: raw.substring(diffStart)).trim()
        if (diff.isBlank() || !diff.startsWith("--- ")) return null
        if (!Regex("(?m)^\\+\\+\\+ ").containsMatchIn(diff) || !Regex("(?m)^@@ ").containsMatchIn(diff)) return null
        val summary = raw.substring(0, diffStart)
        val cleaned = summary.trim().take(MAX_SUMMARY_CHARS)
        val count = Regex("(?m)^--- ").findAll(diff).count()
        if (count !in 1..100) return null
        return ParsedAgentResponse(cleaned, diff, count)
    }

    private fun String.indexOfFirstDiffHeader(): Int {
        val match = Regex("(?m)^--- ").find(this) ?: return -1
        return match.range.first
    }
}
