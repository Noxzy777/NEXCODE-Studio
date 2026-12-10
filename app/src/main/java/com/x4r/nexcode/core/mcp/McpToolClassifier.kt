// NEXCODE Studio 1.0.0 — MCP tool risk classification.
//
// Decided by the NEXCODE, NEVER by the server. A server's `annotations`
// (e.g. readOnlyHint) are untrusted suggestions and are ignored here:
// a tool that claims to be read-only but is named `delete_file` is
// classified by its name. Unknown tools fail closed to WRITE (confirmation
// required). This is the same fail-closed posture as the agent's
// WAITING_APPROVAL steps (AgentPlan).

package com.x4r.nexcode.core.mcp

/** Risk class of one MCP tool, as judged by the NEXCODE. */
enum class McpToolRisk {
    /** Reads data only. May run without confirmation, within the caps. */
    READ,

    /** Changes files, configuration or external state. Confirmation per call. */
    WRITE,

    /** Runs commands / code / network. Confirmation per call, always (no "always allow"). */
    EXEC,

    /** Touches secrets, credentials, keystore, or data outside the workspace. Blocked by default. */
    SENSITIVE,
}

/**
 * One tool in a server's catalog (as ingested from `tools/list`).
 * [description] is truncated at ingestion; [inputSchema] is the raw JSON
 * Schema object (validated to be an object at ingestion time).
 */
data class McpToolInfo(
    val name: String,
    val description: String,
    val inputSchema: String,
    val risk: McpToolRisk,
)

/**
 * Pure classifier: name-based heuristics only. Server annotations are
 * deliberately NOT an input — see the file doc.
 */
object McpToolClassifier {

    private val READ_PREFIXES = listOf(
        "read_", "list_", "get_", "fetch_", "search_", "describe_", "show_",
        "check_", "inspect_", "view_", "cat_", "stat_", "find_",
    )
    // propose_diff is deliberately NOT here: the architecture classifies it
    // WRITE (it produces a change, even though it applies nothing), so an
    // unknown-name default of WRITE keeps client and server consistent.
    private val READ_NAMES = setOf("repo_map", "list_files", "read_file", "search_text")

    private val SENSITIVE_WORDS = listOf(
        "secret", "credential", "password", "passwd", "token", "apikey", "api_key",
        "private_key", "privatekey", "keystore", "vault", "auth", "sign", "certificate",
    )
    private val EXEC_WORDS = listOf(
        "exec", "execute", "run", "shell", "terminal", "command", "build", "test",
        "deploy", "install", "eval", "spawn", "script",
    )
    private val WRITE_WORDS = listOf(
        "write", "edit", "create", "update", "delete", "remove", "apply", "patch",
        "save", "move", "rename", "copy", "mkdir", "upload", "set_", "put_",
    )

    /**
     * Classifies a tool by name. Precedence: SENSITIVE > EXEC > WRITE > READ,
     * with unknown names failing closed to WRITE.
     */
    fun classify(toolName: String): McpToolRisk {
        val lower = toolName.lowercase()
        if (SENSITIVE_WORDS.any { lower.contains(it) }) return McpToolRisk.SENSITIVE
        if (EXEC_WORDS.any { lower.contains(it) }) return McpToolRisk.EXEC
        if (WRITE_WORDS.any { lower.contains(it) }) return McpToolRisk.WRITE
        if (toolName in READ_NAMES) return McpToolRisk.READ
        if (READ_PREFIXES.any { lower.startsWith(it) }) return McpToolRisk.READ
        // Unknown tool: fail closed — the user must confirm before it runs.
        return McpToolRisk.WRITE
    }

    /** Whether this risk class may run without a per-call confirmation. */
    fun requiresConfirmation(risk: McpToolRisk): Boolean = risk != McpToolRisk.READ

    /** Whether this risk class may ever be "always allowed" by the user. */
    fun mayBeAlwaysAllowed(risk: McpToolRisk): Boolean = risk == McpToolRisk.WRITE
}
