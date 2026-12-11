package com.x4r.nexcode.ui.state

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.x4r.nexcode.core.agent.AgentPlan
import com.x4r.nexcode.core.agent.AgentApprovalRequest
import com.x4r.nexcode.core.agent.AgentEngine
import com.x4r.nexcode.core.agent.AgentEngineState
import com.x4r.nexcode.core.agent.WorkspaceToolRouting
import com.x4r.nexcode.core.agent.workspaceToolRegistry
import com.x4r.nexcode.core.agent.AgentPlanner
import com.x4r.nexcode.core.agent.AgentResponseParser
import com.x4r.nexcode.core.agent.AgentWorkspaceContextBuilder
import com.x4r.nexcode.core.agent.AgentWorkspaceDirectorySnapshot
import com.x4r.nexcode.core.agent.AgentWorkspaceFileSnapshot
import com.x4r.nexcode.core.agent.AgentWorkspaceSnapshot
import com.x4r.nexcode.core.ai.AiControlCenterSettings
import com.x4r.nexcode.core.ai.AiControlCenterSettingsStore
import com.x4r.nexcode.core.ai.AiRequest
import com.x4r.nexcode.core.ai.HttpAiProvider
import com.x4r.nexcode.core.ai.ProviderTestStatus
import com.x4r.nexcode.core.ai.ProviderTestStatusStore
import com.x4r.nexcode.core.diff.DiffHunk
import com.x4r.nexcode.core.diff.TextDiff
import com.x4r.nexcode.core.editor.DiagnosticSeverity
import com.x4r.nexcode.core.editor.DocumentTabs
import com.x4r.nexcode.core.editor.EditHistory
import com.x4r.nexcode.core.editor.EditorDiagnostics
import com.x4r.nexcode.core.editor.OpenDocument
import com.x4r.nexcode.core.env.AndroidOnDeviceBuildEngine
import com.x4r.nexcode.core.env.AndroidBuildToolchain
import com.x4r.nexcode.core.env.AndroidSdkInstaller
import com.x4r.nexcode.core.env.AndroidSdkRepository
import com.x4r.nexcode.core.env.LinuxEnvironmentState
import com.x4r.nexcode.core.env.LinuxEnvironmentStatus
import com.x4r.nexcode.core.env.LocalLinuxEnvironment
import com.x4r.nexcode.core.env.TermuxPackageInstaller
import com.x4r.nexcode.core.env.PocketLinuxRuntime
import com.x4r.nexcode.core.env.PocketLinuxDistribution
import com.x4r.nexcode.core.env.PocketLinuxDistroInstaller
import com.x4r.nexcode.core.model.ChatMessage
import com.x4r.nexcode.core.model.MessageRole
import com.x4r.nexcode.core.providers.ChatSession
import com.x4r.nexcode.core.providers.ProviderConfig
import com.x4r.nexcode.core.providers.formatProviderErrorMessage
import com.x4r.nexcode.core.repomap.FileEntry
import com.x4r.nexcode.core.repomap.RepoMapCache
import com.x4r.nexcode.core.repomap.RepoMapGenerator
import com.x4r.nexcode.core.repomap.RepoSymbolExtractor
import com.x4r.nexcode.core.repomap.SymbolOccurrence
import com.x4r.nexcode.core.storage.FileCheckpointStore
import com.x4r.nexcode.core.storage.KeystoreProviderKeyVault
import com.x4r.nexcode.core.storage.OpenWorkspaceFile
import com.x4r.nexcode.core.storage.ProviderConfigStore
import com.x4r.nexcode.core.storage.SharedPreferencesChatSessionStore
import com.x4r.nexcode.core.storage.WorkspaceEntry
import com.x4r.nexcode.core.storage.WorkspaceFileRules
import com.x4r.nexcode.core.storage.WorkspaceRepository
import com.x4r.nexcode.core.storage.WorkspaceSearchMatch
import com.x4r.nexcode.core.storage.WorkspaceSearchReport
import com.x4r.nexcode.core.storage.WorkspaceSummary
import com.x4r.nexcode.core.tools.SecretRedactor
import com.x4r.nexcode.core.tools.ShellPolicy
import com.x4r.nexcode.core.tools.UnifiedPatch
import com.x4r.nexcode.feature.shizuku.NexcodeShizukuManager
import com.x4r.nexcode.feature.shizuku.ShizukuState
import com.x4r.nexcode.feature.terminal.TerminalManager
import com.x4r.nexcode.feature.terminal.TerminalSessionUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class ExplorerTreeItem(
    val entry: WorkspaceEntry,
    val depth: Int,
    val expanded: Boolean,
    val selected: Boolean
)

private data class LinuxTerminalPolicy(
    val workspaceDirectory: java.io.File,
    val guestRoot: java.io.File,
    val guestHome: java.io.File,
    val prefix: java.io.File
)

private fun rewriteGuestPath(command: String, guestPath: String, hostPath: String): String {
    val boundaryPattern = Regex("(?<![A-Za-z0-9_./:-])${Regex.escape(guestPath)}(?=$|[^A-Za-z0-9_.-])")
    return boundaryPattern.replace(command) { hostPath }
}

data class NexcodeUiState(
    val workspace: WorkspaceSummary? = null,
    val directoryEntries: Map<String, List<WorkspaceEntry>> = emptyMap(),
    val expandedDirectories: Set<String> = emptySet(),
    val selectedDirectoryId: String? = null,
    val openFile: OpenWorkspaceFile? = null,
    val isDirty: Boolean = false,
    // Fase A: abas de documentos (o conteúdo de cada aba vive em DocumentTabs,
    // por isso trocar de aba nunca perde edições não salvas de outra aba).
    val tabs: List<OpenDocument> = emptyList(),
    val activeTabId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    // Histórico do painel de IA vive no ViewModel (AUD-H01): sobrevive a rotação.
    val chatMessages: List<ChatMessage> = listOf(
        ChatMessage(
            MessageRole.SYSTEM,
            "Nenhum provedor de IA está conectado. O painel já está preparado, mas ainda não envia solicitações externas."
        )
    ),
    val isSaving: Boolean = false,
    val isLoading: Boolean = false,
    val loadingFileDocumentId: String? = null,
    val loadingDirectories: Set<String> = emptySet(),
    val pendingOpenFile: WorkspaceEntry? = null,
    val showUnsavedDialog: Boolean = false,
    val errorMessage: String? = null,
    /** Redacted technical detail behind the generic [errorMessage] (0.9.9, L-12):
     * shown only behind an expandable "detalhes" in the UI, never inline. */
    val errorDetail: String? = null,
    val noticeMessage: String? = null,
    val searchReport: WorkspaceSearchReport? = null,
    val searchQuery: String = "",
    val searchMatchCase: Boolean = false,
    val isSearching: Boolean = false,
    val searchError: String? = null,
    // ---- Redesign: editor mode tabs, bottom panel, output log -------------
    val editorTab: EditorTab = EditorTab.CODE,
    val bottomPanelTab: BottomPanelTab = BottomPanelTab.TERMINAL,
    val bottomPanelExpanded: Boolean = false,
    val outputLines: List<String> = emptyList(),
    /** Build/terminal output is redacted before display (0.9.9, L-14).
     * Toggleable from Settings (turning it off asks for confirmation). */
    val outputRedactionEnabled: Boolean = true,
    val isBuilding: Boolean = false,
    // ---- Redesign: providers / sessions / agent / diffs -------------------
    val providerConfigs: List<ProviderConfig> = emptyList(),
    val activeProviderId: String? = null,
    /** AI Control Center preferences (1.0.0): context caps, system prompts, toggles. */
    val aiSettings: AiControlCenterSettings = AiControlCenterSettings.DEFAULT,
    /** Last probe result per provider id (1.0.0, spec §6.4). Absent = never tested. */
    val providerTestStatuses: Map<String, ProviderTestStatus> = emptyMap(),
    /** Provider ids with a probe currently running (drives the "testando…" state). */
    val testingProviderIds: Set<String> = emptySet(),
    val chatSessions: List<ChatSession> = emptyList(),
    val activeSessionId: String? = null,
    val isStreaming: Boolean = false,
    val isAgentRunning: Boolean = false,
    val pendingAgentApproval: AgentApprovalRequest? = null,
    val isAgentApplying: Boolean = false,
    val agentPlan: AgentPlan? = null,
    val proposedDiffs: List<ProposedDiff> = emptyList(),
    val pendingCloseTabId: String? = null,
    // ---- Redesign: code graph / terminal / Shizuku / Linux ---------------
    val codeGraphStatus: String? = null,
    val codeGraphRepoMap: String = "",
    val codeGraphUsages: List<SymbolOccurrence> = emptyList(),
    val terminalSessions: List<TerminalSessionUi> = emptyList(),
    val activeTerminalId: String? = null,
    val shizukuState: ShizukuState = ShizukuState.UNKNOWN,
    val linuxStatus: LinuxEnvironmentStatus? = null,
    val linuxDistroStatuses: Map<String, String> = emptyMap(),
    val installingLinuxDistro: String? = null,
    val previewAssetRoot: String? = null,
    val previewAssetWorkspaceUri: String? = null,
    val previewAssetRevision: Int = 0,
    val isPreparingPreviewAssets: Boolean = false,
    val previewAssetMessage: String? = null,
    val androidSdkStatus: String? = null,
    val isInstallingAndroidSdk: Boolean = false,
    val androidSdkDownloadedBytes: Long = 0L,
    val androidSdkTotalBytes: Long? = null
) {
    val selectedDirectoryCanCreateChildren: Boolean
        get() {
            val currentWorkspace = workspace ?: return false
            val id = selectedDirectoryId ?: currentWorkspace.rootDocumentId
            if (id == currentWorkspace.rootDocumentId) return currentWorkspace.canCreateChildren
            return directoryEntries.values.flatten().firstOrNull { it.documentId == id && it.isDirectory }
                ?.canCreateChildren == true
        }

    val selectedDirectoryName: String
        get() {
            val workspace = workspace ?: return "No workspace"
            val id = selectedDirectoryId ?: workspace.rootDocumentId
            if (id == workspace.rootDocumentId) return workspace.displayName
            return directoryEntries.values.flatten().firstOrNull { it.documentId == id }?.name
                ?: workspace.displayName
        }
}

enum class PendingFileDecision { SAVE, DISCARD, CANCEL }

/** Editor mode tabs (REDESIGN.md R3): Chat is a tab, not a permanent split. */
enum class EditorTab { CODE, CHAT, PREVIEW }

/** Bottom panel tabs (REDESIGN.md R4): terminal / output / problems, collapsible. */
enum class BottomPanelTab { TERMINAL, OUTPUT, PROBLEMS }

private val proposalsId = java.util.concurrent.atomic.AtomicLong(0L)

/** A diff proposed by the agent for one workspace-relative file, reviewable per hunk. */
data class ProposedDiff(
    val id: String,
    val path: String,
    val oldContent: String,
    val newContent: String,
    val hunks: List<DiffHunk>,
    val applied: Boolean = false,
    val discarded: Boolean = false,
    val documentId: String,
    val workspaceTreeUri: String,
    val workspaceRootDocumentId: String,
    val baseSha256: String,
    val baseLastModifiedMillis: Long?,
    val baseSizeBytes: Long?,
    val mimeType: String,
    val canDelete: Boolean,
    val checkpointContent: String = oldContent
)

/** Result of redacting a user prompt before it is stored or shown (0.9.9, H-03). */
data class RedactedPrompt(val text: String, val wasRedacted: Boolean)

/**
 * Redacts a user chat prompt BEFORE it enters [NexcodeUiState.chatMessages]
 * or is persisted (0.9.9, H-03). The user sees the redacted version, and
 * [wasRedacted] drives the warning that a possible secret was removed.
 */
fun redactUserPrompt(prompt: String): RedactedPrompt {
    val redacted = SecretRedactor.redact(prompt)
    return RedactedPrompt(redacted, redacted != prompt)
}

/**
 * Counts ERROR diagnostics for the VERIFY step (s5) over the files the agent
 * actually changed (1.0.0, spec §2 / Apêndice A — observation checked, NOT a bug).
 *
 * The spec asked to verify whether [resolveAgentReview] diagnoses the OLD
 * content: it does not. By the time the review runs, [ProposedDiff.oldContent]
 * already holds the content just written to disk — [NexcodeViewModel.applyProposedDiff]
 * reassigns it (`oldContent = newContent`) before calling the review, while
 * [ProposedDiff.checkpointContent] keeps the pre-apply original. So the
 * filter `oldContent != checkpointContent` selects exactly the changed files,
 * and the diagnostics run over the APPLIED code. The field name is misleading
 * (it means "current content at review time"), so the rule is pinned here in
 * a pure, unit-tested function instead of inline in the review: a diff whose
 * oldContent is the new (fixed) content must yield its errors, and an
 * unchanged diff (oldContent == checkpointContent) is never diagnosed.
 * Warnings and infos never fail VERIFY — only ERROR counts.
 */
fun countVerifyDiagnosticsErrors(diffs: List<ProposedDiff>): Int =
    diffs.filter { it.oldContent != it.checkpointContent }
        .flatMap { EditorDiagnostics.analyze(it.oldContent) }
        .count { it.severity == DiagnosticSeverity.ERROR }

/**
 * KeyRef resolution for saving a provider (0.9.9, H-01): when the user edits
 * a provider without retyping the key, the stored keyRef of the config with
 * the same id is preserved — the old code dropped it and orphaned the
 * ciphertext in the vault. A freshly typed key always wins and gets a new
 * (or the existing) keyRef.
 */
fun resolveSavedKeyRef(
    existingConfigs: List<ProviderConfig>,
    incoming: ProviderConfig,
    apiKey: String?
): String? {
    if (!apiKey.isNullOrBlank()) return incoming.keyRef ?: "key-${incoming.id}"
    return existingConfigs.firstOrNull { it.id == incoming.id }?.keyRef
        ?: incoming.keyRef
}

/**
 * Technical detail for a failure, safe to show behind an expandable
 * "detalhes" (0.9.9, L-12): redacted, capped, and never containing an
 * absolute path — the generic message shown inline carries no detail at all.
 */
fun errorDetailFor(error: Throwable?): String? {
    val raw = error?.message?.takeIf { it.isNotBlank() } ?: return null
    // Never expose an absolute path (L-12): replace path-looking tokens
    // with a placeholder before the detail can reach the UI.
    val withoutPaths = raw.replace(
        Regex("""(?<![A-Za-z0-9_])/(?:[A-Za-z0-9_.\-]+/)+[A-Za-z0-9_.\-]*"""),
        "[caminho]"
    )
    val redacted = SecretRedactor.redact(withoutPaths).trim().take(300)
    return redacted.ifBlank { null }
}

/**
 * One build/terminal output line, redacted when redaction is on (0.9.9,
 * L-14). Pure so the rule is unit-testable; [NexcodeViewModel.appendOutput]
 * is the only caller.
 */
fun redactOutputLine(line: String, redactionEnabled: Boolean): String =
    if (redactionEnabled) SecretRedactor.redact(line) else line

class NexcodeViewModel(private val application: Application) : AndroidViewModel(application) {
    private val repository = WorkspaceRepository(application)
    private var searchJob: Job? = null
    private var searchGeneration: Long = 0L
    private var fileOpenGeneration: Long = 0L
    // Fase A: abas + undo/redo. O histórico é reiniciado a cada troca de arquivo.
    private val documentTabs = DocumentTabs()
    private val tabMimeTypes = mutableMapOf<String, String>()
    private val tabRelativePaths = mutableMapOf<String, String?>()
    private var previewAssetsJob: Job? = null
    private val editHistory = EditHistory()
    private var applyingHistory = false
    private val _uiState = MutableStateFlow(NexcodeUiState())
    val uiState: StateFlow<NexcodeUiState> = _uiState.asStateFlow()

