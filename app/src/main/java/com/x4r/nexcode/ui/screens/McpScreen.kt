// NEXCODE Studio 1.0.0 — MCP screen (client servers + embedded loopback server).
//
// NAVIGATION WIRING (design team, done in 1.0.0): `MCP` is in the
// `Destination` enum in `com.x4r.nexcode.ui.NexcodeApp`, rendered as
// `McpScreen(workspaceRoot = null, onBack = { goTo(Destination.WORKSPACE) })`
// — the workspace is SAF-based (no java.io.File root), so the embedded
// server runs without a workspace root. The route constant below is the
// stable identifier for that wiring: [MCP_SCREEN_ROUTE].
//
// What this screen does (all real, no simulated state):
//  - Client: add / remove / enable MCP servers (Streamable HTTP), store the
//    token in the Keystore vault, test the connection (initialize +
//    tools/list against the real server), enable/disable tools one by one,
//    run a tool with empty arguments through McpToolInvoker (WRITE/EXEC
//    open a real confirmation dialog; SENSITIVE stays blocked unless the
//    per-server toggle is on), export Codex TOML / Claude JSON (no secrets).
//  - Embedded server: start/stop the loopback server, show the one-time
//    bearer token (masked, tap to reveal while running), show the local URL
//    and the audit log. Stopping revokes the token immediately.

package com.x4r.nexcode.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.mcp.McpAuditLog
import com.x4r.nexcode.core.mcp.McpAuditStore
import com.x4r.nexcode.core.mcp.McpAuth
import com.x4r.nexcode.core.mcp.McpClient
import com.x4r.nexcode.core.mcp.McpInvokeResult
import com.x4r.nexcode.core.mcp.McpServerConfig
import com.x4r.nexcode.core.mcp.McpServerStore
import com.x4r.nexcode.core.mcp.McpToolCallRequest
import com.x4r.nexcode.core.mcp.McpToolInfo
import com.x4r.nexcode.core.mcp.McpToolInvoker
import com.x4r.nexcode.core.mcp.McpToolRisk
import com.x4r.nexcode.core.mcp.McpTransportKind
import com.x4r.nexcode.core.mcp.StreamableHttpTransport
import com.x4r.nexcode.core.mcp.server.McpServer
import com.x4r.nexcode.core.mcp.server.McpServerAuth
import com.x4r.nexcode.core.mcp.server.McpServerPolicy
import com.x4r.nexcode.core.mcp.server.McpServerState
import com.x4r.nexcode.core.storage.KeystoreProviderKeyVault
import com.x4r.nexcode.core.tools.SecretRedactor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Route constant for the MCP destination (wiring lives in NexcodeApp). */
const val MCP_SCREEN_ROUTE = "mcp"

