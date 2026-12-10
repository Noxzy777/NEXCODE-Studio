// NEXCODE Studio 1.0.0 — embedded MCP server: tool policy.
//
// MVP allowlist (architecture §6.2, Phase 2B): READ tools + propose_diff
// ONLY. apply_patch, run_tests, build_debug and terminal_exec are NOT
// registered here — they enter in Phase 2C after a dedicated security
// review, with per-call confirmation. terminal_exec stays DISABLED BY
// DEFAULT even then. Nothing in this file can enable a tool that is not
// listed below: the endpoint dispatches only through this policy.

package com.x4r.nexcode.core.mcp.server

import com.x4r.nexcode.core.mcp.McpLimits

/** Risk class of an embedded-server tool (same vocabulary as the client). */
enum class McpServerToolRisk { READ, WRITE }

/** One tool the embedded server exposes. */
data class McpServerTool(
    val name: String,
    val description: String,
    val inputSchema: String,
    val risk: McpServerToolRisk,
)

object McpServerPolicy {

    /** Default port, documented in the Codex setup guide (collision -> clear error, no silent fallback). */
    const val DEFAULT_PORT = 8765

    /** The single HTTP path the server answers on. Everything else is 404/405. */
    const val ENDPOINT_PATH = "/mcp"

    /** Tools exposed in the 1.0.0 MVP. Nothing else is dispatchable. */
    val TOOLS: List<McpServerTool> = listOf(
        McpServerTool(
            name = "list_files",
            description = "List files in the open workspace (relative paths only). Respects excluded directories and never lists sensitive files.",
            inputSchema = """{"type":"object","properties":{"dir":{"type":"string","description":"Workspace-relative directory, empty for the root"}},"additionalProperties":false}""",
            risk = McpServerToolRisk.READ,
        ),
        McpServerTool(
            name = "read_file",
            description = "Read one workspace file as text (max 200 KB, truncated). Refuses sensitive files and paths outside the workspace.",
            inputSchema = """{"type":"object","properties":{"path":{"type":"string","description":"Workspace-relative file path"}},"required":["path"],"additionalProperties":false}""",
            risk = McpServerToolRisk.READ,
        ),
        McpServerTool(
            name = "search_text",
            description = "Search file contents in the workspace (plain substring, case-insensitive). Max 100 results; files over 200 KB are skipped.",
            inputSchema = """{"type":"object","properties":{"query":{"type":"string"},"maxResults":{"type":"integer"}},"required":["query"],"additionalProperties":false}""",
            risk = McpServerToolRisk.READ,
        ),
        McpServerTool(
            name = "repo_map",
            description = "Compact map of the open workspace (file paths, tiered by the 10 000-character budget).",
            inputSchema = """{"type":"object","properties":{},"additionalProperties":false}""",
            risk = McpServerToolRisk.READ,
        ),
        McpServerTool(
            name = "propose_diff",
            description = "Validate a unified diff against the workspace and return a per-file summary. NEVER applies anything: the caller decides and applies the diff itself.",
            inputSchema = """{"type":"object","properties":{"patch":{"type":"string","description":"Unified diff text"}},"required":["patch"],"additionalProperties":false}""",
            risk = McpServerToolRisk.WRITE,
        ),
    )

    /** Tools NOT exposed in 1.0.0, and why (shown in the UI / audit, never silently added). */
    val NOT_EXPOSED: Map<String, String> = mapOf(
        "apply_patch" to "Phase 2C: needs per-call confirmation on the phone.",
        "run_tests" to "Phase 2C: needs per-call confirmation on the phone.",
        "build_debug" to "Phase 2C: needs per-call confirmation on the phone.",
        "terminal_exec" to "Phase 2C, DISABLED BY DEFAULT: arbitrary shell execution; per-call confirmation + ShellPolicy.",
    )

    fun find(name: String): McpServerTool? = TOOLS.firstOrNull { it.name == name }

    fun isAllowed(name: String): Boolean = find(name) != null

    /** Max tools/call per minute per token (architecture §6.4); excess -> 429. */
    val rateLimitPerMinute: Int get() = McpLimits.SERVER_RATE_LIMIT_PER_MINUTE
}