    // ---- Redesign: providers / sessions / terminal / Shizuku / checkpoints
    private val providerConfigStore = ProviderConfigStore(application)
    private val keyVault = KeystoreProviderKeyVault(application)
    private val aiSettingsStore = AiControlCenterSettingsStore(application)
    private val providerTestStatusStore = ProviderTestStatusStore(application)
    private val sessionStore = SharedPreferencesChatSessionStore(application)
    private val checkpointStore = FileCheckpointStore(java.io.File(application.filesDir, "checkpoints"))
    private val linuxEnvironment = LocalLinuxEnvironment()
    private val linuxPackageInstaller = TermuxPackageInstaller(java.io.File(application.cacheDir, "linux-packages"))
    private var linuxInstallJob: Job? = null
    private var linuxDistroInstallJob: Job? = null
    private var androidSdkInstallJob: Job? = null
    private val linuxTerminalPolicies = mutableMapOf<String, LinuxTerminalPolicy>()
    private val terminalWorkingDirectories = mutableMapOf<String, java.io.File>()
    private val terminalManager = TerminalManager(viewModelScope, application.filesDir)
    private val shizukuManager by lazy { NexcodeShizukuManager(application, viewModelScope) }
    private val graphFiles = LinkedHashMap<String, String>()
    private val repoMapCache = RepoMapCache { graphFiles.toMap() }
    private var chatJob: Job? = null
    private var agentJob: Job? = null
    private var activeAgentEngine: AgentEngine? = null
    private var pendingAgentApprovalDecision: CompletableDeferred<Boolean>? = null
    /** Invalidates stale coroutine completions when a newer agent run replaces them. */
    private var agentRunGeneration: Long = 0L
    private var terminalCollectJob: Job? = null
    private var buildJob: Job? = null
    private var activeBuildEngine: AndroidOnDeviceBuildEngine? = null

    init {
        restoreWorkspace()
        restoreProviderState()
        restoreAiControlCenterState()
        restoreChatSessions()
        terminalCollectJob = viewModelScope.launch {
            terminalManager.sessionsFlow.collect { sessions ->
                update { copy(terminalSessions = sessions) }
            }
        }
        refreshLinuxStatus()
        refreshAndroidSdkStatus()
    }

    private fun restoreProviderState() {
        val configs = providerConfigStore.loadConfigs()
        update { copy(providerConfigs = configs, activeProviderId = providerConfigStore.loadActiveId()) }
        // 0.9.9, H-01: sweep orphaned ciphertexts (keyRefs no config references
        // anymore — e.g. left behind by the pre-0.9.9 edit bug) and eagerly
        // re-cipher legacy no-AAD ciphertexts with AAD (M-05). Both are
        // best-effort at startup and must never block restoring the configs.
        // 1.0.0, F-03: a sweep that fails must be visible in logcat (exception
        // class only — no keyRef, ciphertext, path or message, so no secret
        // can leak into the log). The startup itself stays fail-safe.
        runCatching { keyVault.pruneOrphanedKeys(configs.mapNotNull { it.keyRef }.toSet()) }
            .onFailure { Log.w(TAG, "Startup vault sweep: pruneOrphanedKeys failed (${it::class.java.simpleName}); orphaned ciphertexts kept.") }
        runCatching { keyVault.migrateLegacyCiphertexts() }
            .onFailure { Log.w(TAG, "Startup vault sweep: migrateLegacyCiphertexts failed (${it::class.java.simpleName}); legacy ciphertexts stay readable via the deprecated fallback until the next startup.") }
    }

    private fun restoreAiControlCenterState() {
        update {
            copy(
                aiSettings = aiSettingsStore.loadSettings(),
                providerTestStatuses = providerTestStatusStore.loadStatuses()
            )
        }
    }

    private fun restoreChatSessions() {
        // 0.9.9, H-03: rewrite any pre-0.9.9 session still holding a secret in
        // cleartext with its messages redacted.
        // 1.0.0, F-03: same visibility rule as the vault sweep — a redaction
        // that fails must be logged (exception class only), never silent.
        runCatching { sessionStore.redactStoredSessions() }
            .onFailure { Log.w(TAG, "Startup chat redaction: redactStoredSessions failed (${it::class.java.simpleName}); stored sessions listed as-is.") }
        val sessions = sessionStore.listSessions()
        update {
            copy(
                chatSessions = sessions,
                activeSessionId = sessions.firstOrNull()?.id
            )
        }
    }

    /** The configured provider, or null when none is set up yet. */
    val activeProvider: ProviderConfig?
        get() {
            val state = _uiState.value
            return state.providerConfigs.firstOrNull { it.id == state.activeProviderId }?.takeIf { it.isConfigured }
        }

    private fun providerContext(): List<String> {
        val state = _uiState.value
        val context = mutableListOf<String>()
        // 1.0.0: the chat context cap is a Control Center preference now
        // (default 12 000, same as the old constant).
        var remainingChars = state.aiSettings.chatContextMaxChars
        fun add(label: String, content: String) {
            if (remainingChars <= 0 || content.isBlank()) return
            val safeContent = SecretRedactor.redact(content)
            val bounded = safeContent.take(remainingChars)
            context += "${SecretRedactor.redact(label)}\n$bounded"
            remainingChars -= bounded.length
        }

        state.workspace?.let { add("Workspace: ${it.displayName}", "Raiz SAF selecionada pelo usuário.") }
        // Send more than the active editor buffer, but keep a strict cap so a large project
        // cannot accidentally create an unbounded provider request.
        // 0.9.9, M-16: same rule as the agent path — credential-bearing files
        // are excluded from provider context entirely, not just redacted.
        var omittedSensitiveTabs = 0
        // 1.0.0: the tab count is a Control Center preference (default 6).
        // 0 = no open file is sent at all.
        state.tabs.asReversed().take(state.aiSettings.chatContextMaxTabs).forEach { tab ->
            val activeMarker = if (tab.documentId == state.activeTabId) " (arquivo ativo)" else ""
            val path = tabRelativePaths[tab.documentId] ?: tab.name
            if (AgentWorkspaceContextBuilder.isSensitiveFile(path)) {
                omittedSensitiveTabs++
                return@forEach
            }
            add("Arquivo aberto$activeMarker: $path (${tab.content.lineSequence().count()} linhas)", tab.content)
        }
        if (omittedSensitiveTabs > 0) {
            add(
                "Arquivos sensíveis omitidos do contexto",
                "$omittedSensitiveTabs arquivo(s) aberto(s) (ex.: .env, chaves) não foram enviados ao provedor."
            )
        }
        // 1.0.0: local diagnostics in the chat context are a Control Center
        // toggle (default on, as before).
        if (state.aiSettings.includeChatDiagnostics) {
            state.openFile?.let { file ->
                val diagnostics = com.x4r.nexcode.core.editor.EditorDiagnostics.analyze(file.content)
                if (diagnostics.isNotEmpty()) {
                    val summary = diagnostics.take(30).joinToString("\n") {
                        "${it.severity} L${it.line}:C${it.column} — ${it.message}"
                    }
                    add("Diagnósticos estáticos locais de ${file.relativePath ?: file.name} (não substituem compilação)", summary)
                }
            }
        }
        val treeSnapshot = state.directoryEntries.values.flatten()
            .distinctBy { it.documentId }
            .take(100)
            .joinToString("\n") { entry ->
                (if (entry.isDirectory) "DIR  " else "FILE ") + entry.name
            }
        if (treeSnapshot.isNotBlank()) add("Arquivos visíveis no explorer (snapshot parcial)", treeSnapshot)
        // 1.0.0: the saved project map in the chat context is a Control
        // Center toggle (default on, as before).
        if (state.aiSettings.includeProjectMap && state.codeGraphRepoMap.isNotBlank()) add("Mapa do projeto", state.codeGraphRepoMap)
        return context
    }

    // ---- Fase A: abas, undo/redo, chat -------------------------------------

    private fun tabToOpenFile(tab: OpenDocument): OpenWorkspaceFile = OpenWorkspaceFile(
        documentId = tab.documentId,
        name = tab.name,
        mimeType = tabMimeTypes[tab.documentId].orEmpty(),
        content = tab.content,
        savedContent = tab.savedContent,
        contentSha256 = tab.contentSha256,
        canWrite = tab.canWrite,
        lastModifiedMillis = tab.lastModifiedMillis,
        sizeBytes = tab.sizeBytes,
        relativePath = tabRelativePaths[tab.documentId]
    )

    private fun syncTabsToState() {
        val active = documentTabs.active
        update {
            copy(
                tabs = documentTabs.tabs,
                activeTabId = active?.documentId,
                openFile = active?.let(::tabToOpenFile),
                isDirty = active?.isDirty ?: false,
                canUndo = editHistory.canUndo,
                canRedo = editHistory.canRedo
            )
        }
    }

    private fun resetHistoryFor(content: String) {
        editHistory.clear()
        editHistory.push(content, 0, 0)
        update { copy(canUndo = editHistory.canUndo, canRedo = editHistory.canRedo) }
    }

    fun activateTab(documentId: String) {
        if (documentTabs.get(documentId) == null) return
        documentTabs.setActive(documentId)
        val active = documentTabs.active ?: return
        resetHistoryFor(active.content)
        syncTabsToState()
    }

    fun closeTab(documentId: String) {
        val tab = documentTabs.get(documentId) ?: return
        if (tab.isDirty) {
            // REDESIGN H3-V7: dirty close asks (Salvar / Descartar / Cancelar)
            // instead of blocking with an error.
            update { copy(pendingCloseTabId = documentId) }
            return
        }
        forceCloseTab(documentId)
    }

    fun resolveCloseTab(decision: PendingFileDecision) {
        val tabId = _uiState.value.pendingCloseTabId ?: return
        when (decision) {
            PendingFileDecision.CANCEL -> update { copy(pendingCloseTabId = null) }
            PendingFileDecision.DISCARD -> {
                val tab = documentTabs.get(tabId)
                if (tab != null) {
                    documentTabs.updateContent(tabId, tab.savedContent)
                    resetHistoryFor(tab.savedContent)
                }
                update { copy(pendingCloseTabId = null) }
                forceCloseTab(tabId)
            }
            PendingFileDecision.SAVE -> {
                update { copy(pendingCloseTabId = null) }
                documentTabs.setActive(tabId)
                syncTabsToState()
                saveCurrentFileThen { forceCloseTab(tabId) }
            }
        }
    }

    private fun forceCloseTab(documentId: String) {
        tabMimeTypes.remove(documentId)
        documentTabs.close(documentId)
        val active = documentTabs.active
        if (active != null) resetHistoryFor(active.content) else editHistory.clear()
        syncTabsToState()
    }

    fun undoEdit() {
        val state = editHistory.undo() ?: return
        applyingHistory = true
        applyHistoryState(state.text)
    }

    fun redoEdit() {
        val state = editHistory.redo() ?: return
        applyingHistory = true
        applyHistoryState(state.text)
    }

    private fun applyHistoryState(text: String) {
        val active = documentTabs.active ?: run { applyingHistory = false; return }
        documentTabs.updateContent(active.documentId, text)
        applyingHistory = false
        syncTabsToState()
    }