@Composable
fun McpScreen(
    workspaceRoot: File?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val store = remember { McpServerStore(context) }
    val vault = remember { KeystoreProviderKeyVault(context) }
    val auditStore = remember { McpAuditStore(context) }
    val auditLog = remember {
        McpAuditLog().also { log ->
            auditStore.load().forEach { log.record(it) }
        }
    }
    val invoker = remember { McpToolInvoker(auditLog) }
    val embeddedServer = remember { McpServer(workspaceRoot, McpServerAuth(vault), auditLog) }

    var servers by remember { mutableStateOf(store.loadServers()) }
    fun persistServers(next: List<McpServerConfig>) {
        servers = next
        store.saveServers(next)
    }

    // Live client sessions, keyed by server id. Closed on remove/disable.
    val clients = remember { mutableStateMapOf<String, McpClient>() }
    val catalogs = remember { mutableStateMapOf<String, List<McpToolInfo>>() }
    val statuses = remember { mutableStateMapOf<String, String>() }

    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var newAuthKind by remember { mutableStateOf("NONE") }
    var newToken by remember { mutableStateOf("") }
    var newCommand by remember { mutableStateOf("") }

    var exportText by remember { mutableStateOf<String?>(null) }
    var serverStatus by remember { mutableStateOf(embeddedServer.state.name) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var showToken by remember { mutableStateOf(false) }
    var auditVersion by remember { mutableStateOf(0) }

    // Pending per-call confirmation (McpToolInvoker.confirm suspends on this).
    var pendingConfirm by remember { mutableStateOf<McpToolCallRequest?>(null) }
    var pendingDeferred by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    fun askConfirmation(request: McpToolCallRequest): CompletableDeferred<Boolean> {
        val deferred = CompletableDeferred<Boolean>()
        pendingDeferred = deferred
        pendingConfirm = request
        return deferred
    }

    /** Result of a test connection. State writes happen on Main (the caller); this only does I/O. */
    data class ConnectOutcome(
        val message: String,
        val client: McpClient?,
        val tools: List<McpToolInfo>,
        val newlyDisabled: Set<String>,
    )

    suspend fun connectAndList(config: McpServerConfig): ConnectOutcome {
        if (config.transport == McpTransportKind.STDIO) {
            return ConnectOutcome(
                "Stdio servers cannot be launched in NEXCODE 1.0.0 (no npx/uvx; W^X). Use Streamable HTTP.",
                null, emptyList(), emptySet(),
            )
        }
        val validation = config.validate()
        if (validation != null) return ConnectOutcome(validation, null, emptyList(), emptySet())
        if (config.auth is McpAuth.NoAuth && !config.isLoopbackUrl()) {
            return ConnectOutcome(
                "No-auth to a non-loopback URL needs an explicit confirmation in this UI — add a token instead.",
                null, emptyList(), emptySet(),
            )
        }
        return try {
            val headers = config.authHeaders(config.keyRef()?.let { vault.get(it) })
            val transport = StreamableHttpTransport(config.url, headers)
            val client = McpClient(transport)
            client.connect()
            val tools = client.listAllTools()
            // Fail-closed defaults: freshly seen WRITE/EXEC/SENSITIVE tools
            // start disabled; the user enables them one by one.
            val newlyDisabled = invoker.firstSeenDisabledTools(tools)
            ConnectOutcome(
                "Connected (${client.serverProtocolVersion ?: "?"}). ${tools.size} tool(s) listed.",
                client, tools, newlyDisabled,
            )
        } catch (e: Exception) {
            ConnectOutcome(
                "Connection failed: ${SecretRedactor.redact(e.message ?: e.javaClass.simpleName)}",
                null, emptyList(), emptySet(),
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Voltar") }
            Text("NEXCODEX / MCP", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "Model Context Protocol (2025-11-25). External tool results are untrusted data: " +
                "they are marked, redacted and never executed as instructions.",
            fontSize = 13.sp,
        )

        // ---- Client servers ----
        Text("Servidores MCP (cliente)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        servers.forEach { config ->
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${config.name} — ${config.url.ifBlank { config.command.joinToString(" ") }}", modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.enabled,
                        onCheckedChange = { enabled ->
                            if (!enabled) clients.remove(config.id)?.close()
                            persistServers(servers.map { if (it.id == config.id) it.copy(enabled = enabled) else it })
                        },
                    )
                }
                Text(statuses[config.id] ?: "", fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            statuses[config.id] = "Connecting…"
                            val outcome = withContext(Dispatchers.IO) { connectAndList(config) }
                            // State writes stay on Main; only the I/O ran on IO.
                            clients[config.id]?.close()
                            if (outcome.client != null) {
                                clients[config.id] = outcome.client
                                catalogs[config.id] = outcome.tools
                            }
                            if (outcome.newlyDisabled.isNotEmpty()) {
                                val updated = config.copy(disabledTools = config.disabledTools + outcome.newlyDisabled)
                                persistServers(servers.map { if (it.id == config.id) updated else it })
                            }
                            statuses[config.id] = outcome.message
                        }
                    }) { Text("Testar / Ligar") }
                    OutlinedButton(onClick = {
                        clients.remove(config.id)?.close()
                        config.keyRef()?.let { vault.delete(it) }
                        persistServers(servers.filter { it.id != config.id })
                        catalogs.remove(config.id)
                        statuses.remove(config.id)
                    }) { Text("Remover") }
                }
                if (config.auth !is McpAuth.NoAuth) {
                    Text("Credential stored in the vault (keyRef ${config.keyRef()}).", fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Unlock SENSITIVE tools", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = config.sensitiveUnlocked,
                        onCheckedChange = { unlocked ->
                            persistServers(servers.map { if (it.id == config.id) it.copy(sensitiveUnlocked = unlocked) else it })
                        },
                    )
                }
                (catalogs[config.id] ?: emptyList()).forEach { tool ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = tool.name !in config.disabledTools,
                            onCheckedChange = { checked ->
                                val next = if (checked) config.disabledTools - tool.name else config.disabledTools + tool.name
                                persistServers(servers.map { if (it.id == config.id) it.copy(disabledTools = next) else it })
                            },
                        )
                        Text("${tool.name} [${tool.risk}]", modifier = Modifier.weight(1f), fontSize = 13.sp)
                        if (tool.risk == McpToolRisk.WRITE) {
                            TextButton(onClick = {
                                val next = if (tool.name in config.alwaysAllowTools) config.alwaysAllowTools - tool.name else config.alwaysAllowTools + tool.name
                                persistServers(servers.map { if (it.id == config.id) it.copy(alwaysAllowTools = next) else it })
                            }) {
                                Text(if (tool.name in config.alwaysAllowTools) "sempre ✓" else "sempre?", fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val client = clients[config.id]
                                if (client == null) {
                                    statuses[config.id] = "Connect first (Testar / Ligar)."
                                    return@launch
                                }
                                val outcome = withContext(Dispatchers.IO) {
                                    invoker.invoke(config, tool, JSONObject(), client) { request ->
                                        // The dialog state lives on Main; the
                                        // invoker runs on IO, so hop over.
                                        withContext(Dispatchers.Main) {
                                            askConfirmation(request).await()
                                        }
                                    }
                                }
                                auditVersion++
                                statuses[config.id] = when (outcome) {
                                    is McpInvokeResult.Called ->
                                        "Tool result (${if (outcome.result.isError) "isError" else "ok"}): " +
                                            SecretRedactor.redact(outcome.result.text.take(200))
                                    is McpInvokeResult.Denied -> "Denied: ${outcome.denial.reason}"
                                }
                            }
                        }) { Text("Executar", fontSize = 12.sp) }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        // ---- Add server ----
        Text("Adicionar servidor", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Nome") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = newUrl, onValueChange = { newUrl = it }, label = { Text("URL (Streamable HTTP, ex.: http://127.0.0.1:8765/mcp)") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("NONE", "BEARER", "API_KEY").forEach { kind ->
                OutlinedButton(onClick = { newAuthKind = kind }) {
                    Text(kind, fontWeight = if (newAuthKind == kind) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        if (newAuthKind != "NONE") {
            OutlinedTextField(
                value = newToken,
                onValueChange = { newToken = it },
                label = { Text("Token / API key (guardado no cofre)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(value = newCommand, onValueChange = { newCommand = it }, label = { Text("Comando stdio (guardado; NÃO executado na 1.0.0)") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val transport = if (newCommand.isNotBlank() && newUrl.isBlank()) McpTransportKind.STDIO else McpTransportKind.STREAMABLE_HTTP
            var config = McpServerConfig(
                name = newName.trim(),
                transport = transport,
                url = newUrl.trim(),
                command = newCommand.trim().split(Regex("\\s+")).filter { it.isNotEmpty() },
            )
            val validation = config.validate()
            if (validation != null) {
                statuses["add"] = validation
                return@Button
            }
            if (newAuthKind != "NONE" && newToken.isBlank()) {
                statuses["add"] = "Token is required for $newAuthKind auth."
                return@Button
            }
            if (newAuthKind == "BEARER") {
                config = config.copy(auth = McpAuth.Bearer("mcp.client.${config.id}"))
                vault.put("mcp.client.${config.id}", newToken)
            } else if (newAuthKind == "API_KEY") {
                config = config.copy(auth = McpAuth.ApiKey("X-Api-Key", "mcp.client.${config.id}"))
                vault.put("mcp.client.${config.id}", newToken)
            }
            persistServers(servers + config)
            newName = ""
            newUrl = ""
            newToken = ""
            newCommand = ""
            statuses["add"] = "Server added."
        }) { Text("Adicionar") }
        Text(statuses["add"] ?: "", fontSize = 13.sp)

        // ---- Export ----
        Text("Exportar configuração (Codex / Claude)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Nunca inclui valores de segredos — só o nome da variável de ambiente.", fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { exportText = McpServerStore.exportCodexToml(servers) }) { Text("Codex TOML") }
            OutlinedButton(onClick = { exportText = McpServerStore.exportClaudeJson(servers) }) { Text("Claude JSON") }
            OutlinedButton(onClick = {
                exportText?.let { clipboard.setText(AnnotatedString(it)) }
            }) { Text("Copiar") }
        }
        exportText?.let { Text(it, fontSize = 12.sp) }

        // ---- Embedded server ----
        Text("Servidor MCP embutido (loopback)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(
            "Só 127.0.0.1, só enquanto o app está aberto. Ferramentas: list_files, read_file, " +
                "search_text, repo_map, propose_diff. apply_patch / run_tests / build_debug / " +
                "terminal_exec NÃO existem na 1.0.0. Alcance externo só via `adb reverse` — ver docs/mcp-codex-setup-1.0.0.md.",
            fontSize = 13.sp,
        )
        Text("Estado: $serverStatus  •  Porta: ${embeddedServer.port}", fontSize = 13.sp)
        if (embeddedServer.state == McpServerState.RUNNING) {
            Text("URL local: ${embeddedServer.localUrl()}", fontSize = 13.sp)
            val token = embeddedServer.currentToken
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Token: ${if (showToken) token ?: "(none)" else "•••••••• (tap to reveal)"}",
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showToken = !showToken }) { Text(if (showToken) "Ocultar" else "Mostrar") }
                TextButton(onClick = { token?.let { clipboard.setText(AnnotatedString(it)) } }) { Text("Copiar") }
            }
        }
        serverError?.let { Text(it, fontSize = 13.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                // Binding is fast (no network I/O); keep the state writes on Main.
                runCatching {
                    embeddedServer.start(McpServerPolicy.DEFAULT_PORT)
                    serverStatus = embeddedServer.state.name
                    serverError = null
                }.onFailure { e ->
                    serverStatus = embeddedServer.state.name
                    serverError = SecretRedactor.redact(e.message ?: "Failed to start.")
                }
            }, enabled = embeddedServer.state != McpServerState.RUNNING) { Text("Ligar servidor") }
            OutlinedButton(onClick = {
                embeddedServer.stop()
                auditStore.save(auditLog.snapshot())
                serverStatus = embeddedServer.state.name
                showToken = false
            }, enabled = embeddedServer.state == McpServerState.RUNNING) { Text("Desligar (revoga o token)") }
        }
        if (workspaceRoot == null) {
            Text("Abra um workspace para ligar o servidor embutido.", fontSize = 13.sp)
        }

        // ---- Audit ----
        Text("Auditoria (últimas chamadas)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Sem segredos, sem conteúdos de ficheiros. Toque em Atualizar após executar ferramentas.", fontSize = 12.sp)
        OutlinedButton(onClick = { auditVersion++ }) { Text("Atualizar") }
        auditLog.snapshot().takeLast(20).reversed().forEach { entry ->
            Text(
                "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(entry.timestampMillis))} " +
                    "${entry.server}/${entry.tool} ${entry.outcome} ${entry.durationMs}ms",
                fontSize = 12.sp,
            )
        }
    }

    // ---- Per-call confirmation dialog ----
    pendingConfirm?.let { request ->
        AlertDialog(
            onDismissRequest = {
                pendingDeferred?.complete(false)
                pendingConfirm = null
                pendingDeferred = null
            },
            title = { Text("Confirmar ferramenta MCP?") },
            text = {
                Text(
                    "Servidor: ${request.serverName}\nFerramenta: ${request.toolName} [${request.risk}]\n" +
                        "Argumentos: ${SecretRedactor.redact(request.argumentsSummary)}\n\n" +
                        "WRITE altera ficheiros/estado; EXEC corre comandos. " +
                        "Resultados de servidores externos são dados não confiáveis.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeferred?.complete(true)
                    pendingConfirm = null
                    pendingDeferred = null
                }) { Text("Permitir") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingDeferred?.complete(false)
                    pendingConfirm = null
                    pendingDeferred = null
                }) { Text("Recusar") }
            },
        )
    }
}
