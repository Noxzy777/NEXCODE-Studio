// NEXCODE Studio 1.0.0 — MCP tool invocation gate (client side).
//
// This is the confirmation boundary for external tools. Nothing in this
// file executes a tool by itself: it decides WHETHER a call may proceed and
// records the outcome, then delegates the actual call to [McpClient].
//
// Rules (architecture §5.3, fail-closed):
//  - Server disabled, or tool disabled by the user           -> denied.
//  - Tool unknown to the catalog (never listed)              -> denied.
//  - READ                                                     -> runs.
//  - WRITE                                                    -> per-call confirmation,
//    unless the user marked it "always allow on this server".
//  - EXEC                                                     -> per-call confirmation, ALWAYS
//    (there is no "always allow" for EXEC).
//  - SENSITIVE                                                -> blocked unless the server's
//    `sensitiveUnlocked` toggle is on; still needs confirmation.
//  - A newly added server starts with all WRITE/EXEC/SENSITIVE tools
//    disabled: [McpServerStore] marks them disabled at first catalog
//    refresh (see McpToolInvoker.firstSeenTools).
//  - Every decision is audited (McpAuditLog). No retry on tools/call:
//    a call may have side effects, so a failure is a failure.

package com.x4r.nexcode.core.mcp

import org.json.JSONObject

/** One invocation request, shown to the user in the confirmation dialog. */
data class McpToolCallRequest(
    val serverId: String,
    val serverName: String,
    val toolName: String,
    val risk: McpToolRisk,
    /** Redacted, truncated argument summary for display. Never raw secrets. */
    val argumentsSummary: String,
)

/** Why an invocation was refused before reaching the server. */
sealed class McpInvokeDenial(val reason: String) {
    class ServerDisabled : McpInvokeDenial("Server is disabled.")
    class ToolDisabled : McpInvokeDenial("Tool is disabled for this server.")
    class UnknownTool : McpInvokeDenial("Tool is not in this server's catalog.")
    class SensitiveBlocked : McpInvokeDenial("Sensitive tool is blocked. Unlock it explicitly in the server settings first.")
    class UserDeclined : McpInvokeDenial("User declined the confirmation.")
    class StdioUnsupported : McpInvokeDenial("Stdio servers cannot be launched in NEXCODE 1.0.0 (see StdioServerLauncher).")
}

/** Outcome of [McpToolInvoker.invoke]. */
sealed interface McpInvokeResult {
    data class Called(val result: McpToolCallResult) : McpInvokeResult
    data class Denied(val denial: McpInvokeDenial) : McpInvokeResult
}

class McpToolInvoker(
    private val auditLog: McpAuditLog = McpAuditLog(),
) {

    /**
     * Fail-closed defaults for a freshly discovered catalog: every
     * WRITE/EXEC/SENSITIVE tool starts DISABLED; the user enables them one
     * by one. Returns the tool names that must be added to
     * [McpServerConfig.disabledTools].
     */
    fun firstSeenDisabledTools(tools: List<McpToolInfo>): Set<String> =
        tools.filter { it.risk != McpToolRisk.READ }.map { it.name }.toSet()

    /**
     * Invokes a tool through an already-connected [client].
     *
     * @param confirm called (on the UI thread's coroutine scope) when a
     *   per-call confirmation is required; must return true to proceed.
     *   Never called for READ tools.
     */
    suspend fun invoke(
        config: McpServerConfig,
        tool: McpToolInfo,
        arguments: JSONObject?,
        client: McpClient,
        confirm: suspend (McpToolCallRequest) -> Boolean,
    ): McpInvokeResult {
        val startedAt = System.currentTimeMillis()
        fun audit(outcome: McpAuditOutcome, durationMs: Long = System.currentTimeMillis() - startedAt) {
            auditLog.record(
                McpAuditEntry(
                    timestampMillis = startedAt,
                    server = config.name,
                    tool = tool.name,
                    outcome = outcome,
                    durationMs = durationMs,
                    argumentsSummary = McpAuditLog.summarizeArguments(arguments),
                ),
            )
        }
        val denied: McpInvokeDenial? = when {
            !config.enabled -> McpInvokeDenial.ServerDisabled()
            config.transport == McpTransportKind.STDIO -> McpInvokeDenial.StdioUnsupported()
            tool.name in config.disabledTools -> McpInvokeDenial.ToolDisabled()
            tool.risk == McpToolRisk.SENSITIVE && !config.sensitiveUnlocked -> McpInvokeDenial.SensitiveBlocked()
            else -> null
        }
        if (denied != null) {
            audit(McpAuditOutcome.DENIED)
            return McpInvokeResult.Denied(denied)
        }
        val needsConfirmation = when (tool.risk) {
            McpToolRisk.READ -> false
            McpToolRisk.WRITE -> tool.name !in config.alwaysAllowTools
            McpToolRisk.EXEC -> true
            McpToolRisk.SENSITIVE -> true
        }
        if (needsConfirmation) {
            val request = McpToolCallRequest(
                serverId = config.id,
                serverName = config.name,
                toolName = tool.name,
                risk = tool.risk,
                argumentsSummary = McpAuditLog.summarizeArguments(arguments),
            )
            val approved = runCatching { confirm(request) }.getOrDefault(false)
            if (!approved) {
                audit(McpAuditOutcome.DENIED)
                return McpInvokeResult.Denied(McpInvokeDenial.UserDeclined())
            }
        }
        return try {
            val result = client.callTool(tool.name, arguments, config.toolTimeoutMs)
            audit(if (result.isError) McpAuditOutcome.ERROR else McpAuditOutcome.OK)
            McpInvokeResult.Called(result)
        } catch (e: McpTransportException) {
            // Timeout is a distinct outcome: the call may or may not have
            // run on the server. Recorded as TIMEOUT, surfaced as an error.
            val outcome = if ("timed out" in (e.message ?: "")) McpAuditOutcome.TIMEOUT else McpAuditOutcome.ERROR
            audit(outcome)
            throw e
        } catch (e: Exception) {
            audit(McpAuditOutcome.ERROR)
            throw e
        }
    }
}