    fun sendChatPrompt(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return
        val provider = activeProvider
        // 0.9.9, H-03: redact BEFORE the message enters chatMessages / is
        // persisted — the user sees the redacted version, and a warning is
        // shown when anything was removed (a pasted key/token must never land
        // in cleartext in the session store).
        val redactedPrompt = redactUserPrompt(trimmed)
        update {
            copy(chatMessages = chatMessages + ChatMessage(MessageRole.USER, redactedPrompt.text))
        }
        if (redactedPrompt.wasRedacted) {
            update {
                copy(noticeMessage = "Parte da sua mensagem parecia um segredo e foi redigida antes de salvar — ela não foi enviada nem guardada em texto claro.")
            }
        }
        persistActiveSession()
        if (provider == null) {
            update {
                copy(
                    chatMessages = chatMessages + ChatMessage(
                        MessageRole.SYSTEM,
                        "Nenhum provedor de IA está conectado. Configure um provedor em Configurações → Provedor de IA (OpenAI, Anthropic, Groq ou Ollama local) para enviar esta mensagem. Nada foi enviado."
                    )
                )
            }
            persistActiveSession()
            return
        }
        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            update { copy(isStreaming = true) }
            val apiKey = keyVault.get(provider.keyRef ?: "")
            val httpProvider = HttpAiProvider(provider, apiKey)
            val assistantIndex = _uiState.value.chatMessages.size
            update {
                copy(chatMessages = chatMessages + ChatMessage(MessageRole.ASSISTANT, ""))
            }
            val streamed = StringBuilder()
            val redactedStreamed = StringBuilder()
            try {
                httpProvider.stream(
                    AiRequest(
                        prompt = SecretRedactor.redact(trimmed),
                        // 1.0.0: the chat system prompt is a Control Center
                        // preference (default = the text that was hardcoded
                        // here). A blank prompt means no system instruction.
                        // It is redacted like the prompt: a secret pasted
                        // into the custom prompt must never reach the provider.
                        systemInstruction = _uiState.value.aiSettings.effectiveChatSystemPrompt()
                            ?.let { SecretRedactor.redact(it) },
                        context = providerContext()
                    )
                ) { chunk ->
                    streamed.append(chunk)
                    // 0.9.9 (coordenador, segunda auditoria M-01): redact the
                    // delta only per chunk — redacting the whole accumulated
                    // string per chunk was O(n²). A secret split across a
                    // chunk boundary is caught by the final full redaction
                    // below, before the session is persisted. The provider
                    // caps the total response (200k chars), so `streamed`
                    // cannot grow without bound.
                    redactedStreamed.append(SecretRedactor.redact(chunk))
                    val redacted = redactedStreamed.toString()
                    update {
                        copy(chatMessages = chatMessages.mapIndexed { index, message ->
                            if (index == assistantIndex) message.copy(content = redacted) else message
                        })
                    }
                }
                // Final full redaction (catches secrets split across chunk
                // boundaries) before the message is persisted in `finally`.
                val finalRedacted = SecretRedactor.redact(streamed.toString())
                update {
                    copy(chatMessages = chatMessages.mapIndexed { index, message ->
                        if (index == assistantIndex) message.copy(content = finalRedacted) else message
                    })
                }
                if (streamed.isEmpty()) {
                    update {
                        copy(chatMessages = chatMessages.mapIndexed { index, message ->
                            if (index == assistantIndex) message.copy(content = "(O provedor não devolveu texto.)") else message
                        })
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val failure = formatProviderErrorMessage(provider.displayName, error)
                update {
                    copy(
                        chatMessages = chatMessages.mapIndexed { index, message ->
                            if (index == assistantIndex) message.copy(content = "($failure)") else message
                        },
                        errorMessage = failure
                    )
                }
            } finally {
                update { copy(isStreaming = false) }
                persistActiveSession()
            }
        }
    }

    fun cancelChatStream() {
        chatJob?.cancel()
        chatJob = null
        update { copy(isStreaming = false) }
    }

    private fun persistActiveSession() {
        val state = _uiState.value
        val sessionId = state.activeSessionId ?: return
        val existing = sessionStore.loadSession(sessionId)
        val session = (existing ?: ChatSession(sessionId, state.activeProviderId, "Nova conversa"))
            .copy(messages = state.chatMessages, providerId = state.activeProviderId)
        sessionStore.saveSession(session)
        update { copy(chatSessions = sessionStore.listSessions()) }
    }

    fun newChatSession() {
        val session = ChatSession(
            id = "chat-${System.currentTimeMillis()}",
            providerId = _uiState.value.activeProviderId,
            title = "Nova conversa"
        )
        sessionStore.saveSession(session)
        update {
            copy(
                chatSessions = sessionStore.listSessions(),
                activeSessionId = session.id,
                chatMessages = listOf(
                    ChatMessage(
                        MessageRole.SYSTEM,
                        if (activeProvider == null) "Nenhum provedor de IA está conectado. Configure um provedor para enviar mensagens." else "Conversa com ${activeProvider?.displayName} (${activeProvider?.model})."
                    )
                )
            )
        }
    }

    fun selectChatSession(id: String) {
        val session = sessionStore.loadSession(id) ?: return
        update { copy(activeSessionId = id, chatMessages = session.messages) }
    }

    fun deleteChatSession(id: String) {
        sessionStore.deleteSession(id)
        val remaining = sessionStore.listSessions()
        update {
            copy(
                chatSessions = remaining,
                activeSessionId = remaining.firstOrNull()?.id,
                chatMessages = remaining.firstOrNull()?.messages ?: chatMessages
            )
        }
    }

    fun openWorkspace(treeUri: Uri, grantFlags: Int) {
        if (_uiState.value.isDirty) {
            update { copy(errorMessage = "Salve o arquivo atual antes de trocar de workspace.") }
            return
        }
        cancelSearch()
        fileOpenGeneration += 1
        documentTabs.closeAll()
        tabMimeTypes.clear()
        editHistory.clear()
        viewModelScope.launch {
            update {
                copy(
                    isLoading = true,
                    loadingFileDocumentId = null,
                    isSearching = false,
                    searchReport = null,
                    searchError = null,
                    errorMessage = null,
                    noticeMessage = null
                )
            }
            try {
                val summary = repository.attachWorkspace(treeUri, grantFlags)
                update {
                    copy(
                        workspace = summary,
                        directoryEntries = emptyMap(),
                        expandedDirectories = emptySet(),
                        selectedDirectoryId = summary.rootDocumentId,
                        openFile = null,
                        tabs = emptyList(),
                        activeTabId = null,
                        canUndo = false,
                        canRedo = false,
                        isDirty = false,
                        isSaving = false,
                        isLoading = false,
                        loadingFileDocumentId = null,
                        searchReport = null,
                        searchQuery = "",
                        searchMatchCase = false,
                        isSearching = false,
                        searchError = null,
                        noticeMessage = "Workspace aberto: ${summary.displayName}"
                    )
                }
                loadDirectory(summary.rootDocumentId)
            } catch (error: Exception) {
                update { copy(isLoading = false, loadingFileDocumentId = null) }
                handleError(error, "Não foi possível abrir esse workspace.")
            }
        }
    }

    fun restoreWorkspace() {
        viewModelScope.launch {
            update { copy(isLoading = true) }
            try {
                val summary = repository.currentWorkspace()
                if (summary == null) {
                    update { copy(isLoading = false, workspace = null) }
                } else {
                    update {
                        copy(
                            workspace = summary,
                            selectedDirectoryId = summary.rootDocumentId,
                            isLoading = false
                        )
                    }
                    loadDirectory(summary.rootDocumentId)
                }
            } catch (error: Exception) {
                update { copy(isLoading = false) }
                handleError(error, "Não foi possível restaurar o workspace anterior.")
            }
        }
    }

    fun forgetWorkspace() {
        if (_uiState.value.isDirty) {
            update { copy(errorMessage = "Salve o arquivo atual antes de fechar o workspace.") }
            return
        }
        cancelSearch()
        fileOpenGeneration += 1
        documentTabs.closeAll()
        tabMimeTypes.clear()
        editHistory.clear()
        viewModelScope.launch {
            update { copy(isLoading = true, loadingFileDocumentId = null, errorMessage = null, noticeMessage = null) }
            try {
                repository.forgetWorkspace()
                _uiState.value = NexcodeUiState(noticeMessage = "Workspace fechado.")
            } catch (error: Exception) {
                update { copy(isLoading = false) }
                handleError(error, "Não foi possível fechar o workspace.")
            }
        }
    }

    fun refreshWorkspace() {
        val snapshot = _uiState.value
        val workspace = snapshot.workspace ?: return
        val previouslyExpanded = snapshot.expandedDirectories
        val previouslySelected = snapshot.selectedDirectoryId ?: workspace.rootDocumentId
        viewModelScope.launch {
            update {
                copy(
                    isLoading = true,
                    errorMessage = null,
                    directoryEntries = emptyMap(),
                    loadingDirectories = emptySet(),
                    expandedDirectories = previouslyExpanded,
                    selectedDirectoryId = previouslySelected
                )
            }

            val visited = mutableSetOf<String>()
            val foundDirectories = mutableSetOf<String>()
            suspend fun reloadExpanded(parentId: String, depth: Int) {
                if (depth > 48 || !visited.add(parentId)) return
                update { copy(loadingDirectories = loadingDirectories + parentId) }
                try {
                    val entries = repository.listChildren(parentId)
                    update {
                        copy(
                            directoryEntries = directoryEntries + (parentId to entries),
                            loadingDirectories = loadingDirectories - parentId
                        )
                    }
                    entries.asSequence()
                        .filter { it.isDirectory && it.documentId in previouslyExpanded }
                        .forEach { child ->
                            foundDirectories += child.documentId
                            reloadExpanded(child.documentId, depth + 1)
                        }
                } catch (error: Exception) {
                    update { copy(loadingDirectories = loadingDirectories - parentId) }
                    handleError(error, "Não foi possível atualizar o explorador.")
                }
            }

            try {
                reloadExpanded(workspace.rootDocumentId, 0)
                val currentEntries = _uiState.value.directoryEntries.values.flatten()
                val selectedStillExists = previouslySelected == workspace.rootDocumentId ||
                    currentEntries.any { it.isDirectory && it.documentId == previouslySelected }
                update {
                    copy(
                        isLoading = false,
                        expandedDirectories = previouslyExpanded.intersect(foundDirectories),
                        selectedDirectoryId = if (selectedStillExists) previouslySelected else workspace.rootDocumentId,
                        noticeMessage = if (errorMessage == null) "Explorador atualizado." else noticeMessage
                    )
                }
            } catch (error: Exception) {
                update { copy(isLoading = false) }
                handleError(error, "Não foi possível atualizar o explorador.")
            }
        }
    }

    fun toggleDirectory(entry: WorkspaceEntry) {
        if (!entry.isDirectory) return
        val current = _uiState.value
        val isExpanded = entry.documentId in current.expandedDirectories
        update {
            copy(
                selectedDirectoryId = entry.documentId,
                expandedDirectories = if (isExpanded) expandedDirectories - entry.documentId
                else expandedDirectories + entry.documentId
            )
        }
        if (!isExpanded && entry.documentId !in current.directoryEntries) {
            viewModelScope.launch { loadDirectory(entry.documentId) }
        }
    }

    fun selectRootDirectory() {
        val rootId = _uiState.value.workspace?.rootDocumentId ?: return
        update { copy(selectedDirectoryId = rootId) }
    }

    fun openFile(entry: WorkspaceEntry, relativePathHint: String? = null) {
        if (entry.isDirectory) {
            toggleDirectory(entry)
            return
        }
        if (!entry.isEditableText) {
            update { copy(errorMessage = "${entry.name} não é um arquivo de texto compatível com o editor.") }
            return
        }
        val currentState = _uiState.value
        // Fase A: cada aba guarda seu próprio conteúdo; trocar de arquivo não
        // perde edições não salvas. Se o arquivo já está aberto, só ativa a aba.
        if (documentTabs.isOpen(entry.documentId)) {
            activateTab(entry.documentId)
            return
        }
        requestOpenFile(entry, relativePathHint)
    }

    fun resolvePendingFile(decision: PendingFileDecision) {
        val pending = _uiState.value.pendingOpenFile
        when (decision) {
            PendingFileDecision.CANCEL -> update {
                copy(pendingOpenFile = null, showUnsavedDialog = false)
            }
            PendingFileDecision.DISCARD -> {
                update { copy(isDirty = false, showUnsavedDialog = false, pendingOpenFile = null) }
                if (pending != null) requestOpenFile(pending)
            }
            PendingFileDecision.SAVE -> {
                if (_uiState.value.isSaving) return
                update { copy(isSaving = true, errorMessage = null) }
                viewModelScope.launch {
                    val file = _uiState.value.openFile
                    if (file == null) {
                        update { copy(isSaving = false, showUnsavedDialog = false, pendingOpenFile = null) }
                    } else {
                        try {
                            val contentToSave = file.content
                            val savedMetadata = repository.writeTextFile(
                                documentId = file.documentId,
                                content = contentToSave,
                                expectedLastModifiedMillis = file.lastModifiedMillis,
                                expectedSizeBytes = file.sizeBytes,
                                expectedSha256 = file.contentSha256
                            )
                            update {
                                val latest = openFile
                                val stillSameFile = latest?.documentId == file.documentId
                                val updatedFile = if (stillSameFile) latest?.copy(
                                    savedContent = contentToSave,
                                    lastModifiedMillis = savedMetadata.lastModifiedMillis,
                                    sizeBytes = savedMetadata.sizeBytes,
                                    contentSha256 = WorkspaceFileRules.sha256(contentToSave),
                                    canWrite = savedMetadata.canWrite
                                ) else latest
                                copy(
                                    openFile = updatedFile,
                                    isDirty = updatedFile?.content != updatedFile?.savedContent,
                                    isSaving = false,
                                    showUnsavedDialog = false,
                                    pendingOpenFile = null,
                                    noticeMessage = "${file.name} salvo."
                                )
                            }
                            documentTabs.markSaved(file.documentId)
                            syncTabsToState()
                            if (pending != null && !_uiState.value.isDirty) requestOpenFile(pending)
                        } catch (error: Exception) {
                            update { copy(isSaving = false) }
                            handleError(error, "Falha ao salvar o arquivo.")
                        }
                    }
                }
            }
        }
    }

    fun updateEditorText(content: String) {
        val active = documentTabs.active ?: return
        documentTabs.updateContent(active.documentId, content)
        if (!applyingHistory) editHistory.push(content, content.length, content.length)
        syncTabsToState()
    }

    fun saveCurrentFile() = saveCurrentFileInternal(onSaved = null)

    fun saveCurrentFileThen(onSaved: () -> Unit) = saveCurrentFileInternal(onSaved)

    private fun saveCurrentFileInternal(onSaved: (() -> Unit)?) {
        val initialState = _uiState.value
        val file = initialState.openFile
        if (file == null || !initialState.isDirty) {
            if (file != null) update { copy(noticeMessage = "Nenhuma alteração pendente.") }
            onSaved?.invoke()
            return
        }
        if (initialState.isSaving) return

        update { copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val contentToSave = _uiState.value.openFile
                    ?.takeIf { it.documentId == file.documentId }
                    ?.content
                    ?: throw IllegalStateException("O arquivo aberto mudou durante o salvamento.")
                val savedMetadata = repository.writeTextFile(
                    documentId = file.documentId,
                    content = contentToSave,
                    expectedLastModifiedMillis = file.lastModifiedMillis,
                    expectedSizeBytes = file.sizeBytes,
                    expectedSha256 = file.contentSha256
                )
                update {
                    val current = openFile
                    val updated = current?.takeIf { it.documentId == file.documentId }?.copy(
                        savedContent = contentToSave,
                        lastModifiedMillis = savedMetadata.lastModifiedMillis,
                        sizeBytes = savedMetadata.sizeBytes,
                        contentSha256 = WorkspaceFileRules.sha256(contentToSave),
                        canWrite = savedMetadata.canWrite
                    ) ?: current
                    copy(
                        openFile = updated,
                        isDirty = updated?.content != updated?.savedContent,
                        isSaving = false,
                        noticeMessage = "${file.name} salvo."
                    )
                }
                documentTabs.markSaved(file.documentId)
                syncTabsToState()
                if (!_uiState.value.isDirty) onSaved?.invoke()
            } catch (error: Exception) {
                update { copy(isSaving = false) }
                handleError(error, "Falha ao salvar ${file.name}.")
            }
        }
    }

    fun updateSearchQuery(query: String, matchCase: Boolean) {
        update {
            copy(
                searchQuery = query,
                searchMatchCase = matchCase,
                searchReport = if (query == searchQuery && matchCase == searchMatchCase) searchReport else null,
                searchError = null
            )
        }
    }

