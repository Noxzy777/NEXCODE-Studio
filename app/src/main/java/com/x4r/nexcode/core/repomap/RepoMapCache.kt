// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — repomap/RepoMapCache.kt
// Adaptations for NEXCODE: the harness WorkspaceFs source was replaced by a
// plain `() -> Map<relPath, content>` supplier (the NEXCODE ViewModel feeds it
// from open tabs / SAF reads, bounded by the repository's search budgets).
// The cache is keyed on a content hash so a re-index is skipped when nothing changed.

package com.x4r.nexcode.core.repomap

import com.x4r.nexcode.core.storage.WorkspaceFileRules

/** Builds (and caches) the compact repository outline used as agent context. */
class RepoMapCache(private val source: () -> Map<String, String>) {

    private var cachedHash: String? = null
    private var cachedMap: String = ""
    private var cachedEntries: List<FileEntry> = emptyList()

    /** File entries (path + symbols) for the current source snapshot. */
    fun entries(): List<FileEntry> {
        refreshIfNeeded()
        return cachedEntries
    }

    /** The tiered outline text, capped at [maxChars] (see [RepoMapGenerator]). */
    fun repoMap(maxChars: Int = 10_000): String {
        refreshIfNeeded()
        return RepoMapGenerator.generate(cachedEntries, maxChars)
    }

    /** Symbols named [name] across the project, with file + line — the "onde é usado" index. */
    fun findSymbol(name: String): List<SymbolOccurrence> {
        refreshIfNeeded()
        return cachedEntries.flatMap { entry ->
            entry.symbols.filter { it.name == name }
                .map { SymbolOccurrence(entry.relPath, it.name, it.kind, it.line, it.signature) }
        }
    }

    /** Every line mentioning [symbol] (word-boundary search) — basic "where is it used". */
    fun findUsages(symbol: String, files: Map<String, String>? = null): List<SymbolOccurrence> {
        val snapshot = files ?: source()
        val word = Regex("\\b${Regex.escape(symbol)}\\b")
        val out = mutableListOf<SymbolOccurrence>()
        for ((path, content) in snapshot) {
            var lineNo = 0
            for (line in content.lineSequence()) {
                lineNo++
                if (word.containsMatchIn(line)) {
                    out += SymbolOccurrence(path, symbol, "usage", lineNo, line.trim().take(90))
                }
            }
            if (out.size > 500) break
        }
        return out
    }

    fun invalidate() {
        cachedHash = null
        cachedMap = ""
        cachedEntries = emptyList()
    }

    private fun refreshIfNeeded() {
        val snapshot = source()
        val hash = snapshot.entries
            .sortedBy { it.key }
            .joinToString("\n") { (path, content) -> "$path:${WorkspaceFileRules.sha256(content)}" }
            .let { WorkspaceFileRules.sha256(it) }
        if (hash == cachedHash) return
        cachedHash = hash
        cachedEntries = snapshot.entries
            .sortedBy { it.key }
            .map { (path, content) -> FileEntry(path, RepoSymbolExtractor.extract(path, content)) }
        cachedMap = RepoMapGenerator.generate(cachedEntries)
    }
}

data class SymbolOccurrence(
    val relPath: String,
    val name: String,
    val kind: String,
    val line: Int,
    val signature: String
)
