// NEXCODE Studio 1.0.0 — embedded MCP server: tool handlers.
//
// Each tool delegates to EXISTING internal machinery, never to new file
// writing or shell code:
//  - list_files / read_file / search_text: java.io.File walk bounded by
//    WorkspaceFileRules + AgentWorkspaceContextBuilder exclusions (the same
//    sensitive-file list the AI context uses — no second list).
//  - repo_map: RepoMapGenerator (path listing tier; no symbol extraction in
//    the MVP — symbols would need RepoSymbolExtractor wiring per language).
//  - propose_diff: UnifiedPatch.parsePatch validates the diff; the result
//    is a summary only. Nothing is applied, nothing is written.
//
// All handlers are pure over [McpWorkspace], so the endpoint is testable
// without Android file APIs. [FileMcpWorkspace] is the real implementation.

package com.x4r.nexcode.core.mcp.server

import com.x4r.nexcode.core.agent.AgentWorkspaceContextBuilder
import com.x4r.nexcode.core.repomap.FileEntry
import com.x4r.nexcode.core.repomap.RepoMapGenerator
import com.x4r.nexcode.core.storage.WorkspaceFileRules
import com.x4r.nexcode.core.tools.PatchException
import com.x4r.nexcode.core.tools.UnifiedPatch
import java.io.File

/** One search hit (path + line number + the matching line, redacted upstream). */
data class McpSearchHit(val path: String, val line: Int, val text: String)

/** Summary of a validated proposed diff (never applied). */
data class McpProposeDiffResult(
    val files: List<String>,
    val newFiles: List<String>,
    val deletedFiles: List<String>,
    val totalAddedLines: Int,
    val totalRemovedLines: Int,
    val patchText: String,
)

/** Workspace operations the embedded server may perform. */
interface McpWorkspace {
    fun listFiles(relativeDir: String): List<String>
    fun readFile(relativePath: String): String
    fun searchText(query: String, maxResults: Int): List<McpSearchHit>
    fun repoMap(maxChars: Int): String
    fun proposeDiff(patchText: String): McpProposeDiffResult
}

/**
 * Tool dispatch: validates arguments, enforces the policy allowlist, and
 * returns either a text result or an error message (surfaced to the client
 * as `isError: true`, HTTP 200 — never as a transport error).
 */
class McpToolHandlers(private val workspace: McpWorkspace) {

    /** Calls one allowed tool. Throws IllegalArgumentException on bad input; unknown tools are rejected. */
    fun call(toolName: String, arguments: Map<String, Any?>): String {
        val tool = McpServerPolicy.find(toolName)
            ?: throw IllegalArgumentException("Unknown tool: $toolName")
        return when (tool.name) {
            "list_files" -> {
                val dir = (arguments["dir"] as? String) ?: ""
                workspace.listFiles(dir).joinToString("\n")
            }
            "read_file" -> {
                val path = arguments["path"] as? String
                    ?: throw IllegalArgumentException("read_file requires a \"path\" argument.")
                workspace.readFile(path)
            }
            "search_text" -> {
                val query = arguments["query"] as? String
                    ?: throw IllegalArgumentException("search_text requires a \"query\" argument.")
                if (query.isBlank()) throw IllegalArgumentException("search_text query must not be blank.")
                val maxResults = (arguments["maxResults"] as? Number)?.toInt()?.coerceIn(1, 100) ?: 100
                val hits = workspace.searchText(query, maxResults)
                if (hits.isEmpty()) "(no matches)" else hits.joinToString("\n") { "${it.path}:${it.line}: ${it.text}" }
            }
            "repo_map" -> workspace.repoMap(10_000)
            "propose_diff" -> {
                val patch = arguments["patch"] as? String
                    ?: throw IllegalArgumentException("propose_diff requires a \"patch\" argument.")
                if (patch.isBlank()) throw IllegalArgumentException("propose_diff patch must not be blank.")
                val result = workspace.proposeDiff(patch)
                buildString {
                    append("Diff validated (NOT applied). Files: ${result.files.size} ")
                    append("(${result.newFiles.size} new, ${result.deletedFiles.size} deleted), ")
                    append("+${result.totalAddedLines}/-${result.totalRemovedLines} lines.\n")
                    result.files.forEach { append("  $it\n") }
                    append("Apply this diff yourself; the server never writes files.")
                }
            }
            else -> throw IllegalArgumentException("Tool not implemented: ${tool.name}")
        }
    }
}

/** Real [McpWorkspace] over a workspace directory (java.io.File). */
class FileMcpWorkspace(private val root: File) : McpWorkspace {

    override fun listFiles(relativeDir: String): List<String> {
        val dir = resolveDir(relativeDir)
        val files = dir.listFiles() ?: return emptyList()
        return files
            .filter { !AgentWorkspaceContextBuilder.isExcludedDirectory(it.name) }
            .filter { it.isFile || it.isDirectory }
            .mapNotNull { child ->
                val rel = relativePath(child) ?: return@mapNotNull null
                if (child.isDirectory) "$rel/" else rel
            }
            .filterNot { AgentWorkspaceContextBuilder.isSensitiveFile(it.trimEnd('/')) }
            .sorted()
            .take(MAX_LIST_ENTRIES)
    }