    fun searchProject(query: String, matchCase: Boolean) {
        if (_uiState.value.isSearching) return
        if (_uiState.value.workspace == null) {
            update { copy(searchError = "Abra uma pasta de projeto antes de pesquisar.", searchReport = null) }
            return
        }
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            update { copy(searchError = "Digite um nome ou texto para pesquisar.", searchReport = null) }
            return
        }
        searchGeneration += 1
        val requestGeneration = searchGeneration
        searchJob = viewModelScope.launch {
            try {
                update {
                    copy(
                        searchQuery = trimmed,
                        searchReport = null,
                        isSearching = true,
                        searchError = null
                    )
                }
                val report = repository.searchWorkspace(trimmed, matchCase)
                if (searchGeneration == requestGeneration) {
                    update { copy(searchReport = report, isSearching = false) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (searchGeneration == requestGeneration) {
                    update {
                        copy(
                            isSearching = false,
                            searchError = "Não foi possível concluir a busca."
                        )
                    }
                }
            } finally {
                if (searchGeneration == requestGeneration) searchJob = null
            }
        }
    }

    fun openSearchMatch(match: WorkspaceSearchMatch) {
        update { copy(selectedDirectoryId = match.parentDocumentId) }
        viewModelScope.launch { loadDirectory(match.parentDocumentId) }
        openFile(match.entry, match.relativePath)
    }

    fun createFile(name: String) {
        val workspace = _uiState.value.workspace ?: return
        val parentId = _uiState.value.selectedDirectoryId ?: workspace.rootDocumentId
        viewModelScope.launch {
            try {
                val created = repository.createTextFile(parentId, name)
                loadDirectory(parentId)
                update { copy(noticeMessage = "Arquivo ${created.name} criado.") }
                openFile(created)
            } catch (error: Exception) {
                handleError(error, "Não foi possível criar o arquivo.")
            }
        }
    }

    fun createFolder(name: String) {
        val workspace = _uiState.value.workspace ?: return
        val parentId = _uiState.value.selectedDirectoryId ?: workspace.rootDocumentId
        viewModelScope.launch {
            try {
                val created = repository.createDirectory(parentId, name)
                loadDirectory(parentId)
                update { copy(noticeMessage = "Pasta ${created.name} criada.") }
            } catch (error: Exception) {
                handleError(error, "Não foi possível criar a pasta.")
            }
        }
    }

    fun renameEntry(entry: WorkspaceEntry, newName: String) {
        viewModelScope.launch {
            try {
                val state = _uiState.value
                if (state.isDirty && entry.isDirectory) {
                    // The whole SAF ancestry may not be cached (for example, a file was
                    // opened from Search). Conservatively protect every directory mutation
                    // while an editor buffer is dirty rather than risk losing unsaved work.
                    throw IllegalStateException("Salve ou descarte as alterações pendentes antes de renomear uma pasta.")
                }
                val parentId = findParentId(entry.documentId) ?: _uiState.value.workspace?.rootDocumentId
                    ?: throw IllegalStateException("Workspace não está aberto.")
                val renamed = repository.rename(entry.documentId, parentId, newName)
                if (entry.isDirectory) {
                    refreshWorkspace()
                } else if (parentId != null) {
                    loadDirectory(parentId)
                }
                // Fase A: a aba segue o arquivo renomeado (novo documentId).
                val tab = documentTabs.get(entry.documentId)
                if (tab != null) {
                    val previousActiveId = documentTabs.active?.documentId
                    val wasActive = previousActiveId == entry.documentId
                    val mime = tabMimeTypes.remove(entry.documentId).orEmpty()
                    documentTabs.close(entry.documentId)
                    tabMimeTypes[renamed.documentId] = mime
                    documentTabs.open(tab.copy(documentId = renamed.documentId, name = renamed.name))
                    // open() ativa a aba; restaura a aba ativa anterior se
                    // a renomeada não era a ativa.
                    if (!wasActive && previousActiveId != null) documentTabs.setActive(previousActiveId)
                    syncTabsToState()
                }
                update { copy(noticeMessage = "Item renomeado para ${renamed.name}.") }
            } catch (error: Exception) {
                handleError(error, "Não foi possível renomear o item.")
            }
        }
    }

    fun deleteEntry(entry: WorkspaceEntry) {
        viewModelScope.launch {
            try {
                val state = _uiState.value
                val openFile = state.openFile
                val deletesOpenFile = openFile != null &&
                    (openFile.documentId == entry.documentId || (entry.isDirectory && isCachedDescendant(entry.documentId, openFile.documentId)))
                if (state.isDirty && (deletesOpenFile || entry.isDirectory)) {
                    // Search can open a document without loading every ancestor directory.
                    // A conservative directory guard closes that cache-visibility gap.
                    throw IllegalStateException("Salve ou descarte as alterações pendentes antes de excluir este item.")
                }
                val parentId = findParentId(entry.documentId) ?: _uiState.value.workspace?.rootDocumentId
                repository.delete(entry.documentId)
                if (entry.isDirectory) {
                    refreshWorkspace()
                } else if (parentId != null) {
                    loadDirectory(parentId)
                }
                if (deletesOpenFile) {
                    if (openFile != null) {
                        tabMimeTypes.remove(openFile.documentId)
                        documentTabs.close(openFile.documentId)
                    }
                    if (entry.isDirectory) {
                        // Excluir uma pasta pode levar arquivos abertos de
                        // dentro dela; fecha qualquer aba cujo arquivo sumiu.
                        // (Sem o cache completo de ancestrais, a guarda
                        // conservadora acima já bloqueou o caso sujo.)
                        update { copy(openFile = null, isDirty = false) }
                    }
                    editHistory.clear()
                    syncTabsToState()
                }
                if (_uiState.value.selectedDirectoryId == entry.documentId && parentId != null) {
                    update { copy(selectedDirectoryId = parentId) }
                }
                update { copy(noticeMessage = "${entry.name} excluído.") }
            } catch (error: Exception) {
                handleError(error, "Não foi possível excluir o item.")
            }
        }
    }

    fun discardCurrentChanges() {
        val file = _uiState.value.openFile ?: return
        documentTabs.updateContent(file.documentId, file.savedContent)
        resetHistoryFor(file.savedContent)
        update {
            copy(
                showUnsavedDialog = false,
                pendingOpenFile = null
            )
        }
        syncTabsToState()
    }

    // ---- Redesign: editor tabs / bottom panel / build --------------------

    fun setEditorTab(tab: EditorTab) {
        update { copy(editorTab = tab) }
    }

    fun setBottomPanelTab(tab: BottomPanelTab) {
        update { copy(bottomPanelTab = tab, bottomPanelExpanded = true) }
    }

    fun toggleBottomPanel() {
        update { copy(bottomPanelExpanded = !bottomPanelExpanded) }
    }

    fun appendOutput(line: String) {
        // 0.9.9, L-14: build output is redacted before it reaches the screen
        // (Gradle output can echo secrets from the project). Toggleable via
        // [setOutputRedactionEnabled]; the engine's onLog flows through here.
        val safeLine = redactOutputLine(line, _uiState.value.outputRedactionEnabled)
        update { copy(outputLines = (outputLines + safeLine).takeLast(200)) }
    }

    /** Turns build-output redaction on/off (0.9.9, L-14). The Settings UI asks for confirmation before turning it off. */
    fun setOutputRedactionEnabled(enabled: Boolean) {
        update { copy(outputRedactionEnabled = enabled) }
    }

    fun clearOutput() {
        update { copy(outputLines = emptyList()) }
    }

    /** Stages the SAF workspace privately and executes its Gradle Wrapper when the toolchain exists. */
    fun requestBuild() {
        if (_uiState.value.isBuilding) {
            cancelBuild()
            return
        }
        if (_uiState.value.workspace == null) {
            update { copy(errorMessage = "Abra um workspace antes de iniciar o Build.") }
            return
        }

        val stageDirectory = java.io.File(application.cacheDir, "nexcode-build-staging")
        val linuxPrefix = java.io.File(application.filesDir, "linux")
        val sdkRoot = java.io.File(application.filesDir, "android-sdk")
        val outputRoot = java.io.File(application.filesDir, "builds")
        update {
            copy(
                isBuilding = true,
                bottomPanelTab = BottomPanelTab.OUTPUT,
                bottomPanelExpanded = true,
                outputLines = emptyList(),
                errorMessage = null,
                noticeMessage = null
            )
        }
        val engine = AndroidOnDeviceBuildEngine(linuxPrefix, sdkRoot, outputRoot)
        activeBuildEngine = engine
        buildJob = viewModelScope.launch {
            try {
                appendOutput("Build: copiando arquivos do workspace para uma área privada temporária…")
                val files = repository.stageWorkspace(stageDirectory) { count, lastName ->
                    appendOutput("Staging: $count arquivos copiados (último: $lastName).")
                }
                appendOutput("Staging concluído: $files arquivos. O workspace original não será alterado pelo build.")
                val apk = withContext(Dispatchers.IO) {
                    engine.build(stageDirectory) { line -> appendOutput(line) }
                }
                val exportName = "NEXCODE-${System.currentTimeMillis()}-debug.apk"
                try {
                    val uri = repository.storeBuildArtifact(apk, exportName)
                    update { copy(noticeMessage = "Build concluído. APK salvo no workspace: $exportName (${uri.lastPathSegment ?: "arquivo"}).") }
                    appendOutput("Artefato exportado para o workspace: $exportName")
                } catch (exportError: CancellationException) {
                    throw exportError
                } catch (exportError: Exception) {
                    update { copy(noticeMessage = "Build concluído, mas o APK ficou no armazenamento interno: ${apk.name}.") }
                    appendOutput("AVISO: não foi possível exportar para o workspace: ${errorDetailFor(exportError) ?: "erro desconhecido"}")
                    // 0.9.9, L-12: never surface an absolute path in the UI —
                    // only the file name; the internal location stays internal.
                    appendOutput("APK interno: ${apk.name} (armazenamento interno do app)")
                }
            } catch (error: CancellationException) {
                appendOutput("Build cancelado.")
                update { copy(noticeMessage = "Build cancelado pelo usuário.") }
            } catch (error: Exception) {
                appendOutput("BUILD FAILED: ${errorDetailFor(error) ?: error.javaClass.simpleName}")
                reportError("Build não concluído.", error)
            } finally {
                stageDirectory.deleteRecursively()
                activeBuildEngine = null
                buildJob = null
                update { copy(isBuilding = false) }
            }
        }
    }

    fun cancelBuild() {
        if (!_uiState.value.isBuilding) return
        activeBuildEngine?.cancel()
        buildJob?.cancel()
    }

    // ---- Redesign: providers ---------------------------------------------

    fun saveProvider(config: ProviderConfig, apiKey: String?) {
        val error = config.validate()
        if (error != null) {
            update { copy(errorMessage = error) }
            return
        }
        // 0.9.9, H-01: a blank key keeps the stored keyRef (the UI promises
        // "Em branco = manter a chave atual"); only a freshly typed key
        // writes to the vault. Dropping the keyRef here orphaned the
        // ciphertext and silently unconfigured the provider.
        val existing = _uiState.value.providerConfigs
        val keyRef = resolveSavedKeyRef(existing, config, apiKey)
        if (!apiKey.isNullOrBlank()) {
            keyVault.put(keyRef!!, apiKey.trim())
        }
        val updated = config.copy(keyRef = keyRef)
        val configs = existing.filter { it.id != updated.id } + updated
        providerConfigStore.saveConfigs(configs, updated.id)
        update {
            copy(
                providerConfigs = configs,
                activeProviderId = updated.id,
                noticeMessage = if (!apiKey.isNullOrBlank()) {
                    "Provedor ${updated.displayName} salvo. Chave guardada no Keystore do Android."
                } else {
                    "Provedor ${updated.displayName} salvo. Chave atual mantida."
                }
            )
        }
    }

    fun deleteProvider(id: String) {
        val config = _uiState.value.providerConfigs.firstOrNull { it.id == id } ?: return
        config.keyRef?.let { keyVault.delete(it) }
        val configs = _uiState.value.providerConfigs.filter { it.id != id }
        val active = if (_uiState.value.activeProviderId == id) configs.firstOrNull()?.id else _uiState.value.activeProviderId
        providerConfigStore.saveConfigs(configs, active)
        if (configs.isEmpty()) {
            // 0.9.9, L-13: no providers left — the master key has nothing to
            // protect anymore, so delete it from the Keystore as well.
            // 1.0.0, F-03: best-effort, but not silent (exception class only).
            runCatching { keyVault.deleteMasterKey() }
                .onFailure { Log.d(TAG, "deleteProvider: deleteMasterKey failed (${it::class.java.simpleName}); master key kept.") }
        } else {
            runCatching { keyVault.pruneOrphanedKeys(configs.mapNotNull { it.keyRef }.toSet()) }
                .onFailure { Log.d(TAG, "deleteProvider: pruneOrphanedKeys failed (${it::class.java.simpleName}); orphaned ciphertexts kept.") }
        }
        // 1.0.0: a removed provider keeps no stale "last test" status.
        val statuses = _uiState.value.providerTestStatuses - id
        providerTestStatusStore.saveStatuses(statuses)
        update { copy(providerConfigs = configs, activeProviderId = active, providerTestStatuses = statuses, noticeMessage = "Provedor ${config.displayName} removido.") }
    }

    /**
     * "Esquecer todas as chaves" (0.9.9, L-13): deletes every stored
     * ciphertext and the Keystore master key, and clears the keyRef of every
     * provider config (cloud providers become unconfigured until a key is
     * typed again). The configs themselves (endpoint/model) are kept.
     */
    fun forgetAllProviderKeys() {
        val configs = _uiState.value.providerConfigs
        // 1.0.0, F-03: a delete that fails here leaves key material behind
        // after the UI already said the keys were forgotten — log it loudly
        // (exception class only, never a keyRef).
        configs.mapNotNull { it.keyRef }.forEach { keyRef ->
            runCatching { keyVault.delete(keyRef) }
                .onFailure { Log.w(TAG, "forgetAllProviderKeys: delete failed (${it::class.java.simpleName}); a ciphertext may remain stored.") }
        }
        runCatching { keyVault.deleteMasterKey() }
            .onFailure { Log.w(TAG, "forgetAllProviderKeys: deleteMasterKey failed (${it::class.java.simpleName}); master key kept.") }
        val cleared = configs.map { it.copy(keyRef = null) }
        providerConfigStore.saveConfigs(cleared, _uiState.value.activeProviderId)
        update {
            copy(
                providerConfigs = cleared,
                noticeMessage = "Todas as chaves de provedor foram esquecidas. Digite a chave novamente para usar um provedor."
            )
        }
    }

    fun setActiveProvider(id: String) {
        providerConfigStore.saveConfigs(_uiState.value.providerConfigs, id)
        update { copy(activeProviderId = id) }
    }

    /** Sends a one-line probe ("Responda apenas: OK") to the active provider. */
    fun testProvider() {
        val provider = activeProvider
        if (provider == null) {
            update { copy(errorMessage = "Nenhum provedor configurado para testar.") }
            return
        }
        launchProviderTest(provider)
    }

    // ---- 1.0.0 AI Control Center: settings + per-provider tests ---------

    /**
     * Saves Control Center preferences. An out-of-range value is rejected
     * with a PT-BR message and the previous settings are kept (spec §8.3);
     * nothing is persisted until every field validates.
     */
    fun updateAiSettings(settings: AiControlCenterSettings) {
        val error = settings.validate()
        if (error != null) {
            update { copy(errorMessage = error) }
            return
        }
        aiSettingsStore.saveSettings(settings)
        update { copy(aiSettings = settings, noticeMessage = "Configurações de IA salvas.") }
    }

    /** Restores the Control Center preferences to the 1.0.0 defaults. */
    fun resetAiSettings() {
        val defaults = AiControlCenterSettings.DEFAULT
        aiSettingsStore.saveSettings(defaults)
        update { copy(aiSettings = defaults, noticeMessage = "Configurações de IA restauradas para os padrões.") }
    }

    /** Outcome of one real probe call ("Responda apenas: OK") with its measured latency. */
    private sealed interface ProviderProbeResult {
        data class Success(val latencyMs: Long, val responseText: String) : ProviderProbeResult
        data class Failure(val latencyMs: Long, val error: Throwable) : ProviderProbeResult
    }

    /**
     * Runs the probe against [config] and measures the wall-clock latency
     * around `generate()` (spec §5.2). This is a real provider call and can
     * consume quota — callers say so in the UI. Cancellation is rethrown,
     * never recorded as a failure.
     */
    private suspend fun probeProvider(config: ProviderConfig): ProviderProbeResult {
        val startedAt = SystemClock.elapsedRealtime()
        return try {
            val apiKey = keyVault.get(config.keyRef ?: "")
            val response = HttpAiProvider(config, apiKey).generate(
                AiRequest(prompt = "Responda apenas: OK")
            )
            ProviderProbeResult.Success(SystemClock.elapsedRealtime() - startedAt, response.text)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            ProviderProbeResult.Failure(SystemClock.elapsedRealtime() - startedAt, error)
        }
    }

    /**
     * Records a probe outcome as the provider's last-test status (persisted
     * per provider) and returns the UI message: success goes to
     * noticeMessage, failure to errorMessage. The success message keeps the
     * historical shape ("Provedor X respondeu: <120 chars>") and adds the
     * measured latency; the failure message keeps the historical shape with
     * the path-stripped detail (0.9.9, L-12), while the persisted status
     * carries the classified cause.
     */
    private fun recordProbeResult(config: ProviderConfig, result: ProviderProbeResult): Pair<Boolean, String> {
        val status = when (result) {
            is ProviderProbeResult.Success ->
                ProviderTestStatus.fromSuccess(config.id, result.latencyMs, result.responseText)
            is ProviderProbeResult.Failure ->
                ProviderTestStatus.fromFailure(config.id, result.latencyMs, result.error)
        }
        val statuses = _uiState.value.providerTestStatuses + (config.id to status)
        providerTestStatusStore.saveStatuses(statuses)
        update { copy(providerTestStatuses = statuses) }
        return when (result) {
            is ProviderProbeResult.Success ->
                true to "Provedor ${config.displayName} respondeu: ${status.detail ?: "OK"} (${result.latencyMs} ms)"
            is ProviderProbeResult.Failure ->
                false to "Teste falhou (${config.displayName}): ${errorDetailFor(result.error) ?: "erro desconhecido"}"
        }
    }

    /** Runs one probe for [config] and posts its result. */
    private fun launchProviderTest(config: ProviderConfig) {
        viewModelScope.launch {
            update {
                copy(
                    testingProviderIds = testingProviderIds + config.id,
                    noticeMessage = "Testando ${config.displayName} (${config.model})…"
                )
            }
            try {
                val (ok, message) = recordProbeResult(config, probeProvider(config))
                if (ok) update { copy(noticeMessage = message) }
                else update { copy(errorMessage = message) }
            } finally {
                update { copy(testingProviderIds = testingProviderIds - config.id) }
            }
        }
    }

    /**
     * Sends the same probe to any configured provider by id (1.0.0, spec
     * §6.4) — not only the active one. An unconfigured provider (cloud kind
     * without a key) is not probed: the probe would fail with a missing-key
     * error, which says nothing about the endpoint, so no status is recorded
     * and the user is told what is missing instead.
     */
    fun testProviderById(providerId: String) {
        val config = _uiState.value.providerConfigs.firstOrNull { it.id == providerId }
        if (config == null) {
            update { copy(errorMessage = "Provedor não encontrado para testar.") }
            return
        }
        if (!config.isConfigured) {
            update { copy(noticeMessage = "Provedor ${config.displayName} não está configurado (falta a chave). Configure-o antes de testar.") }
            return
        }
        launchProviderTest(config)
    }

    /**
     * Probes every configured provider in turn; one failure does not stop
     * the others. Unconfigured providers are skipped (not probed, see
     * [testProviderById]) and counted in the summary.
     */
    fun testAllProviders() {
        val configs = _uiState.value.providerConfigs.filter { it.isConfigured }
        if (configs.isEmpty()) {
            update { copy(errorMessage = "Nenhum provedor configurado para testar.") }
            return
        }
        viewModelScope.launch {
            var okCount = 0
            var failCount = 0
            for (config in configs) {
                update { copy(testingProviderIds = testingProviderIds + config.id) }
                try {
                    val (ok, _) = recordProbeResult(config, probeProvider(config))
                    if (ok) okCount++ else failCount++
                } finally {
                    update { copy(testingProviderIds = testingProviderIds - config.id) }
                }
            }
            val skipped = _uiState.value.providerConfigs.size - configs.size
            update {
                copy(
                    noticeMessage = buildString {
                        append("Testes concluídos: $okCount OK, $failCount falharam.")
                        if (skipped > 0) append(" $skipped sem configurar (não testados).")
                    }
                )
            }
        }
    }

    // ---- 0.7.0 agent workspace discovery ---------------------------------

    /**
     * Reads a bounded, path-aware snapshot from the selected SAF tree.
     * Open tabs override disk content (they may contain unsaved edits), while
     * the SHA-256 and provider metadata remain tied to the disk snapshot used
     * later for optimistic-concurrency checks.
     */
    private suspend fun collectAgentWorkspaceSnapshot(): AgentWorkspaceSnapshot {
        val workspace = _uiState.value.workspace
            ?: throw IllegalStateException("Abra um workspace antes de iniciar o agente.")
        val files = mutableListOf<AgentWorkspaceFileSnapshot>()
        val directories = linkedMapOf<String, AgentWorkspaceDirectorySnapshot>()
        val visited = mutableSetOf<String>()
        val openTabs = documentTabs.tabs.associateBy { it.documentId }
        val priorityIds = openTabs.keys
        var visitedEntries = 0
        var omittedFiles = 0
        var unreadableFiles = 0
        var totalReadBytes = 0L
        directories[""] = AgentWorkspaceDirectorySnapshot("", workspace.rootDocumentId, workspace.canCreateChildren)

        suspend fun visit(parentId: String, parentPath: String, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > MAX_AGENT_WORKSPACE_DEPTH || !visited.add(parentId)) return
            val children = repository.listChildren(
                parentId,
                maxEntries = MAX_AGENT_ENTRIES_PER_DIRECTORY,
                expectedTreeUri = workspace.treeUri
            )
                .sortedWith(compareByDescending<WorkspaceEntry> { it.documentId in priorityIds }
                    .thenBy { !it.isDirectory }
                    .thenBy { it.name.lowercase() })
            if (children.size >= MAX_AGENT_ENTRIES_PER_DIRECTORY) omittedFiles++
            for (entry in children) {
                currentCoroutineContext().ensureActive()
                visitedEntries++
                if (visitedEntries > MAX_AGENT_WORKSPACE_ENTRIES) {
                    omittedFiles += children.size
                    return
                }
                val name = runCatching { WorkspaceFileRules.validateName(entry.name) }.getOrNull()
                if (name == null) {
                    omittedFiles++
                    continue
                }
                val path = if (parentPath.isEmpty()) name else "$parentPath/$name"
                if (!com.x4r.nexcode.core.agent.AgentWorkspacePath.isSafeRelativePath(path)) {
                    omittedFiles++
                    continue
                }
                if (entry.isDirectory) {
                    directories[path] = AgentWorkspaceDirectorySnapshot(path, entry.documentId, entry.canCreateChildren)
                    if (!AgentWorkspaceContextBuilder.isExcludedDirectory(name)) {
                        visit(entry.documentId, path, depth + 1)
                    }
                    continue
                }
                if (!entry.isEditableText) continue
                if (AgentWorkspaceContextBuilder.isSensitiveFile(path)) {
                    omittedFiles++
                    continue
                }
                if (files.size >= MAX_AGENT_WORKSPACE_FILES || (entry.sizeBytes ?: 0L) > MAX_AGENT_FILE_BYTES) {
                    omittedFiles++
                    continue
                }
                try {
                    val diskFile = repository.readTextFile(
                        entry.documentId,
                        maxBytes = MAX_AGENT_FILE_BYTES,
                        expectedTreeUri = workspace.treeUri
                    )
                    val tab = openTabs[entry.documentId]
                    val visibleContent = tab?.content ?: diskFile.content
                    val contentBytes = visibleContent.toByteArray(Charsets.UTF_8).size.toLong()
                    if (totalReadBytes + contentBytes > MAX_AGENT_WORKSPACE_BYTES) {
                        omittedFiles++
                        continue
                    }
                    totalReadBytes += contentBytes
                    files += AgentWorkspaceFileSnapshot(
                        path = path,
                        documentId = entry.documentId,
                        parentDocumentId = parentId,
                        content = visibleContent,
                        sha256 = diskFile.contentSha256,
                        lastModifiedMillis = diskFile.lastModifiedMillis,
                        sizeBytes = diskFile.sizeBytes,
                        canWrite = diskFile.canWrite,
                        canDelete = entry.canDelete,
                        mimeType = diskFile.mimeType
                    )
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    unreadableFiles++
                    omittedFiles++
                }
            }
        }

        visit(workspace.rootDocumentId, "", 0)
        return AgentWorkspaceSnapshot(
            files = files,
            directories = directories,
            workspaceTreeUri = workspace.treeUri.toString(),
            workspaceRootDocumentId = workspace.rootDocumentId,
            omittedFiles = omittedFiles,
            unreadableFiles = unreadableFiles
        )
    }