    override fun readFile(relativePath: String): String {
        val safe = WorkspaceFileRules.normalizeRelativePath(relativePath)
        if (AgentWorkspaceContextBuilder.isSensitiveFile(safe)) {
            throw IllegalArgumentException("Refused: $relativePath is a sensitive file.")
        }
        val file = File(root, safe)
        if (!file.isFile) throw IllegalArgumentException("Not a file in the workspace: $relativePath")
        if (file.length() > MAX_READ_BYTES) {
            throw IllegalArgumentException("File exceeds the ${MAX_READ_BYTES}-byte read limit: $relativePath")
        }
        return file.readText(Charsets.UTF_8)
    }

    override fun searchText(query: String, maxResults: Int): List<McpSearchHit> {
        val hits = mutableListOf<McpSearchHit>()
        val needle = query.lowercase()
        walkFiles(root).forEach { file ->
            if (hits.size >= maxResults) return@forEach
            if (file.length() > MAX_READ_BYTES) return@forEach
            val rel = relativePath(file) ?: return@forEach
            if (AgentWorkspaceContextBuilder.isSensitiveFile(rel)) return@forEach
            val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrNull() ?: return@forEach
            for ((index, line) in lines.withIndex()) {
                if (line.lowercase().contains(needle)) {
                    hits += McpSearchHit(rel, index + 1, line.trim().take(MAX_HIT_CHARS))
                    if (hits.size >= maxResults) break
                }
            }
        }
        return hits
    }

    override fun repoMap(maxChars: Int): String {
        val entries = walkFiles(root)
            .mapNotNull { file ->
                val rel = relativePath(file) ?: return@mapNotNull null
                if (AgentWorkspaceContextBuilder.isSensitiveFile(rel)) null else FileEntry(rel, emptyList())
            }
            .take(MAX_MAP_FILES)
        return RepoMapGenerator.generate(entries, maxChars)
    }

    override fun proposeDiff(patchText: String): McpProposeDiffResult {
        if (patchText.toByteArray(Charsets.UTF_8).size > MAX_PATCH_BYTES) {
            throw IllegalArgumentException("Patch exceeds the ${MAX_PATCH_BYTES}-byte limit.")
        }
        val files = try {
            UnifiedPatch.parsePatch(patchText)
        } catch (e: PatchException) {
            throw IllegalArgumentException("Invalid unified diff: ${e.message}")
        }
        if (files.isEmpty()) throw IllegalArgumentException("Patch contains no file sections.")
        for (file in files) {
            val safe = runCatching { WorkspaceFileRules.normalizeRelativePath(file.path) }.getOrNull()
                ?: throw IllegalArgumentException("Patch targets an unsafe path: ${file.path}")
            if (AgentWorkspaceContextBuilder.isSensitiveFile(safe)) {
                throw IllegalArgumentException("Patch targets a sensitive file: ${file.path}")
            }
        }
        return McpProposeDiffResult(
            files = files.map { it.path },
            newFiles = files.filter { it.isNewFile }.map { it.path },
            deletedFiles = files.filter { it.isDelete }.map { it.path },
            totalAddedLines = files.sumOf { f -> f.hunks.sumOf { it.added.size } },
            totalRemovedLines = files.sumOf { f -> f.hunks.sumOf { it.removed.size } },
            patchText = patchText,
        )
    }

    private fun resolveDir(relativeDir: String): File {
        if (relativeDir.isBlank()) return root
        val safe = WorkspaceFileRules.normalizeRelativePath(relativeDir)
        val dir = File(root, safe)
        if (!dir.isDirectory) throw IllegalArgumentException("Not a directory in the workspace: $relativeDir")
        return dir
    }

    /** Workspace-relative path of [file], or null when it escapes the root. */
    private fun relativePath(file: File): String? {
        val rootPath = runCatching { root.canonicalPath }.getOrNull() ?: return null
        val filePath = runCatching { file.canonicalPath }.getOrNull() ?: return null
        if (filePath != rootPath && !filePath.startsWith("$rootPath/")) return null
        return filePath.removePrefix("$rootPath/").replace(File.separatorChar, '/')
    }

    /** Depth-first file walk, skipping excluded directories. Bounded. */
    private fun walkFiles(start: File): List<File> {
        val out = mutableListOf<File>()
        val stack = ArrayDeque<File>()
        stack.addLast(start)
        while (stack.isNotEmpty() && out.size < MAX_WALK_FILES) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children.sortedBy { it.name }) {
                if (AgentWorkspaceContextBuilder.isExcludedDirectory(child.name)) continue
                if (child.isDirectory) stack.addLast(child)
                else if (child.isFile) out += child
            }
        }
        return out
    }

    companion object {
        const val MAX_READ_BYTES = 200_000L
        const val MAX_LIST_ENTRIES = 500
        const val MAX_WALK_FILES = 5_000
        const val MAX_MAP_FILES = 2_000
        const val MAX_HIT_CHARS = 200
        const val MAX_PATCH_BYTES = 1_048_576
    }
}