    // ---- 0.7.0 agent (workspace plan -> multi-file diff -> approval) ------

    fun startAgentRun(goal: String) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty() || _uiState.value.isAgentApplying) return
        val provider = activeProvider
        if (provider != null && HttpAiProvider(provider).supportsToolCalling) {
            startToolAgentRun(trimmed, provider)
            return
        }
        val providerSafeGoal = SecretRedactor.redact(trimmed)
        val generation = ++agentRunGeneration
        activeAgentEngine?.cancel()
        activeAgentEngine = null
        pendingAgentApprovalDecision?.complete(false)
        pendingAgentApprovalDecision = null
        agentJob?.cancel()
        // 0.9.9, H-03: the plan stores the goal in memory/UI — send it the
        // redacted goal, same as the copy that goes to the provider.
        var plan = AgentPlanner.planForGoal(providerSafeGoal, provider != null)
        update {
            copy(
                agentPlan = plan,
                proposedDiffs = emptyList(),
                pendingAgentApproval = null,
                isAgentRunning = false,
                editorTab = EditorTab.CHAT
            )
        }
        if (provider == null) {
            update { copy(noticeMessage = "Plano criado, mas sem provedor o agente não executa nenhum passo. Configure um provedor para continuar.") }
            return
        }
        update { copy(isAgentRunning = true, errorMessage = null) }
        agentJob = viewModelScope.launch {
            var activeStepId = "s1"
            try {
                plan = AgentPlanner.startNextStep(plan)
                update { copy(agentPlan = plan) }
                val snapshot = collectAgentWorkspaceSnapshot()
                currentCoroutineContext().ensureActive()
                if (_uiState.value.workspace?.treeUri?.toString() != snapshot.workspaceTreeUri ||
                    _uiState.value.workspace?.rootDocumentId != snapshot.workspaceRootDocumentId
                ) {
                    throw IllegalStateException("O workspace foi trocado durante a análise. Inicie o agente novamente na pasta desejada.")
                }
                if (snapshot.files.isEmpty()) {
                    throw IllegalStateException("Nenhum arquivo de texto elegível foi encontrado no workspace dentro dos limites de análise.")
                }
                val workspaceContext = AgentWorkspaceContextBuilder.build(
                    snapshot.files,
                    activePath = _uiState.value.openFile?.relativePath ?: _uiState.value.openFile?.name,
                    // 1.0.0: the agent context cap is a Control Center
                    // preference (default 44 000, same as the old constant).
                    maxChars = _uiState.value.aiSettings.agentContextMaxChars
                )
                plan = AgentPlanner.withSummary(
                    plan,
                    summary = "Workspace analisado. Aguardando plano do modelo.",
                    filesAnalyzed = workspaceContext.includedFiles,
                    filesOmitted = snapshot.omittedFiles + workspaceContext.omittedFiles
                )
                plan = AgentPlanner.completeStep(plan, "s1")

                activeStepId = "s2"
                plan = AgentPlanner.startNextStep(plan)
                update { copy(agentPlan = plan) }
                val generatedRepoMap = RepoMapGenerator.generate(
                    snapshot.files.map { file ->
                        FileEntry(
                            relPath = file.path,
                            symbols = RepoSymbolExtractor.extract(file.path, SecretRedactor.redact(file.content))
                        )
                    },
                    maxChars = MAX_AGENT_REPOMAP_CHARS
                )
                val context = buildList {
                    val workspaceLabel = SecretRedactor.redact(_uiState.value.workspace?.displayName ?: "projeto")
                    add("Workspace selecionado: $workspaceLabel. Os caminhos dos arquivos são relativos à raiz.")
                    add(workspaceContext.text)
                    if (generatedRepoMap.isNotBlank()) {
                        add("Mapa estrutural gerado nesta execução (pode estar parcial):\n$generatedRepoMap")
                    }
                    _uiState.value.codeGraphRepoMap.takeIf { it.isNotBlank() && it != generatedRepoMap }?.let {
                        add("Mapa estrutural adicional salvo (pode estar parcial):\n${SecretRedactor.redact(it).take(MAX_AGENT_REPOMAP_CHARS)}")
                    }
                }
                val apiKey = keyVault.get(provider.keyRef ?: "")
                val response = HttpAiProvider(provider, apiKey).generate(
                    AiRequest(
                        prompt = "Tarefa solicitada: $providerSafeGoal\n\n" +
                            "Analise o workspace fornecido e faça um plano curto, concreto e ordenado. " +
                            "Depois, gere um único unified diff que possa alterar vários arquivos listados. " +
                            "Altere SOMENTE arquivos já presentes no contexto; não crie, exclua nem renomeie arquivos. " +
                            "Use caminhos relativos exatos da raiz do workspace nos cabeçalhos --- a/caminho e +++ b/caminho. " +
                            "Não inclua comandos de shell. Primeiro escreva o plano em texto simples; em seguida coloque o diff completo em um único bloco ```diff. " +
                            "Se não houver mudança segura, explique isso e não invente um diff.",
                        systemInstruction = SecretRedactor.redact(
                            // 1.0.0: the agent system instruction is the
                            // user's editable prefix (Control Center) plus
                            // the fixed safety rules, which are always
                            // appended and can never be removed. Redacted
                            // like the chat prompt: a secret in the custom
                            // prefix must never reach the provider.
                            _uiState.value.aiSettings.effectiveAgentSystemPrompt()
                        ),
                        context = context
                    )
                )
                currentCoroutineContext().ensureActive()
                if (generation != agentRunGeneration) return@launch
                if (_uiState.value.workspace?.treeUri?.toString() != snapshot.workspaceTreeUri ||
                    _uiState.value.workspace?.rootDocumentId != snapshot.workspaceRootDocumentId
                ) {
                    throw IllegalStateException("O workspace foi trocado enquanto o modelo preparava a proposta. Nenhum arquivo foi alterado.")
                }
                val parsed = AgentResponseParser.parse(response.text)
                    ?: throw IllegalStateException("O modelo não devolveu um plano seguido de um unified diff válido. Nenhum arquivo foi alterado.")
                // 1.0.0: the per-run proposed-files cap is a Control Center
                // preference (default 20, same as the old constant).
                val maxProposedFiles = _uiState.value.aiSettings.agentMaxProposedFiles
                if (parsed.fileSectionCount > maxProposedFiles) {
                    throw IllegalStateException("A proposta contém ${parsed.fileSectionCount} arquivos; o limite por execução é $maxProposedFiles.")
                }
                plan = AgentPlanner.withSummary(
                    plan,
                    summary = parsed.planSummary.ifBlank { "O modelo não forneceu um resumo do plano." },
                    filesAnalyzed = workspaceContext.includedFiles,
                    filesOmitted = snapshot.omittedFiles + workspaceContext.omittedFiles
                )
                plan = AgentPlanner.completeStep(plan, "s2")

                activeStepId = "s3"
                plan = AgentPlanner.startNextStep(plan)
                update { copy(agentPlan = plan) }
                val availableFiles = snapshot.files.filter { it.path in workspaceContext.modifiablePaths }
                val fileByPath = availableFiles.associateBy { it.path }
                val sections = UnifiedPatch.parsePatch(parsed.unifiedDiff)
                val unsupported = sections.firstOrNull { it.isNewFile || it.isDelete }
                if (unsupported != null) {
                    throw IllegalStateException("A proposta tenta criar ou excluir '${unsupported.path}'. A 0.7.0 aceita apenas edição de arquivos existentes.")
                }
                val currentContents = availableFiles.associate { it.path to it.content }
                val applied = UnifiedPatch.applyPatch(currentContents, parsed.unifiedDiff)
                if (applied is com.x4r.nexcode.core.tools.PatchApplyResult.Failed) {
                    throw IllegalStateException("Diff inválido: ${applied.failures.take(3).joinToString("; ")}")
                }
                val result = applied as com.x4r.nexcode.core.tools.PatchApplyResult.Applied
                val proposals = sections.mapNotNull { section ->
                    val source = fileByPath[section.path]
                        ?: throw IllegalStateException("O diff referencia '${section.path}', que não foi incluído no snapshot do workspace.")
                    if (!source.canWrite) throw IllegalStateException("O arquivo '${section.path}' está em modo somente leitura.")
                    val newContent = result.newContents[section.path]
                        ?: throw IllegalStateException("O modelo não produziu conteúdo para '${section.path}'.")
                    if (newContent == source.content) return@mapNotNull null
                    ProposedDiff(
                        id = "diff-${System.currentTimeMillis()}-${proposalsId.incrementAndGet()}",
                        path = section.path,
                        oldContent = source.content,
                        newContent = newContent,
                        hunks = TextDiff.computeDiff(source.content, newContent),
                        documentId = source.documentId,
                        workspaceTreeUri = snapshot.workspaceTreeUri,
                        workspaceRootDocumentId = snapshot.workspaceRootDocumentId,
                        baseSha256 = source.sha256,
                        baseLastModifiedMillis = source.lastModifiedMillis,
                        baseSizeBytes = source.sizeBytes,
                        mimeType = source.mimeType,
                        canDelete = source.canDelete,
                        checkpointContent = source.content
                    )
                }
                if (proposals.isEmpty()) {
                    throw IllegalStateException("O diff não altera nenhum dos arquivos do workspace.")
                }
                plan = AgentPlanner.completeStep(plan, "s3")
                plan = AgentPlanner.startNextStep(plan) // APPLY must stop at WAITING_APPROVAL.
                update {
                    copy(
                        agentPlan = plan,
                        proposedDiffs = proposals,
                        noticeMessage = "Plano pronto: ${proposals.size} arquivo(s) proposto(s). Revise e aprove os hunks antes de gravar."
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                plan = AgentPlanner.failStep(plan, activeStepId, errorDetailFor(error) ?: "falha ao executar o agente")
                if (generation == agentRunGeneration) {
                    update { copy(agentPlan = plan, errorMessage = "Agente: falha ao executar o passo.", errorDetail = errorDetailFor(error)) }
                }
            } finally {
                if (generation == agentRunGeneration) {
                    update { copy(isAgentRunning = false) }
                    agentJob = null
                }
            }
        }
    }


    /**
     * Native tool-calling path for providers that expose the OpenAI
     * Chat Completions tools protocol. Other providers keep the reviewed
     * unified-diff path in startAgentRun().
     */
    private fun startToolAgentRun(goal: String, provider: ProviderConfig) {
        if (_uiState.value.isAgentApplying) return
        val selectedWorkspace = _uiState.value.workspace
        if (selectedWorkspace == null) {
            update { copy(noticeMessage = "Abra um workspace antes de iniciar o agente.") }
            return
        }

        val redactedGoal = redactUserPrompt(goal)
        val generation = ++agentRunGeneration
        activeAgentEngine?.cancel()
        activeAgentEngine = null
        pendingAgentApprovalDecision?.complete(false)
        pendingAgentApprovalDecision = null
        agentJob?.cancel()

        update {
            copy(
                chatMessages = chatMessages + ChatMessage(MessageRole.USER, redactedGoal.text),
                agentPlan = null,
                proposedDiffs = emptyList(),
                pendingAgentApproval = null,
                isAgentRunning = true,
                errorMessage = null,
                errorDetail = null,
                noticeMessage = "Agente conectado ao workspace. Preparando contexto."
            )
        }
        if (redactedGoal.wasRedacted) {
            update { copy(noticeMessage = "Parte do objetivo parecia um segredo e foi redigida antes de enviar ao provedor.") }
        }
        persistActiveSession()

        agentJob = viewModelScope.launch {
            var engine: AgentEngine? = null
            try {
                val apiKey = keyVault.get(provider.keyRef ?: "")
                val toolProvider = HttpAiProvider(provider, apiKey)
                check(toolProvider.supportsToolCalling) {
                    "Este provedor não oferece chamadas nativas de ferramentas. O fluxo de diff revisável permanece disponível."
                }

                val snapshot = collectAgentWorkspaceSnapshot()
                currentCoroutineContext().ensureActive()
                val currentWorkspace = _uiState.value.workspace
                    ?: throw IllegalStateException("O workspace foi fechado durante a inicialização do agente.")
                if (currentWorkspace.treeUri.toString() != snapshot.workspaceTreeUri ||
                    currentWorkspace.rootDocumentId != snapshot.workspaceRootDocumentId ||
                    currentWorkspace.treeUri != selectedWorkspace.treeUri ||
                    currentWorkspace.rootDocumentId != selectedWorkspace.rootDocumentId
                ) {
                    throw IllegalStateException("O workspace mudou durante a inicialização. Inicie o agente novamente.")
                }

                val workspaceContext = AgentWorkspaceContextBuilder.build(
                    snapshot.files,
                    activePath = _uiState.value.openFile?.relativePath ?: _uiState.value.openFile?.name,
                    maxChars = _uiState.value.aiSettings.agentContextMaxChars
                )
                val initialContext = buildString {
                    append("Workspace selecionado: ")
                    append(SecretRedactor.redact(currentWorkspace.displayName))
                    append(". Todos os caminhos das ferramentas são relativos à raiz SAF selecionada.\n")
                    append("Contexto inicial limitado: ")
                    append(workspaceContext.includedFiles)
                    append(" arquivo(s) incluído(s), ")
                    append(snapshot.omittedFiles + workspaceContext.omittedFiles)
                    append(" omitido(s).\n")
                    if (workspaceContext.text.isNotBlank()) append(workspaceContext.text)
                    else append("O snapshot inicial não contém arquivos de texto elegíveis. Use list_files e read_file para investigar.")
                }

                val routing = WorkspaceToolRouting(
                    repository = repository,
                    beforeFileMutation = { path, documentId, operation ->
                        val openTab = documentTabs.get(documentId)
                        if (openTab?.isDirty == true) {
                            throw IllegalStateException(
                                "$path tem alterações não salvas no editor. Salve ou descarte essas alterações antes de permitir que o agente modifique o arquivo."
                            )
                        }
                        if (openTab != null && operation != "write") {
                            throw IllegalStateException(
                                "$path está aberto no editor. Feche a aba antes de permitir que o agente renomeie ou exclua o arquivo."
                            )
                        }
                    },
                    afterFileWrite = { _, documentId, content, saved ->
                        if (documentTabs.get(documentId) != null) {
                            documentTabs.updateContent(documentId, content)
                            documentTabs.markSaved(documentId, saved.lastModifiedMillis, saved.sizeBytes)
                            syncTabsToState()
                        }
                    }
                )
                routing.initialize(
                    expectedTreeUri = selectedWorkspace.treeUri,
                    expectedRootDocumentId = selectedWorkspace.rootDocumentId,
                    initiallyModifiableFiles = snapshot.files.filter { it.path in workspaceContext.modifiablePaths }
                )
                currentCoroutineContext().ensureActive()
                val engineInstance = AgentEngine(
                    provider = toolProvider,
                    registry = workspaceToolRegistry(routing)
                )
                engine = engineInstance
                activeAgentEngine = engineInstance

                engineInstance.setOnApprovalRequest { request ->
                    val decision = CompletableDeferred<Boolean>()
                    pendingAgentApprovalDecision?.complete(false)
                    pendingAgentApprovalDecision = decision
                    update {
                        copy(
                            pendingAgentApproval = request,
                            noticeMessage = "O agente está aguardando sua aprovação para ${request.toolName}."
                        )
                    }
                    try {
                        decision.await()
                    } finally {
                        if (pendingAgentApprovalDecision === decision) {
                            pendingAgentApprovalDecision = null
                            update { copy(pendingAgentApproval = null) }
                        }
                    }
                }

                engineInstance.setOnToolResult { toolName, result ->
                    if (generation == agentRunGeneration) {
                        val safeResult = SecretRedactor.redact(result).take(700)
                        update {
                            copy(
                                chatMessages = chatMessages + ChatMessage(
                                    MessageRole.SYSTEM,
                                    "Ferramenta $toolName: $safeResult"
                                )
                            )
                        }
                        persistActiveSession()
                    }
                }

                val result = engineInstance.run(redactedGoal.text, initialContext)
                if (generation != agentRunGeneration) return@launch

                val safeFinal = SecretRedactor.redact(result.message)
                    .ifBlank { "(O agente encerrou sem uma resposta final em texto.)" }
                update {
                    copy(
                        chatMessages = chatMessages + ChatMessage(MessageRole.ASSISTANT, safeFinal),
                        errorMessage = if (result.state == AgentEngineState.FAILED) "O agente não conseguiu concluir a tarefa." else null,
                        errorDetail = result.error?.let { detail -> SecretRedactor.redact(detail).take(300) },
                        noticeMessage = when (result.state) {
                            AgentEngineState.COMPLETED -> "Execução do agente concluída. Confira os resultados registrados no chat."
                            AgentEngineState.FAILED -> "Execução do agente encerrada com falha."
                            AgentEngineState.CANCELLED -> "Execução do agente cancelada."
                            else -> "Execução do agente encerrada."
                        }
                    )
                }
                persistActiveSession()
            } catch (error: CancellationException) {
                if (generation == agentRunGeneration) {
                    update {
                        copy(
                            pendingAgentApproval = null,
                            noticeMessage = "Execução do agente cancelada."
                        )
                    }
                }
                throw error
            } catch (error: Exception) {
                if (generation == agentRunGeneration) {
                    update {
                        copy(
                            chatMessages = chatMessages + ChatMessage(
                                MessageRole.SYSTEM,
                                "Falha do agente: ${errorDetailFor(error) ?: "erro não detalhado"}"
                            ),
                            errorMessage = "O agente não conseguiu executar a tarefa.",
                            errorDetail = errorDetailFor(error),
                            pendingAgentApproval = null
                        )
                    }
                    persistActiveSession()
                }
            } finally {
                if (activeAgentEngine === engine) activeAgentEngine = null
                pendingAgentApprovalDecision?.complete(false)
                pendingAgentApprovalDecision = null
                if (generation == agentRunGeneration) {
                    update { copy(isAgentRunning = false, pendingAgentApproval = null) }
                    agentJob = null
                }
            }
        }
    }

    fun resolveAgentToolApproval(approved: Boolean) {
        val decision = pendingAgentApprovalDecision ?: return
        update {
            copy(
                pendingAgentApproval = null,
                noticeMessage = if (approved) "Aprovação concedida. Executando a ferramenta." else "Operação recusada."
            )
        }
        decision.complete(approved)
    }

    fun approveAgentStep(stepId: String) {
        val plan = _uiState.value.agentPlan ?: return
        update { copy(agentPlan = AgentPlanner.approveStep(plan, stepId)) }
    }

    fun skipAgentStep(stepId: String) {
        val plan = _uiState.value.agentPlan ?: return
        if (stepId == "s4") {
            val diffs = _uiState.value.proposedDiffs.map { diff ->
                if (!diff.applied) diff.copy(discarded = true) else diff
            }
            var skipped = AgentPlanner.skipStep(plan, "s4")
            skipped = AgentPlanner.skipStep(skipped, "s5")
            update {
                copy(
                    agentPlan = skipped,
                    proposedDiffs = diffs,
                    noticeMessage = "As propostas restantes foram descartadas. Nenhum novo arquivo foi gravado."
                )
            }
            return
        }
        update { copy(agentPlan = AgentPlanner.skipStep(plan, stepId)) }
    }

    fun cancelAgentRun() {
        agentRunGeneration++
        activeAgentEngine?.cancel()
        activeAgentEngine = null
        pendingAgentApprovalDecision?.complete(false)
        pendingAgentApprovalDecision = null
        agentJob?.cancel()
        agentJob = null
        val plan = _uiState.value.agentPlan ?: run {
            update {
                copy(
                    isAgentRunning = false,
                    pendingAgentApproval = null,
                    noticeMessage = "Execução do agente cancelada."
                )
            }
            return
        }
        update {
            copy(
                agentPlan = AgentPlanner.cancel(plan),
                isAgentRunning = false,
                pendingAgentApproval = null,
                noticeMessage = "Execução do agente cancelada."
            )
        }
    }

    /** Apply a user-selected subset of hunks to the referenced SAF document. */
    fun applyProposedDiff(diffId: String, hunkIndexes: Set<Int>) {
        val initial = _uiState.value
        if (initial.isAgentApplying || initial.agentPlan?.cancelled == true) return
        val diff = initial.proposedDiffs.firstOrNull { it.id == diffId } ?: return
        if (diff.discarded || diff.applied) return
        if (initial.workspace?.treeUri?.toString() != diff.workspaceTreeUri ||
            initial.workspace?.rootDocumentId != diff.workspaceRootDocumentId
        ) {
            update { copy(errorMessage = "A proposta pertence a outro workspace. Reabra o projeto correto para aplicá-la.") }
            return
        }
        if (hunkIndexes.isEmpty() || hunkIndexes.any { it < 0 || it >= diff.hunks.size }) return
        update { copy(isAgentApplying = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val latestState = _uiState.value
                val latestDiff = latestState.proposedDiffs.firstOrNull { it.id == diffId }
                    ?: throw IllegalStateException("A proposta não está mais disponível.")
                if (latestDiff.discarded || latestDiff.applied) return@launch
                val selected = hunkIndexes.sorted().map { index ->
                    latestDiff.hunks.getOrNull(index)
                        ?: throw IllegalStateException("A revisão de ${latestDiff.path} mudou. Atualize a proposta antes de aplicar.")
                }
                if (_uiState.value.workspace?.treeUri?.toString() != latestDiff.workspaceTreeUri ||
                    _uiState.value.workspace?.rootDocumentId != latestDiff.workspaceRootDocumentId
                ) {
                    throw IllegalStateException("O workspace mudou. A proposta foi bloqueada.")
                }
                val expectedTree = android.net.Uri.parse(latestDiff.workspaceTreeUri)
                val currentDisk = repository.readTextFile(
                    latestDiff.documentId,
                    maxBytes = MAX_AGENT_FILE_BYTES,
                    expectedTreeUri = expectedTree
                )
                if (!currentDisk.contentSha256.equals(latestDiff.baseSha256, ignoreCase = true)) {
                    throw IllegalStateException("${latestDiff.path} foi alterado fora do NEXCODE. A proposta foi bloqueada para evitar sobrescrever mudanças externas.")
                }
                val currentTab = documentTabs.get(latestDiff.documentId)
                if (currentTab != null && currentTab.content != latestDiff.oldContent) {
                    throw IllegalStateException("O editor de ${latestDiff.path} mudou depois da proposta. Gere uma nova proposta antes de aplicar.")
                }
                if (currentTab?.isDirty == true) {
                    throw IllegalStateException("${latestDiff.path} tem edições não salvas. Salve o arquivo e gere uma nova proposta antes de aplicar; o agente não salvará alterações humanas silenciosamente.")
                }
                val newContent = TextDiff.applyAll(latestDiff.oldContent, selected)
                if (newContent == latestDiff.oldContent) return@launch

                var plan = _uiState.value.agentPlan
                    ?: throw IllegalStateException("O plano do agente não está mais disponível.")
                if (plan.cancelled) throw IllegalStateException("O plano foi cancelado; não é possível aplicar alterações.")

                val existingCheckpoint = plan.checkpoints.lastOrNull { it.label == AGENT_CHECKPOINT_LABEL }
                if (existingCheckpoint == null) {
                    val snapshots = _uiState.value.proposedDiffs
                        .filterNot { it.discarded }
                        .associate { it.path to it.checkpointContent }
                    val checkpoint = checkpointStore.create(
                        sessionId = _uiState.value.activeSessionId ?: "default",
                        label = AGENT_CHECKPOINT_LABEL,
                        snapshots = snapshots
                    )
                    plan = AgentPlanner.addCheckpoint(
                        plan,
                        com.x4r.nexcode.core.agent.AgentCheckpoint(checkpoint.id, checkpoint.label, checkpoint.snapshots)
                    )
                    // Publish the durable checkpoint before the first SAF write.
                    // If the provider rejects that write, the user must still be
                    // able to see and restore the checkpoint that already exists.
                    update { copy(agentPlan = plan) }
                }

                val applyStep = plan.steps.firstOrNull { it.id == "s4" }
                    ?: throw IllegalStateException("A etapa de aprovação do plano não existe.")
                when (applyStep.status) {
                    com.x4r.nexcode.core.agent.AgentStepStatus.WAITING_APPROVAL -> {
                        plan = AgentPlanner.approveStep(plan, "s4")
                        plan = AgentPlanner.startNextStep(plan)
                    }
                    com.x4r.nexcode.core.agent.AgentStepStatus.PENDING -> {
                        plan = AgentPlanner.startNextStep(plan)
                        if (plan.steps.first { it.id == "s4" }.status == com.x4r.nexcode.core.agent.AgentStepStatus.WAITING_APPROVAL) {
                            plan = AgentPlanner.approveStep(plan, "s4")
                            plan = AgentPlanner.startNextStep(plan)
                        }
                    }
                    com.x4r.nexcode.core.agent.AgentStepStatus.RUNNING -> Unit
                    else -> throw IllegalStateException("A etapa de aplicação não aceita novas alterações neste estado.")
                }
                if (plan.steps.first { it.id == "s4" }.status != com.x4r.nexcode.core.agent.AgentStepStatus.RUNNING) {
                    throw IllegalStateException("A aplicação não recebeu aprovação válida.")
                }

                val saved = repository.writeTextFile(
                    documentId = latestDiff.documentId,
                    content = newContent,
                    expectedLastModifiedMillis = latestDiff.baseLastModifiedMillis,
                    expectedSizeBytes = latestDiff.baseSizeBytes,
                    expectedSha256 = latestDiff.baseSha256,
                    expectedTreeUri = expectedTree
                )
                if (currentTab != null) {
                    documentTabs.updateContent(latestDiff.documentId, newContent)
                    documentTabs.markSaved(latestDiff.documentId, saved.lastModifiedMillis, saved.sizeBytes)
                    syncTabsToState()
                }

                val updatedDiffs = _uiState.value.proposedDiffs.map { item ->
                    if (item.id != diffId) item else item.copy(
                        oldContent = newContent,
                        hunks = TextDiff.computeDiff(newContent, item.newContent),
                        applied = newContent == item.newContent,
                        baseSha256 = WorkspaceFileRules.sha256(newContent),
                        baseLastModifiedMillis = saved.lastModifiedMillis,
                        baseSizeBytes = saved.sizeBytes
                    )
                }
                val reviewedPlan = resolveAgentReview(updatedDiffs, plan)
                update {
                    copy(
                        agentPlan = reviewedPlan,
                        proposedDiffs = updatedDiffs,
                        noticeMessage = if (newContent == latestDiff.newContent)
                            "${latestDiff.path}: todos os hunks aprovados foram gravados. Checkpoint criado antes da primeira alteração."
                        else "${latestDiff.path}: ${selected.size} hunk(s) gravado(s); revise os hunks restantes."
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                update { copy(errorMessage = "Não foi possível aplicar a proposta.", errorDetail = errorDetailFor(error)) }
            } finally {
                update { copy(isAgentApplying = false) }
            }
        }
    }

    private fun resolveAgentReview(
        diffs: List<ProposedDiff>,
        initialPlan: AgentPlan?
    ): AgentPlan? {
        var plan = initialPlan ?: return null
        if (plan.cancelled || diffs.any { !it.applied && !it.discarded }) return plan
        val anyChangeWasApplied = diffs.any { it.oldContent != it.checkpointContent }
        if (!anyChangeWasApplied) {
            plan = AgentPlanner.skipStep(plan, "s4")
            plan = AgentPlanner.skipStep(plan, "s5")
            return plan
        }
        val applyStatus = plan.steps.firstOrNull { it.id == "s4" }?.status
        if (applyStatus == com.x4r.nexcode.core.agent.AgentStepStatus.RUNNING) {
            plan = AgentPlanner.completeStep(plan, "s4")
        } else if (applyStatus == com.x4r.nexcode.core.agent.AgentStepStatus.WAITING_APPROVAL) {
            plan = AgentPlanner.approveStep(plan, "s4")
            plan = AgentPlanner.startNextStep(plan)
            plan = AgentPlanner.completeStep(plan, "s4")
        }
        plan = AgentPlanner.startNextStep(plan)
        if (plan.steps.firstOrNull { it.id == "s5" }?.status == com.x4r.nexcode.core.agent.AgentStepStatus.RUNNING) {
            // VERIFY diagnoses the APPLIED content: see
            // [countVerifyDiagnosticsErrors] — oldContent already holds the
            // content just written (applyProposedDiff reassigns it before
            // this review runs), so this is not the pre-apply text.
            val errors = countVerifyDiagnosticsErrors(diffs)
            plan = if (errors == 0) AgentPlanner.completeStep(plan, "s5")
            else AgentPlanner.failStep(plan, "s5", "$errors erro(s) de diagnóstico local após aplicar as alterações.")
        }
        return plan
    }

    fun discardProposedDiff(diffId: String) {
        if (_uiState.value.isAgentApplying) return
        val updatedDiffs = _uiState.value.proposedDiffs.map {
            if (it.id == diffId && !it.applied) it.copy(discarded = true) else it
        }
        val plan = resolveAgentReview(updatedDiffs, _uiState.value.agentPlan)
        update {
            copy(
                proposedDiffs = updatedDiffs,
                agentPlan = plan,
                noticeMessage = "Proposta descartada para este arquivo."
            )
        }
    }

    /** Restore every changed file covered by the checkpoint, guarded by its latest content hash. */
    fun rewindCheckpoint(checkpointId: String) {
        val snapshots = checkpointStore.restore(checkpointId) ?: run {
            update { copy(errorMessage = "Checkpoint ausente ou corrompido.") }
            return
        }
        if (_uiState.value.isAgentApplying) return
        update { copy(isAgentApplying = true, errorMessage = null) }
        viewModelScope.launch {
            var restoredCount = 0
            var updatedDiffs = _uiState.value.proposedDiffs
            try {
                val currentSnapshot = collectAgentWorkspaceSnapshot()
                val checkpointDiffs = updatedDiffs.filter { it.path in snapshots.keys }
                if (checkpointDiffs.any {
                        it.workspaceTreeUri != currentSnapshot.workspaceTreeUri ||
                            it.workspaceRootDocumentId != currentSnapshot.workspaceRootDocumentId
                    }
                ) {
                    throw IllegalStateException("Este checkpoint pertence a outro workspace. Abra o projeto original antes de restaurar.")
                }
                val currentByPath = currentSnapshot.files.associateBy { it.path }
                // Preflight every target before the first write. SAF does not
                // offer a multi-document transaction, but this avoids a known
                // conflict in a later file causing an avoidable partial rewind.
                val restoreTargets = snapshots.mapNotNull { (path, originalContent) ->
                    val diffIndex = updatedDiffs.indexOfFirst { it.path == path }
                    if (diffIndex < 0) return@mapNotNull null
                    val diff = updatedDiffs[diffIndex]
                    val current = currentByPath[path]
                        ?: throw IllegalStateException("O arquivo $path não está mais disponível no workspace.")
                    if (current.content == originalContent) return@mapNotNull null
                    if (current.content != diff.oldContent || !current.sha256.equals(diff.baseSha256, ignoreCase = true)) {
                        throw IllegalStateException("$path mudou depois da aplicação. O checkpoint não será gravado sobre uma edição externa.")
                    }
                    Triple(path, originalContent, current)
                }
                for ((path, originalContent, current) in restoreTargets) {
                    currentCoroutineContext().ensureActive()
                    val saved = repository.writeTextFile(
                        documentId = current.documentId,
                        content = originalContent,
                        expectedLastModifiedMillis = current.lastModifiedMillis,
                        expectedSizeBytes = current.sizeBytes,
                        expectedSha256 = current.sha256,
                        expectedTreeUri = android.net.Uri.parse(currentSnapshot.workspaceTreeUri)
                    )
                    documentTabs.get(current.documentId)?.let {
                        documentTabs.updateContent(current.documentId, originalContent)
                        documentTabs.markSaved(current.documentId, saved.lastModifiedMillis, saved.sizeBytes)
                    }
                    updatedDiffs = updatedDiffs.map { item ->
                        if (item.path != path) item else item.copy(
                            oldContent = originalContent,
                            hunks = TextDiff.computeDiff(originalContent, item.newContent),
                            applied = originalContent == item.newContent,
                            discarded = false,
                            baseSha256 = WorkspaceFileRules.sha256(originalContent),
                            baseLastModifiedMillis = saved.lastModifiedMillis,
                            baseSizeBytes = saved.sizeBytes
                        )
                    }
                    restoredCount++
                    // Reflect each confirmed SAF write immediately. If a later
                    // provider operation fails, the UI must not lie about files
                    // already restored successfully.
                    syncTabsToState()
                    update {
                        copy(
                            proposedDiffs = updatedDiffs,
                            noticeMessage = "$restoredCount arquivo(s) restaurado(s) do checkpoint."
                        )
                    }
                }
                var plan = _uiState.value.agentPlan
                if (restoredCount > 0 && plan != null) {
                    plan = AgentPlanner.reopenStep(plan, "s4")
                    plan = AgentPlanner.reopenStep(plan, "s5")
                    plan = AgentPlanner.startNextStep(plan)
                }
                syncTabsToState()
                update {
                    copy(
                        proposedDiffs = updatedDiffs,
                        agentPlan = plan,
                        noticeMessage = if (restoredCount > 0) "$restoredCount arquivo(s) restaurado(s) do checkpoint. Reveja as propostas antes de reaplicar."
                        else "Os arquivos já correspondem ao conteúdo do checkpoint."
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                var plan = _uiState.value.agentPlan
                if (restoredCount > 0 && plan != null) {
                    plan = AgentPlanner.reopenStep(plan, "s4")
                    plan = AgentPlanner.reopenStep(plan, "s5")
                    plan = AgentPlanner.startNextStep(plan)
                }
                update {
                    copy(
                        proposedDiffs = updatedDiffs,
                        agentPlan = plan,
                        errorMessage = if (restoredCount > 0)
                            "Restauração parcial: $restoredCount arquivo(s) foram restaurados antes da falha. Reveja as propostas restantes antes de continuar."
                        else "Falha ao restaurar checkpoint.",
                        errorDetail = errorDetailFor(error)
                    )
                }
            } finally {
                update { copy(isAgentApplying = false) }
            }
        }
    }

    // ---- Redesign: code graph --------------------------------------------

    fun buildCodeGraph() {
        val workspace = _uiState.value.workspace
        if (workspace == null) {
            update { copy(codeGraphStatus = "Abra um workspace antes de montar o mapa do projeto.") }
            return
        }
        viewModelScope.launch {
            update { copy(codeGraphStatus = "Indexando projeto…") }
            try {
                val files = LinkedHashMap<String, String>()
                // Open tabs first (their in-memory content is the freshest).
                documentTabs.tabs.forEach { tab -> files[tab.name] = tab.content }
                // Then explorer files, bounded so a huge project cannot stall the phone.
                var read = 0
                for (item in explorerItems()) {
                    if (read >= MAX_GRAPH_FILES) break
                    val entry = item.entry
                    if (entry.isDirectory || !entry.isEditableText) continue
                    if (entry.name in files) continue
                    try {
                        val opened = repository.readTextFile(entry.documentId)
                        files[entry.name] = opened.content
                        read++
                    } catch (_: Exception) {
                        // Unreadable file: skip it, the graph stays partial but honest.
                    }
                }
                graphFiles.clear()
                graphFiles.putAll(files)
                repoMapCache.invalidate()
                val entries = repoMapCache.entries()
                val symbols = entries.sumOf { it.symbols.size }
                update {
                    copy(
                        codeGraphStatus = "Mapa atualizado: ${entries.size} arquivos, $symbols símbolos.",
                        codeGraphRepoMap = repoMapCache.repoMap()
                    )
                }
            } catch (error: Exception) {
                update { copy(codeGraphStatus = "Falha ao indexar o código.") }
            }
        }
    }

    fun findUsages(symbol: String) {
        val trimmed = symbol.trim()
        if (trimmed.isEmpty()) return
        val usages = repoMapCache.findUsages(trimmed)
        update { copy(codeGraphUsages = usages) }
    }

    fun clearUsages() {
        update { copy(codeGraphUsages = emptyList()) }
    }

    fun openGraphUsage(occurrence: SymbolOccurrence) {
        val entry = explorerItems().firstOrNull { it.entry.name == occurrence.relPath.substringAfterLast('/') }?.entry
        if (entry != null) {
            openFile(entry)
            update { copy(codeGraphUsages = emptyList()) }
        } else {
            update { copy(noticeMessage = "Arquivo ${occurrence.relPath} não está no explorador carregado.") }
        }
    }

    // ---- Redesign: terminal ----------------------------------------------

    fun openTerminalSession() {
        val cwd = _uiState.value.workspace?.let { java.io.File(application.filesDir, "terminal-cwd").apply { mkdirs() } }
            ?: application.filesDir
        // 0.9.9, M-10 (integração): TerminalManager caps simultaneous sessions
        // at 8 with require(); surface it as a notice instead of crashing the
        // UI caller (the Linux path already catches via its own try/catch).
        val handle = try {
            terminalManager.openSession(cwd)
        } catch (error: IllegalArgumentException) {
            update { copy(noticeMessage = error.message ?: "Limite de sessões do terminal atingido.") }
            return
        }
        terminalWorkingDirectories[handle.id] = cwd.canonicalFile
        update { copy(activeTerminalId = handle.id, bottomPanelTab = BottomPanelTab.TERMINAL, bottomPanelExpanded = true) }
    }

    fun closeTerminalSession(id: String) {
        val linuxPolicy = linuxTerminalPolicies.remove(id)
        terminalWorkingDirectories.remove(id)
        val closingSession = terminalManager.closeSession(id)
        linuxPolicy?.workspaceDirectory?.let { stagedWorkspace ->
            if (closingSession == null || !closingSession.running) {
                stagedWorkspace.deleteRecursively()
            } else {
                viewModelScope.launch(Dispatchers.IO) {
                    val exited = withTimeoutOrNull(5_000) {
                        while (closingSession.running) delay(100)
                        true
                    } == true
                    // Never delete a live process's CWD. A timed-out workspace is
                    // intentionally retained rather than racing a still-running process.
                    if (exited) stagedWorkspace.deleteRecursively()
                }
            }
        }
        val remaining = terminalManager.sessionsFlow.value
        update { copy(activeTerminalId = remaining.firstOrNull()?.id) }
    }

    fun selectTerminalSession(id: String) {
        update { copy(activeTerminalId = id) }
    }

    fun sendTerminalInput(id: String, text: String) {
        val linuxPolicy = linuxTerminalPolicies[id]
        val policyCommand = if (linuxPolicy == null) text else listOf(
            "/data/data/com.termux/files/usr" to linuxPolicy.prefix.absolutePath,
            "/data/data/com.termux/files/home" to linuxPolicy.guestHome.absolutePath,
            "/home/nexcode" to linuxPolicy.guestHome.absolutePath,
            "/workspace" to linuxPolicy.workspaceDirectory.absolutePath,
            "/etc" to java.io.File(linuxPolicy.guestRoot, "etc").absolutePath,
            "/var" to java.io.File(linuxPolicy.guestRoot, "var").absolutePath,
            "/tmp" to java.io.File(linuxPolicy.guestRoot, "tmp").absolutePath,
            "/root" to java.io.File(linuxPolicy.guestRoot, "root").absolutePath,
            "/opt" to java.io.File(linuxPolicy.guestRoot, "opt").absolutePath,
            "/usr" to java.io.File(linuxPolicy.guestRoot, "usr").absolutePath,
            "/bin" to java.io.File(linuxPolicy.guestRoot, "bin").absolutePath,
            "/sbin" to java.io.File(linuxPolicy.guestRoot, "sbin").absolutePath,
            "/lib" to java.io.File(linuxPolicy.guestRoot, "lib").absolutePath,
            "/run" to java.io.File(linuxPolicy.guestRoot, "run").absolutePath,
            "/mnt" to java.io.File(linuxPolicy.guestRoot, "mnt").absolutePath
        ).fold(text) { command, (guest, host) -> rewriteGuestPath(command, guest, host) }
        val activeCwd = terminalWorkingDirectories[id]
            ?: linuxPolicy?.workspaceDirectory
            ?: application.filesDir
        val denied = ShellPolicy.denyReason(
            policyCommand,
            workspaceRoot = application.filesDir,
            cwd = activeCwd,
            // 0.9.9, H-07: the terminal may not touch app infrastructure. Normal
            // sessions are denied linux/, android-sdk/, linux-workspaces/,
            // checkpoints/, shared_prefs/ and databases/; Linux sessions drop
            // linux/ from the deny list (the rewritten guest paths point there)
            // and carve out their own staging directory as allowedRoot — without
            // it the session's own cwd would be denied.
            deniedRoots = if (linuxPolicy == null) {
                ShellPolicy.infraDeniedRoots(application.filesDir)
            } else {
                ShellPolicy.linuxTerminalDeniedRoots(application.filesDir)
            },
            allowedRoots = if (linuxPolicy == null) {
                emptyList()
            } else {
                listOf(linuxPolicy.workspaceDirectory)
            }
        )
        if (denied != null) {
            update { copy(errorMessage = denied) }
            return
        }
        // Only a standalone, validated `cd` changes the tracked host-side CWD.
        // pushd/popd, shell wrappers, environment mutation and chained cd are rejected.
        val commandTokens = ShellPolicy.extractTokens(policyCommand).filterNot { it == ";" }
        if (commandTokens.firstOrNull() == "cd" && commandTokens.size >= 2) {
            val rawTarget = commandTokens[1]
            val requested = java.io.File(rawTarget).let { if (it.isAbsolute) it else java.io.File(activeCwd, rawTarget) }
            val nextCwd = runCatching { requested.canonicalFile }.getOrNull()
            if (nextCwd?.isDirectory == true) terminalWorkingDirectories[id] = nextCwd
        }
        terminalManager.writeTo(id, text)
    }

    // ---- Redesign: Shizuku / Linux ----------------------------------------

    fun refreshShizuku() {
        shizukuManager.refresh()
        update { copy(shizukuState = shizukuManager.state.value) }
    }

    fun requestShizukuPermission() {
        shizukuManager.requestPermission()
    }

    fun bindShizuku() {
        shizukuManager.bindUserService()
        update { copy(shizukuState = shizukuManager.state.value) }
    }

    fun testShizukuUid() {
        viewModelScope.launch {
            val uid = shizukuManager.privilegedUid()
            update {
                copy(
                    noticeMessage = if (uid != null) "Shizuku respondeu: UID do serviço = $uid (2000 = shell)." else "Serviço Shizuku não vinculado. Toque em \"Vincular serviço\"."
                )
            }
        }
    }

    fun refreshLinuxStatus() {
        val prefix = java.io.File(application.filesDir, "linux")
        val distroStatuses = PocketLinuxDistribution.entries.associate { distribution ->
            val rootfs = distribution.rootfs(prefix)
            val message = if (!rootfs.exists()) {
                "Não instalada"
            } else {
                runCatching {
                    distribution.validateRootfs(rootfs, prefix)
                    "Instalada e validada · ${distribution.imageReference}"
                }.getOrElse { "Instalação inválida." }
            }
            distribution.id to message
        }
        update { copy(linuxStatus = linuxEnvironment.status(prefix), linuxDistroStatuses = distroStatuses) }
    }

    fun installLinuxPackages() {
        if (linuxInstallJob?.isActive == true) return
        val prefix = java.io.File(application.filesDir, "linux")
        update {
            copy(linuxStatus = LinuxEnvironmentStatus(
                LinuxEnvironmentState.INSTALLING, prefix,
                detail = "Preparando o prefixo privado. Pacotes são baixados por HTTPS e conferidos pelo SHA-256 informado no índice Termux."
            ), errorMessage = null, noticeMessage = null)
        }
        linuxInstallJob = viewModelScope.launch {
            try {
                val packages = listOf(
                    "bash", "coreutils", "proot", "git", "python", "python-pip", "ca-certificates", "nodejs",
                    "proot-distro", "tar", "xz-utils", "wget", "termux-tools", "openjdk-21",
                    "d8", "apksigner", "aapt", "aapt2", "aidl"
                )
                val report = linuxPackageInstaller.install(prefix, packages) { progress ->
                    update { copy(linuxStatus = LinuxEnvironmentStatus(
                        LinuxEnvironmentState.INSTALLING, prefix,
                        installedPackages = linuxPackageInstaller.installedPackages(prefix).toList().sorted(),
                        detail = progress.message
                    )) }
                }
                val installedPackageNames = linuxPackageInstaller.installedPackages(prefix)
                val repairedLaunchers = AndroidBuildToolchain.repairLaunchers(prefix, installedPackageNames)
                val sdkRoot = java.io.File(application.filesDir, "android-sdk")
                val buildTools = AndroidBuildToolchain.configureBuildTools(prefix, sdkRoot)
                val detected = linuxEnvironment.status(prefix)
                update { copy(linuxStatus = detected.copy(
                    installedPackages = installedPackageNames.toList().sorted(),
                    detail = "Base Termux privada preparada: ${report.installed.size} pacotes novos, ${report.bytesWritten} bytes extraídos; ${repairedLaunchers} launchers Java reparados. " +
                        (if (buildTools.ready) "Overlay nativo Build Tools ${buildTools.directory.name} preparado. " else "Build Tools incompleto: ${buildTools.missing.joinToString()}. ") +
                        "Agora instale Debian ou Ubuntu. A base não é uma distribuição Linux."
                ), noticeMessage = "Base Pocket Linux instalada. Debian/Ubuntu precisam ser instaladas separadamente; confira também a plataforma Android 36.") }
            } catch (error: CancellationException) {
                update { copy(linuxStatus = linuxEnvironment.status(prefix).copy(detail = "Instalação da base cancelada. Pacotes já concluídos foram preservados.")) }
                throw error
            } catch (error: Exception) {
                update { copy(linuxStatus = linuxEnvironment.status(prefix).copy(
                    state = LinuxEnvironmentState.BROKEN,
                    detail = "Instalação da base interrompida. Pacotes instalados anteriormente foram preservados."
                ), errorMessage = "Base Pocket Linux não foi concluída.") }
            } finally { linuxInstallJob = null }
        }
    }

    fun installPocketLinuxDistribution(distributionId: String) {
        if (linuxDistroInstallJob?.isActive == true || linuxInstallJob?.isActive == true) return
        val distribution = PocketLinuxDistribution.fromId(distributionId) ?: run {
            update { copy(errorMessage = "Distribuição Pocket Linux desconhecida.") }
            return
        }
        val prefix = java.io.File(application.filesDir, "linux")
        val packageNames = linuxPackageInstaller.installedPackages(prefix)
        val prerequisites = listOf("python", "proot", "proot-distro")
        val missing = prerequisites.filter { name ->
            name !in packageNames || !java.io.File(prefix, "bin/$name").exists()
        }
        if (missing.isNotEmpty()) {
            update { copy(errorMessage = "Instale primeiro a base Termux do Pocket Linux. Faltam: ${missing.joinToString()}.") }
            return
        }
        update { copy(
            installingLinuxDistro = distribution.id,
            linuxDistroStatuses = linuxDistroStatuses + (distribution.id to "Preparando instalação OCI ${distribution.imageReference}…"),
            errorMessage = null,
            noticeMessage = null
        ) }
        linuxDistroInstallJob = viewModelScope.launch {
            try {
                val result = PocketLinuxDistroInstaller(prefix).install(distribution) { line ->
                    update { copy(linuxDistroStatuses = linuxDistroStatuses + (distribution.id to line.take(240))) }
                }
                distribution.validateRootfs(result.rootfs, prefix)
                update { copy(
                    installingLinuxDistro = null,
                    linuxDistroStatuses = linuxDistroStatuses + (distribution.id to "Instalada e validada · ${distribution.imageReference}${if (result.alreadyInstalled) " (já estava instalada)" else ""}"),
                    noticeMessage = "${distribution.displayName} pronta. O terminal abrirá dentro do rootfs real, com /workspace montado."
                ) }
            } catch (error: CancellationException) {
                update { copy(
                    installingLinuxDistro = null,
                    linuxDistroStatuses = linuxDistroStatuses + (distribution.id to "Instalação cancelada. Verifique novamente antes de abrir o terminal.")
                ) }
                throw error
            } catch (error: Exception) {
                update { copy(
                    installingLinuxDistro = null,
                    linuxDistroStatuses = linuxDistroStatuses + (distribution.id to "Falha na instalação."),
                    errorMessage = "${distribution.displayName} não foi instalada."
                ) }
            } finally { linuxDistroInstallJob = null }
        }
    }

    fun cancelLinuxInstall() {
        linuxInstallJob?.cancel()
        linuxDistroInstallJob?.cancel()
    }

    fun refreshAndroidSdkStatus() {
        val sdkRoot = java.io.File(application.filesDir, "android-sdk")
        val installer = AndroidSdkInstaller(sdkRoot, java.io.File(application.cacheDir, "android-sdk-check"))
        val installed = AndroidSdkRepository.androidJar(sdkRoot, 36)
        update { copy(androidSdkStatus = if (installer.installed(36))
            "Plataforma Android API 36 completa disponível (${installed.length() / (1024 * 1024)} MiB de android.jar)."
        else "Plataforma Android API 36 incompleta ou não instalada; baixe o pacote completo.") }
    }

    fun installAndroidSdkPlatform() {
        if (androidSdkInstallJob?.isActive == true) return
        val sdkRoot = java.io.File(application.filesDir, "android-sdk")
        val installer = AndroidSdkInstaller(sdkRoot, java.io.File(application.cacheDir, "android-sdk-downloads"))
        update { copy(isInstallingAndroidSdk = true, androidSdkDownloadedBytes = 0L, androidSdkTotalBytes = null,
            androidSdkStatus = "Baixando metadados oficiais do Android SDK…", errorMessage = null) }
        androidSdkInstallJob = viewModelScope.launch {
            val coroutineContext = currentCoroutineContext()
            try {
                val jar = withContext(Dispatchers.IO) {
                    installer.installPlatform(36) { downloaded, total ->
                        coroutineContext.ensureActive()
                        update { copy(androidSdkDownloadedBytes = downloaded, androidSdkTotalBytes = total,
                            androidSdkStatus = if (total != null && total > 0L) "Baixando plataforma Android 36: ${downloaded / (1024 * 1024)} / ${total / (1024 * 1024)} MiB" else "Baixando plataforma Android 36…") }
                    }
                }
                update { copy(androidSdkStatus = "Plataforma Android API 36 completa instalada (${jar.length() / (1024 * 1024)} MiB de android.jar; source.properties e demais arquivos preservados).", noticeMessage = "Pacote completo da plataforma Android 36 extraído após validar o SHA-1 oficial.") }
            } catch (error: CancellationException) {
                update { copy(androidSdkStatus = "Download da plataforma Android API 36 cancelado.") }
                throw error
            } catch (error: Exception) {
                update { copy(androidSdkStatus = "SDK não instalado.", errorMessage = "Falha ao instalar a plataforma Android API 36.", errorDetail = errorDetailFor(error)) }
            } finally {
                androidSdkInstallJob = null
                update { copy(isInstallingAndroidSdk = false) }
            }
        }
    }

    fun cancelAndroidSdkInstall() {
        androidSdkInstallJob?.cancel()
    }


    fun openLinuxTerminalSession() = openLinuxTerminalSession(PocketLinuxDistribution.DEBIAN_TRIXIE.id)

    fun openLinuxTerminalSession(distributionId: String) {
        val distribution = PocketLinuxDistribution.fromId(distributionId) ?: run {
            update { copy(errorMessage = "Distribuição Pocket Linux desconhecida.") }
            return
        }
        val prefix = java.io.File(application.filesDir, "linux")
        val workspaceDirectory = java.io.File(
            application.filesDir,
            "linux-workspaces/session-${System.currentTimeMillis()}-${java.util.UUID.randomUUID().toString().take(8)}"
        )
        viewModelScope.launch {
            try {
                if (_uiState.value.workspace != null) {
                    appendOutput("Pocket Linux: preparando uma cópia privada do workspace para /workspace…")
                    repository.stageWorkspace(workspaceDirectory) { count, name ->
                        appendOutput("Pocket Linux staging: $count arquivos ($name).")
                    }
                } else if (!workspaceDirectory.isDirectory && !workspaceDirectory.mkdirs()) {
                    error("Não foi possível criar o diretório privado /workspace.")
                }
                val spec = PocketLinuxRuntime.prepare(prefix, distribution, workspaceDirectory)
                val handle = terminalManager.openCommandSession(
                    command = spec.executable,
                    args = spec.arguments,
                    environment = spec.environment,
                    cwd = spec.workingDirectory,
                    title = "Pocket Linux · ${distribution.displayName}"
                )
                linuxTerminalPolicies[handle.id] = LinuxTerminalPolicy(
                    workspaceDirectory = workspaceDirectory,
                    guestRoot = spec.guestRoot,
                    guestHome = spec.guestHome,
                    prefix = prefix
                )
                terminalWorkingDirectories[handle.id] = spec.workingDirectory.canonicalFile
                update { copy(activeTerminalId = handle.id, bottomPanelTab = BottomPanelTab.TERMINAL, bottomPanelExpanded = true,
                    noticeMessage = "${distribution.displayName} abriu com PRoot sem root Android. /workspace é uma cópia privada; as alterações não são sincronizadas automaticamente com a pasta SAF original.") }
            } catch (error: CancellationException) {
                workspaceDirectory.deleteRecursively()
                throw error
            } catch (error: Exception) {
                workspaceDirectory.deleteRecursively()
                update { copy(errorMessage = "Não foi possível iniciar o Pocket Linux.", errorDetail = errorDetailFor(error)) }
            }
        }
    }

    fun refreshPreviewAssets() = preparePreviewAssets(forceRefresh = true)

    fun preparePreviewAssets(forceRefresh: Boolean = false) {
        if (previewAssetsJob?.isActive == true) return
        val workspace = _uiState.value.workspace
        val existing = _uiState.value.previewAssetRoot?.let { java.io.File(it) }
        val sameWorkspace = _uiState.value.previewAssetWorkspaceUri == workspace?.treeUri?.toString()
        if (!forceRefresh && sameWorkspace && existing?.isDirectory == true) return
        if (workspace == null) {
            update { copy(previewAssetMessage = "Abra um workspace para habilitar recursos locais relativos.") }
            return
        }
        val destination = java.io.File(application.cacheDir, "nexcode-preview-assets-${System.currentTimeMillis()}")
        update { copy(isPreparingPreviewAssets = true, previewAssetMessage = "Preparando uma cópia somente leitura dos recursos do projeto…") }
        previewAssetsJob = viewModelScope.launch {
            try {
                val count = repository.stageWorkspace(destination)
                update { copy(
                    previewAssetRoot = destination.absolutePath,
                    previewAssetWorkspaceUri = workspace.treeUri.toString(),
                    previewAssetRevision = previewAssetRevision + 1,
                    isPreparingPreviewAssets = false,
                    previewAssetMessage = "Prévia local pronta: $count arquivos disponíveis. Recursos externos e rede continuam bloqueados."
                ) }
                // F-01 (1.0.0): deterministic cleanup of the previous staging
                // directory — one refresh must never leave two full workspace
                // copies on disk. stageWorkspace() already removes stale
                // preview directories once the new staging is ready, so this
                // is normally a no-op; it is the ViewModel-level guarantee
                // that the old directory is gone after the new root is
                // published (never before — the WebView may still be serving
                // from it while staging runs). Only a directory with the
                // preview prefix is ever deleted here.
                existing
                    ?.takeIf { it != destination && it.name.startsWith(WorkspaceRepository.PREVIEW_DIR_PREFIX) && it.exists() }
                    ?.let { previous ->
                        if (!runCatching { previous.deleteRecursively() }.getOrDefault(false)) {
                            Log.w(TAG, "Preview staging: previous directory could not be removed; the expiry sweep will retry.")
                        }
                    }
            } catch (error: CancellationException) {
                update { copy(isPreparingPreviewAssets = false, previewAssetMessage = "Preparação dos recursos cancelada.") }
                throw error
            } catch (error: Exception) {
                update { copy(isPreparingPreviewAssets = false, previewAssetMessage = "Recursos locais indisponíveis.") }
            } finally { previewAssetsJob = null }
        }
    }

    fun clearFeedback() {
        update { copy(errorMessage = null, errorDetail = null, noticeMessage = null) }
    }

    fun explorerItems(): List<ExplorerTreeItem> {
        val state = _uiState.value
        val rootId = state.workspace?.rootDocumentId ?: return emptyList()
        val result = mutableListOf<ExplorerTreeItem>()
        val visitedDirectories = mutableSetOf<String>()
        fun append(parentId: String, depth: Int) {
            if (depth > MAX_EXPLORER_DEPTH || !visitedDirectories.add(parentId)) return
            state.directoryEntries[parentId].orEmpty().forEach { entry ->
                val expanded = entry.documentId in state.expandedDirectories
                result += ExplorerTreeItem(
                    entry = entry,
                    depth = depth,
                    expanded = expanded,
                    selected = entry.documentId == state.openFile?.documentId ||
                        (entry.isDirectory && state.selectedDirectoryId == entry.documentId)
                )
                if (entry.isDirectory && expanded) append(entry.documentId, depth + 1)
            }
        }
        append(rootId, 0)
        return result
    }

    private fun requestOpenFile(entry: WorkspaceEntry, relativePathHint: String? = null) {
        val requestGeneration = ++fileOpenGeneration
        update { copy(isLoading = true, loadingFileDocumentId = entry.documentId, errorMessage = null) }
        viewModelScope.launch { openFileNow(entry, requestGeneration, relativePathHint) }
    }

    private suspend fun openFileNow(entry: WorkspaceEntry, requestGeneration: Long, relativePathHint: String? = null) {
        update { copy(isLoading = true, loadingFileDocumentId = entry.documentId, errorMessage = null) }
        try {
            val rawFile = repository.readTextFile(entry.documentId)
            // A slow provider read must never replace a file selected more recently.
            if (fileOpenGeneration != requestGeneration) return
            val file = rawFile.copy(relativePath = relativePathHint ?: relativePathFromCachedTree(entry))
            tabMimeTypes[file.documentId] = file.mimeType
            tabRelativePaths[file.documentId] = file.relativePath
            documentTabs.open(
                OpenDocument(
                    documentId = file.documentId,
                    name = file.name,
                    content = file.content,
                    savedContent = file.savedContent,
                    contentSha256 = file.contentSha256,
                    canWrite = file.canWrite,
                    lastModifiedMillis = file.lastModifiedMillis ?: 0L,
                    sizeBytes = file.sizeBytes ?: 0L
                )
            )
            resetHistoryFor(file.content)
            update {
                copy(
                    isLoading = false,
                    loadingFileDocumentId = null,
                    showUnsavedDialog = false,
                    pendingOpenFile = null,
                    noticeMessage = "${file.name} aberto."
                )
            }
            syncTabsToState()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (fileOpenGeneration == requestGeneration) {
                update { copy(isLoading = false, loadingFileDocumentId = null) }
                handleError(error, "Não foi possível abrir ${entry.name}.")
            }
        }
    }

    private suspend fun loadDirectory(directoryId: String) {
        update { copy(loadingDirectories = loadingDirectories + directoryId) }
        try {
            val entries = repository.listChildren(directoryId)
            update {
                copy(
                    directoryEntries = directoryEntries + (directoryId to entries),
                    loadingDirectories = loadingDirectories - directoryId
                )
            }
        } catch (error: Exception) {
            update { copy(loadingDirectories = loadingDirectories - directoryId) }
            handleError(error, "Não foi possível carregar esta pasta.")
        }
    }

    private fun relativePathFromCachedTree(entry: WorkspaceEntry): String? {
        val state = _uiState.value
        val rootId = state.workspace?.rootDocumentId ?: return null
        val allEntries = state.directoryEntries.values.flatten().associateBy { it.documentId }
        val names = mutableListOf(entry.name)
        var currentId = entry.documentId
        var depth = 0
        while (currentId != rootId && depth++ < MAX_EXPLORER_DEPTH) {
            val parentId = state.directoryEntries.entries.firstOrNull { (_, entries) ->
                entries.any { it.documentId == currentId }
            }?.key ?: return null
            if (parentId == rootId) break
            val parent = allEntries[parentId] ?: return null
            names += parent.name
            currentId = parentId
        }
        return names.asReversed().joinToString("/")
    }

    private fun findParentId(documentId: String): String? {
        val state = _uiState.value
        state.directoryEntries.forEach { (parentId, entries) ->
            if (entries.any { it.documentId == documentId }) return parentId
        }
        return null
    }

    private fun isCachedDescendant(directoryId: String, targetDocumentId: String): Boolean {
        val state = _uiState.value
        val visited = mutableSetOf<String>()
        fun contains(parentId: String): Boolean {
            if (!visited.add(parentId)) return false
            state.directoryEntries[parentId].orEmpty().forEach { child ->
                if (child.documentId == targetDocumentId) return true
                if (child.isDirectory && contains(child.documentId)) return true
            }
            return false
        }
        return contains(directoryId)
    }

    private fun cancelSearch() {
        searchGeneration += 1
        searchJob?.cancel()
        searchJob = null
    }

    /**
     * Generic error mapping (0.9.9, L-12): the UI shows only the generic
     * [fallback] message. The technical detail — redacted, capped, and with
     * absolute paths stripped — goes to [NexcodeUiState.errorDetail], shown
     * only behind an expandable "detalhes". Raw exception messages (which
     * can carry absolute paths and, in the worst case, echoed secrets) never
     * reach the screen inline.
     */
    private fun handleError(error: Throwable, fallback: String) {
        if (error is CancellationException) throw error
        update { copy(errorMessage = fallback, errorDetail = errorDetailFor(error)) }
    }

    /** Same generic mapping as [handleError], for call sites that set the message directly. */
    private fun reportError(fallback: String, error: Throwable?) {
        if (error is CancellationException) throw error
        update { copy(errorMessage = fallback, errorDetail = errorDetailFor(error)) }
    }

    private inline fun update(transform: NexcodeUiState.() -> NexcodeUiState) {
        _uiState.value = _uiState.value.transform()
    }

    companion object {
        private const val TAG = "NexcodeViewModel"
        // 1.0.0: MAX_AI_CONTEXT_CHARS, MAX_AI_CONTEXT_TABS,
        // MAX_AGENT_CONTEXT_CHARS and MAX_AGENT_PROPOSED_FILES used to live
        // here; they are Control Center preferences now (defaults in
        // AiControlCenterSettings, same values). Only the caps the spec does
        // not make configurable stay as constants.
        private const val MAX_AGENT_REPOMAP_CHARS = 4_000
        private const val AGENT_CHECKPOINT_LABEL = "Antes da primeira aplicação do agente"
        private const val MAX_AGENT_FILE_BYTES = 48 * 1024
        private const val MAX_AGENT_WORKSPACE_BYTES = 512L * 1024L
        private const val MAX_AGENT_WORKSPACE_FILES = 100
        private const val MAX_AGENT_WORKSPACE_ENTRIES = 1_200
        private const val MAX_AGENT_ENTRIES_PER_DIRECTORY = 250
        private const val MAX_AGENT_WORKSPACE_DEPTH = 24
        private const val MAX_EXPLORER_DEPTH = 48
        private const val MAX_GRAPH_FILES = 100
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(NexcodeViewModel::class.java)) {
                return NexcodeViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
