package com.x4r.nexcode.ui

import com.x4r.nexcode.BuildConfig

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.x4r.nexcode.core.editor.DiagnosticSeverity
import com.x4r.nexcode.core.editor.EditorDiagnostics
import com.x4r.nexcode.core.editor.FindReplace
import com.x4r.nexcode.core.palette.CommandPalette
import com.x4r.nexcode.core.palette.PaletteCommand
import com.x4r.nexcode.core.storage.OpenWorkspaceFile
import com.x4r.nexcode.core.text.lineStartOffset
import com.x4r.nexcode.feature.apkinspector.ApkInspectionResult
import com.x4r.nexcode.feature.apkinspector.ApkInspector
import com.x4r.nexcode.feature.apkinspector.ApkInspectorScreen
import com.x4r.nexcode.feature.editor.CodeEditor
import com.x4r.nexcode.feature.editor.HtmlLivePreview
import com.x4r.nexcode.feature.explorer.ProjectExplorer
import com.x4r.nexcode.feature.search.ProjectSearchScreen
import com.x4r.nexcode.feature.settings.SettingsScreen
import com.x4r.nexcode.ui.components.AssistantPanel
import com.x4r.nexcode.ui.components.CodeGraphScreen
import com.x4r.nexcode.ui.components.CommandPaletteDialog
import com.x4r.nexcode.ui.components.FeedbackBanner
import com.x4r.nexcode.ui.components.FeedbackSeverity
import com.x4r.nexcode.ui.components.StudioTopBar
import com.x4r.nexcode.ui.components.TerminalPanel
import com.x4r.nexcode.ui.components.TuxWatermark
import com.x4r.nexcode.ui.icons.NexcodeIcon
import com.x4r.nexcode.ui.icons.NexcodeIconKind
import com.x4r.nexcode.ui.layout.StudioLayoutPolicy
import com.x4r.nexcode.ui.screens.AiControlCenterScreen
import com.x4r.nexcode.ui.screens.McpScreen
import com.x4r.nexcode.ui.state.BottomPanelTab
import com.x4r.nexcode.ui.state.EditorTab
import com.x4r.nexcode.ui.state.NexcodeUiState
import com.x4r.nexcode.ui.state.NexcodeViewModel
import com.x4r.nexcode.ui.state.PendingFileDecision
import com.x4r.nexcode.ui.theme.NexcodePalette
import com.x4r.nexcode.core.tools.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Destination { WORKSPACE, SEARCH, GRAPH, APK_INSPECTOR, SETTINGS, AI_CONTROL_CENTER, MCP }

private const val MAX_HIGHLIGHT_CHARS = 200_000

/**
 * NEXCODE Studio — redesigned shell (REDESIGN.md; design-direction-1.0.0.md §5/§7).
 *
 * - One top bar (project + workspace state + Build), mode tabs
 *   Código/Chat/Preview instead of the 58/42 editor/chat split.
 * - Explorer is a persistent panel on wide screens (≥840dp) and a drawer on
 *   narrow ones. Terminal/Output/Problems live in a collapsible bottom
 *   panel. Only real destinations exist: Workspace, Buscar, Mapa do
 *   projeto, Inspecionar APK, AI Control Center, NEXCODEX / MCP,
 *   Configurações.
 * - 1.0.0 three-pane layout (sketch 02): at ≥840dp the shell shows
 *   Workspace | Codex | Agent side by side — the Agent (NEXCODEX) is a
 *   persistent panel on the right with BUILD APP and MODELOS inside it,
 *   and the centre shows only the CÓDIGO / PREVIEW modes. Below 840dp the
 *   narrow behaviour applies: drawer + CÓDIGO/CHAT/PREVIEW modes, the
 *   Agent being the CHAT mode. The ☰ menu button is always visible: in the
 *   narrow layout it opens the drawer (explorer + destinations), in the
 *   wide layout it opens an overlay menu with the destinations only.
 */
@Composable
fun NexcodeApp(viewModel: NexcodeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var activeDestination by remember { mutableStateOf(Destination.WORKSPACE) }
    var showExitUnsavedDialog by remember { mutableStateOf(false) }
    var showPalette by remember { mutableStateOf(false) }
    var showAgentDialog by remember { mutableStateOf(false) }
    var showBuildConfirm by remember { mutableStateOf(false) }
    var agentGoal by remember { mutableStateOf("") }
    var apkResult by remember { mutableStateOf<ApkInspectionResult?>(null) }
    var apkError by remember { mutableStateOf<String?>(null) }
    var isInspectingApk by remember { mutableStateOf(false) }
    BackHandler(
        enabled = drawerState.isOpen || showPalette || showBuildConfirm || showAgentDialog ||
            showExitUnsavedDialog || activeDestination != Destination.WORKSPACE ||
            (state.isDirty && !state.showUnsavedDialog && state.pendingCloseTabId == null)
    ) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            showPalette -> showPalette = false
            showBuildConfirm -> showBuildConfirm = false
            showAgentDialog -> showAgentDialog = false
            showExitUnsavedDialog -> showExitUnsavedDialog = false
            activeDestination != Destination.WORKSPACE -> activeDestination = Destination.WORKSPACE
            state.isDirty -> showExitUnsavedDialog = true
        }
    }
    val folderPicker = rememberLauncherForActivityResult(OpenWorkspaceTree()) { selection ->
        if (selection != null) viewModel.openWorkspace(selection.treeUri, selection.grantFlags)
    }
    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            isInspectingApk = true
            apkError = null
            scope.launch {
                try {
                    apkResult = withContext(Dispatchers.IO) { ApkInspector.inspect(context, uri) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    apkError = "Falha ao analisar o APK."
                } finally {
                    isInspectingApk = false
                }
            }
        }
    }
    val openFolder = { folderPicker.launch(null) }
    val goTo: (Destination) -> Unit = { dest ->
        activeDestination = dest
        scope.launch { drawerState.close() }
    }
    val openApkInspector = { goTo(Destination.APK_INSPECTOR) }
    val chooseApk = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }
    val requestBuildOrCancel = {
        if (state.isBuilding) viewModel.cancelBuild() else showBuildConfirm = true
    }
    // Offline state for the Agent panel, from real probe data only: the
    // active provider's last test failed. Absence of a probe means "never
    // tested" — never shown as unreachable, never a generic error.
    val activeTestStatus = state.activeProviderId?.let { state.providerTestStatuses[it] }
    val providerUnreachable = activeTestStatus != null && !activeTestStatus.ok
    val providerUnreachableDetail = activeTestStatus
        ?.takeIf { !it.ok }
        ?.let { listOfNotNull(it.cause?.label, it.detail).joinToString(" · ").takeIf { text -> text.isNotBlank() } }
    // The Agent (NEXCODEX) panel content, shared by the three-pane layout
    // (persistent right panel) and the narrow layout (CHAT mode). "Conectar
    // provedor" goes to the AI Control Center, not to Settings.
    val agentContent: @Composable (Modifier) -> Unit = { mod ->
        val agentOpenText = state.openFile?.content.orEmpty()
        AssistantPanel(
            messages = state.chatMessages,
            hasProvider = viewModel.activeProvider != null,
            providerName = viewModel.activeProvider?.displayName,
            providerModel = viewModel.activeProvider?.model,
            contextFileName = state.openFile?.name,
            contextLineCount = agentOpenText.count { it == '\n' } + if (agentOpenText.isEmpty()) 0 else 1,
            isStreaming = state.isStreaming,
            isAgentRunning = state.isAgentRunning,
            isAgentApplying = state.isAgentApplying,
            agentPlan = state.agentPlan,
            proposedDiffs = state.proposedDiffs,
            onConnectProvider = { goTo(Destination.AI_CONTROL_CENTER) },
            onQuickPrompt = viewModel::sendChatPrompt,
            onCancelStream = viewModel::cancelChatStream,
            onApproveStep = viewModel::approveAgentStep,
            onSkipStep = viewModel::skipAgentStep,
            onCancelPlan = viewModel::cancelAgentRun,
            onApplyDiff = viewModel::applyProposedDiff,
            onDiscardDiff = viewModel::discardProposedDiff,
            onRewindCheckpoint = viewModel::rewindCheckpoint,
            onStartAgent = { showAgentDialog = true },
            onBuildApp = requestBuildOrCancel,
            onOpenModelSettings = { goTo(Destination.AI_CONTROL_CENTER) },
            buildEnabled = state.workspace != null || state.isBuilding,
            buildRunning = state.isBuilding,
            providerUnreachable = providerUnreachable,
            providerUnreachableDetail = providerUnreachableDetail,
            onRetryProvider = viewModel::testProvider,
            modifier = mod
        )
    }

    // Android 15+ enforces edge-to-edge for modern targets. Keep the entire IDE
    // inside the safe drawing area; Scaffold receives zero insets to avoid double padding.
    BoxWithConstraints(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = StudioLayoutPolicy.usePersistentExplorer(maxWidth.value.toInt())
        // Captured here (BoxWithConstraints scope): the Scaffold content
        // lambda below has no BoxWithConstraints receiver, so maxWidth is
        // not in scope there (1.0.0 compile fix).
        val shellWidthDp = maxWidth.value.toInt()
        val explorerContent: @Composable (Modifier) -> Unit = { mod ->
            ProjectExplorer(
                workspaceName = state.workspace?.displayName,
                items = viewModel.explorerItems(),
                selectedDirectoryName = state.selectedDirectoryName,
                canCreateChildren = state.selectedDirectoryCanCreateChildren,
                isLoading = state.isLoading,
                loadingDirectories = state.loadingDirectories,
                errorMessage = state.errorMessage,
                noticeMessage = state.noticeMessage,
                onOpenWorkspace = openFolder,
                onRefresh = viewModel::refreshWorkspace,
                onSelectRootDirectory = viewModel::selectRootDirectory,
                onCreateFile = viewModel::createFile,
                onCreateFolder = viewModel::createFolder,
                onToggleDirectory = viewModel::toggleDirectory,
                onOpenFile = { entry ->
                    viewModel.openFile(entry)
                    if (entry.isEditableText) {
                        activeDestination = Destination.WORKSPACE
                        scope.launch { drawerState.close() }
                    }
                },
                onRename = viewModel::renameEntry,
                onDelete = viewModel::deleteEntry,
                onClearFeedback = viewModel::clearFeedback,
                onOpenSettings = { goTo(Destination.SETTINGS) },
                modifier = mod
            )
        }

        val drawerContent: @Composable () -> Unit = {
            ModalDrawerSheet(
                drawerContainerColor = NexcodePalette.Surface,
                drawerContentColor = NexcodePalette.TextPrimary,
                drawerShape = RoundedCornerShape(0.dp)
            ) {
                DrawerHeader(workspaceName = state.workspace?.displayName)
                HorizontalDivider(color = NexcodePalette.Divider)
                // Narrow: the drawer carries the explorer (the Workspace panel
                // lives here). Wide: the explorer is persistent, so the drawer
                // is only the destinations menu (design-direction §7.2).
                if (!wide) {
                    Row(modifier = Modifier.weight(1f)) {
                        explorerContent(Modifier.weight(1f))
                    }
                    HorizontalDivider(color = NexcodePalette.Divider)
                }
                DrawerNavItem("Workspace", NexcodeIconKind.FOLDER, activeDestination == Destination.WORKSPACE) { goTo(Destination.WORKSPACE) }
                DrawerNavItem("Buscar no projeto", NexcodeIconKind.SEARCH, activeDestination == Destination.SEARCH) { goTo(Destination.SEARCH) }
                DrawerNavItem("Mapa do projeto", NexcodeIconKind.GRAPH, activeDestination == Destination.GRAPH) { goTo(Destination.GRAPH) }
                DrawerNavItem("Inspecionar APK", NexcodeIconKind.SHIELD, activeDestination == Destination.APK_INSPECTOR) { goTo(Destination.APK_INSPECTOR) }
                DrawerNavItem("AI Control Center", NexcodeIconKind.CONTROL_CENTER, activeDestination == Destination.AI_CONTROL_CENTER) { goTo(Destination.AI_CONTROL_CENTER) }
                DrawerNavItem("NEXCODEX / MCP", NexcodeIconKind.MCP, activeDestination == Destination.MCP) { goTo(Destination.MCP) }
                DrawerNavItem("Configurações", NexcodeIconKind.SETTINGS, activeDestination == Destination.SETTINGS) { goTo(Destination.SETTINGS) }
                Text(
                    "NEXCODE STUDIO  •  ${BuildConfig.VERSION_NAME}",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp)
                )
            }
        }

        val scaffoldContent: @Composable () -> Unit = {
            Scaffold(
                containerColor = NexcodePalette.Background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    StudioTopBar(
                        projectName = state.workspace?.displayName ?: "NEXCODE STUDIO",
                        hasWorkspace = state.workspace != null,
                        buildEnabled = state.workspace != null || state.isBuilding,
                        buildRunning = state.isBuilding,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        // Sketch 02: the menu button is always visible — in
                        // the wide layout it opens the destinations menu.
                        showMenuButton = true,
                        onBuildClick = requestBuildOrCancel,
                        onCommandPaletteClick = { showPalette = true },
                        onOpenSearch = { goTo(Destination.SEARCH) },
                        onOpenGraph = { goTo(Destination.GRAPH) },
                        onOpenSettings = { goTo(Destination.SETTINGS) },
                        onOpenApkInspector = openApkInspector,
                        onOpenAiControlCenter = { goTo(Destination.AI_CONTROL_CENTER) },
                        onOpenMcp = { goTo(Destination.MCP) }
                    )
                },
                bottomBar = {
                    // Narrow only: in the wide layout the composer lives
                    // inside the persistent Agent panel.
                    if (!wide && activeDestination == Destination.WORKSPACE && state.editorTab == EditorTab.CHAT) {
                        PromptComposer(
                            onSend = viewModel::sendChatPrompt,
                            enabled = viewModel.activeProvider != null,
                            onConnectProvider = { goTo(Destination.AI_CONTROL_CENTER) }
                        )
                    }
                }
            ) { innerPadding ->
                val contentModifier = Modifier.fillMaxSize().padding(innerPadding)
                when (activeDestination) {
                    Destination.WORKSPACE -> {
                        if (wide) {
                            // Three-pane PC layout (sketch 02): Workspace |
                            // Codex | Agent. The Agent column only exists
                            // with a workspace open; without one the welcome
                            // takes the full centre.
                            Row(modifier = contentModifier) {
                                explorerContent(Modifier.width(280.dp).fillMaxSize())
                                androidx.compose.foundation.layout.Box(
                                    modifier = Modifier.width(1.dp).fillMaxSize().background(NexcodePalette.Divider)
                                )
                                WorkspaceScreen(
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenFolder = openFolder,
                                    onOpenSettings = { goTo(Destination.SETTINGS) },
                                    threePane = true,
                                    agentContent = agentContent,
                                    modifier = Modifier.weight(1f)
                                )
                                if (state.workspace != null) {
                                    androidx.compose.foundation.layout.Box(
                                        modifier = Modifier.width(1.dp).fillMaxSize().background(NexcodePalette.Divider)
                                    )
                                    Column(
                                        modifier = Modifier
                                            .width(StudioLayoutPolicy.agentPanelWidthDp(shellWidthDp).dp)
                                            .fillMaxSize()
                                            .background(NexcodePalette.Background)
                                    ) {
                                        agentContent(Modifier.weight(1f))
                                        HorizontalDivider(color = NexcodePalette.Divider)
                                        PromptComposer(
                                            onSend = viewModel::sendChatPrompt,
                                            enabled = viewModel.activeProvider != null,
                                            onConnectProvider = { goTo(Destination.AI_CONTROL_CENTER) }
                                        )
                                    }
                                }
                            }
                        } else {
                            WorkspaceScreen(
                                state = state,
                                viewModel = viewModel,
                                onOpenFolder = openFolder,
                                onOpenSettings = { goTo(Destination.SETTINGS) },
                                threePane = false,
                                agentContent = agentContent,
                                modifier = contentModifier
                            )
                        }
                    }
                    Destination.SEARCH -> ProjectSearchScreen(
                        workspaceName = state.workspace?.displayName,
                        report = state.searchReport,
                        isSearching = state.isSearching,
                        searchError = state.searchError,
                        searchQuery = state.searchQuery,
                        matchCase = state.searchMatchCase,
                        onQueryChange = viewModel::updateSearchQuery,
                        onSearch = viewModel::searchProject,
                        onOpenMatch = { match ->
                            viewModel.openSearchMatch(match)
                            activeDestination = Destination.WORKSPACE
                        },
                        modifier = contentModifier
                    )
                    Destination.APK_INSPECTOR -> ApkInspectorScreen(
                        result = apkResult,
                        isInspecting = isInspectingApk,
                        errorMessage = apkError,
                        onChooseApk = chooseApk,
                        modifier = contentModifier
                    )
                    Destination.GRAPH -> CodeGraphScreen(
                        status = state.codeGraphStatus ?: "Mapa ainda não gerado.",
                        repoMapText = state.codeGraphRepoMap,
                        usages = state.codeGraphUsages,
                        onBuildGraph = viewModel::buildCodeGraph,
                        onFindUsages = viewModel::findUsages,
                        onClearUsages = viewModel::clearUsages,
                        onOpenUsage = { occurrence ->
                            viewModel.openGraphUsage(occurrence)
                            activeDestination = Destination.WORKSPACE
                        },
                        modifier = contentModifier
                    )
                    Destination.AI_CONTROL_CENTER -> AiControlCenterScreen(
                        viewModel = viewModel,
                        onBack = { goTo(Destination.SETTINGS) },
                        modifier = contentModifier
                    )
                    Destination.MCP -> McpScreen(
                        // The workspace is SAF-based (no java.io.File root);
                        // the embedded server runs without a workspace root.
                        workspaceRoot = null,
                        onBack = { goTo(Destination.WORKSPACE) },
                        modifier = contentModifier
                    )
                    Destination.SETTINGS -> SettingsScreen(
                        workspace = state.workspace,
                        isDirty = state.isDirty,
                        errorMessage = state.errorMessage,
                        // 0.9.9, L-12/L-13/L-14 (integração): the redacted technical
                        // detail, the forget-all-keys action and the output
                        // redaction toggle live in Settings; they were added with
                        // defaults and only wired here.
                        errorDetail = state.errorDetail,
                        onForgetAllKeys = viewModel::forgetAllProviderKeys,
                        outputRedactionEnabled = state.outputRedactionEnabled,
                        onToggleOutputRedaction = viewModel::setOutputRedactionEnabled,
                        noticeMessage = state.noticeMessage,
                        shizukuState = state.shizukuState,
                        onRefreshShizuku = viewModel::refreshShizuku,
                        onRequestShizukuPermission = viewModel::requestShizukuPermission,
                        onBindShizuku = viewModel::bindShizuku,
                        onTestShizukuUid = viewModel::testShizukuUid,
                        linuxStatus = state.linuxStatus,
                        linuxDistroStatuses = state.linuxDistroStatuses,
                        installingLinuxDistro = state.installingLinuxDistro,
                        onRefreshLinux = viewModel::refreshLinuxStatus,
                        onInstallLinux = viewModel::installLinuxPackages,
                        onOpenLinuxTerminal = viewModel::openLinuxTerminalSession,
                        onCancelLinuxInstall = viewModel::cancelLinuxInstall,
                        onInstallLinuxDistro = viewModel::installPocketLinuxDistribution,
                        onOpenLinuxDistro = { distributionId -> viewModel.openLinuxTerminalSession(distributionId) },
                        androidSdkStatus = state.androidSdkStatus,
                        isInstallingAndroidSdk = state.isInstallingAndroidSdk,
                        androidSdkDownloadedBytes = state.androidSdkDownloadedBytes,
                        androidSdkTotalBytes = state.androidSdkTotalBytes,
                        onRefreshAndroidSdk = viewModel::refreshAndroidSdkStatus,
                        onInstallAndroidSdk = viewModel::installAndroidSdkPlatform,
                        onCancelAndroidSdkInstall = viewModel::cancelAndroidSdkInstall,
                        onOpenFolder = openFolder,
                        onForgetWorkspace = viewModel::forgetWorkspace,
                        onClearFeedback = viewModel::clearFeedback,
                        onOpenAiControlCenter = { goTo(Destination.AI_CONTROL_CENTER) },
                        modifier = contentModifier
                    )
                }
            }
        }

        // The drawer is always mounted: in the narrow layout it carries the
        // explorer + destinations; in the wide layout only the destinations
        // (the explorer is persistent), opened by the always-visible ☰.
        ModalNavigationDrawer(drawerState = drawerState, drawerContent = drawerContent) {
            scaffoldContent()
        }
    }

    if (showPalette) {
        CommandPaletteDialog(
            entries = paletteEntries(state, viewModel),
            onSelect = { entry ->
                showPalette = false
                when (entry.id) {
                    "save" -> viewModel.saveCurrentFile()
                    "undo" -> viewModel.undoEdit()
                    "redo" -> viewModel.redoEdit()
                    "find", "goto-line" -> { viewModel.setEditorTab(EditorTab.CODE); activeDestination = Destination.WORKSPACE }
                    "search-project" -> activeDestination = Destination.SEARCH
                    "codegraph" -> activeDestination = Destination.GRAPH
                    "settings" -> activeDestination = Destination.SETTINGS
                    "ai-control-center", "switch-model", "connect-provider" -> activeDestination = Destination.AI_CONTROL_CENTER
                    "mcp" -> activeDestination = Destination.MCP
                    "new-terminal" -> viewModel.openTerminalSession()
                    "toggle-terminal" -> viewModel.toggleBottomPanel()
                    "new-chat" -> { viewModel.newChatSession(); viewModel.setEditorTab(EditorTab.CHAT); activeDestination = Destination.WORKSPACE }
                    "refresh" -> viewModel.refreshWorkspace()
                    "explain" -> { viewModel.setEditorTab(EditorTab.CHAT); activeDestination = Destination.WORKSPACE; viewModel.sendChatPrompt("Explique o arquivo aberto: o que ele faz, em tópicos curtos.") }
                    "review" -> { viewModel.setEditorTab(EditorTab.CHAT); activeDestination = Destination.WORKSPACE; viewModel.sendChatPrompt("Revise o arquivo aberto: aponte bugs, riscos e melhorias concretas, com linhas.") }
                    "agent-plan" -> showAgentDialog = true
                    "open-workspace" -> openFolder()
                    "open-apk-inspector" -> openApkInspector()
                    "build-project" -> showBuildConfirm = true
                    else -> {
                        val fileId = entry.id.removePrefix("file:")
                        viewModel.activateTab(fileId)
                        activeDestination = Destination.WORKSPACE
                    }
                }
            },
            onDismiss = { showPalette = false }
        )
    }

    if (showBuildConfirm) {
        AlertDialog(
            onDismissRequest = { showBuildConfirm = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Executar Gradle neste projeto?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "O Build copia o workspace para uma área privada e executa o Gradle Wrapper do projeto. Scripts e plugins Gradle podem executar código com as permissões do aplicativo NEXCODE; execute apenas projetos em que você confia. O workspace original não será alterado pelo staging.",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBuildConfirm = false
                    viewModel.requestBuild()
                }) { Text("Executar Build", color = NexcodePalette.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showBuildConfirm = false }) { Text("Cancelar") }
            }
        )
    }

    if (showAgentDialog) {
        AlertDialog(
            onDismissRequest = { showAgentDialog = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Iniciar agente", color = NexcodePalette.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "O agente pode consultar arquivos do workspace e propor alterações. Provedores compatíveis podem executar ferramentas; toda gravação, renomeação ou exclusão exige sua aprovação. Os demais provedores continuam usando propostas de diff revisáveis.",
                        color = NexcodePalette.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    BasicTextField(
                        value = agentGoal,
                        onValueChange = { agentGoal = it },
                        singleLine = false,
                        textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 12.sp, lineHeight = 18.sp),
                        cursorBrush = SolidColor(NexcodePalette.Accent),
                        modifier = Modifier.fillMaxWidth().background(NexcodePalette.Background).padding(12.dp),
                        decorationBox = { inner ->
                            Box {
                                if (agentGoal.isEmpty()) Text("Objetivo do agente…", color = NexcodePalette.TextSecondary, fontSize = 12.sp)
                                inner()
                            }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = agentGoal.isNotBlank(),
                    onClick = {
                        showAgentDialog = false
                        viewModel.setEditorTab(EditorTab.CHAT)
                        viewModel.startAgentRun(agentGoal.trim())
                        agentGoal = ""
                    }
                ) { Text("Iniciar", color = NexcodePalette.Accent) }
            },
            dismissButton = { TextButton(onClick = { showAgentDialog = false }) { Text("Cancelar") } }
        )
    }

    state.pendingAgentApproval?.let { approval ->
        AlertDialog(
            onDismissRequest = { viewModel.resolveAgentToolApproval(false) },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = {
                Text(
                    if (approval.isDestructive) "Aprovar alteração no workspace?" else "Aprovação do agente",
                    color = NexcodePalette.TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Ferramenta: ${approval.toolName}",
                        color = NexcodePalette.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "O agente solicitou esta operação. Confira os argumentos antes de autorizar.",
                        color = NexcodePalette.TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    val safeArgumentsPreview = SecretRedactor.redact(approval.argumentsJson)
                    Text(
                        safeArgumentsPreview.take(1400),
                        color = NexcodePalette.TextPrimary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    if (safeArgumentsPreview.length > 1400) {
                        Text(
                            "Prévia limitada a 1.400 caracteres. A operação completa ainda exige sua aprovação explícita.",
                            color = NexcodePalette.Warning,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                    if (approval.isDestructive) {
                        Text(
                            "Esta ação pode modificar ou excluir conteúdo do workspace. Só será executada depois da sua aprovação.",
                            color = NexcodePalette.Warning,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.resolveAgentToolApproval(true) }) {
                    Text("Aprovar e executar", color = NexcodePalette.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveAgentToolApproval(false) }) {
                    Text("Recusar", color = NexcodePalette.Error)
                }
            }
        )
    }

    if (state.showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.resolvePendingFile(PendingFileDecision.CANCEL) },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Alterações não salvas", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "O arquivo atual foi alterado. Salve antes de abrir outro arquivo?",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.resolvePendingFile(PendingFileDecision.SAVE) }) { Text("Salvar") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { viewModel.resolvePendingFile(PendingFileDecision.DISCARD) }) { Text("Descartar") }
                    TextButton(onClick = { viewModel.resolvePendingFile(PendingFileDecision.CANCEL) }) { Text("Cancelar") }
                }
            }
        )
    }

    if (state.pendingCloseTabId != null) {
        AlertDialog(
            onDismissRequest = { viewModel.resolveCloseTab(PendingFileDecision.CANCEL) },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Fechar aba com alterações?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "A aba tem alterações não salvas. Salve antes de fechar ou descarte as alterações.",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.resolveCloseTab(PendingFileDecision.SAVE) }) { Text("Salvar e fechar") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { viewModel.resolveCloseTab(PendingFileDecision.DISCARD) }) { Text("Descartar") }
                    TextButton(onClick = { viewModel.resolveCloseTab(PendingFileDecision.CANCEL) }) { Text("Cancelar") }
                }
            }
        )
    }

    if (showExitUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showExitUnsavedDialog = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Alterações não salvas", color = NexcodePalette.TextPrimary) },
            text = {
                Text("Você tem alterações que ainda não foram gravadas no arquivo. Salve antes de sair ou descarte as alterações.", color = NexcodePalette.TextSecondary)
            },
            confirmButton = {
                TextButton(onClick = {
                    showExitUnsavedDialog = false
                    viewModel.saveCurrentFileThen { (context as? Activity)?.finish() }
                }) { Text("Salvar e sair") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showExitUnsavedDialog = false
                        viewModel.discardCurrentChanges()
                        (context as? Activity)?.finish()
                    }) { Text("Descartar e sair") }
                    TextButton(onClick = { showExitUnsavedDialog = false }) { Text("Continuar editando") }
                }
            }
        )
    }
}

private fun paletteEntries(state: NexcodeUiState, viewModel: NexcodeViewModel): List<PaletteCommand> {
    val actions = CommandPalette.allCommands(
        hasWorkspace = state.workspace != null,
        hasOpenFile = state.openFile != null,
        hasProvider = viewModel.activeProvider != null
    )
    val files = state.tabs.map { tab ->
        PaletteCommand("file:${tab.documentId}", tab.name, "Arquivo aberto", "Arquivo")
    }
    return actions + files
}

@Composable
private fun DrawerHeader(workspaceName: String?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 18.dp, top = 28.dp, bottom = 20.dp)
    ) {
        Text("NEXCODE", color = NexcodePalette.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
        Text("STUDIO / ANDROID IDE", color = NexcodePalette.Accent, fontSize = 10.sp, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(18.dp))
        Text("WORKSPACE", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 1.sp)
        Text(workspaceName ?: "Nenhum projeto aberto", color = NexcodePalette.TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DrawerNavItem(label: String, icon: NexcodeIconKind, selected: Boolean, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label, fontSize = 13.sp) },
        icon = { NexcodeIcon(icon, modifier = Modifier.size(20.dp), tint = if (selected) NexcodePalette.Accent else NexcodePalette.TextSecondary) },
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(0.dp),
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = NexcodePalette.AccentMuted,
            selectedTextColor = NexcodePalette.TextPrimary,
            unselectedTextColor = NexcodePalette.TextSecondary
        ),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 1.dp)
    )
}

@Composable
private fun WorkspaceScreen(
    state: NexcodeUiState,
    viewModel: NexcodeViewModel,
    onOpenFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    // 1.0.0 three-pane layout: when true the centre shows only CÓDIGO /
    // PREVIEW (the Agent is the persistent right panel); the CHAT mode is
    // unreachable and falls back to CODE so no state is lost on rotation.
    threePane: Boolean = false,
    agentContent: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val openText = state.openFile?.content.orEmpty()
    val effectiveTab = if (threePane && state.editorTab == EditorTab.CHAT) EditorTab.CODE else state.editorTab
    val diagnostics = remember(openText) {
        if (openText.length > MAX_HIGHLIGHT_CHARS) emptyList()
        else EditorDiagnostics.analyze(openText)
    }
    var pendingDiagnosticLine by remember { mutableStateOf<Int?>(null) }
    // 0.9.9, L-12 (integração): expands the redacted technical detail under
    // the main error banner, mirroring the SettingsScreen pattern.
    var showMainErrorDetail by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier = modifier) {
        val terminalContentHeight = StudioLayoutPolicy.bottomPanelContentHeightDp(maxHeight.value.toInt()).dp
        Column(modifier = Modifier.fillMaxSize()) {
            if (!state.errorMessage.isNullOrBlank()) {
                FeedbackBanner(state.errorMessage, FeedbackSeverity.ERROR, viewModel::clearFeedback)
                // 0.9.9, L-12: the redacted technical detail lives behind
                // "detalhes", same pattern as SettingsScreen.
                if (!state.errorDetail.isNullOrBlank()) {
                    Text(
                        if (showMainErrorDetail) "OCULTAR DETALHES" else "DETALHES",
                        color = NexcodePalette.Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp,
                        modifier = Modifier.clickable { showMainErrorDetail = !showMainErrorDetail }.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                    if (showMainErrorDetail) {
                        Text(
                            state.errorDetail,
                            color = NexcodePalette.TextSecondary,
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            modifier = Modifier.padding(horizontal = 14.dp).padding(bottom = 6.dp)
                        )
                    }
                }
            } else if (!state.noticeMessage.isNullOrBlank()) {
                FeedbackBanner(state.noticeMessage, FeedbackSeverity.SUCCESS, viewModel::clearFeedback)
            }
            if (state.workspace == null) {
                WelcomePanel(onOpenFolder = onOpenFolder, onOpenSettings = onOpenSettings, modifier = Modifier.weight(1f))
            } else {
                ModeTabs(
                    tab = effectiveTab,
                    onSelect = viewModel::setEditorTab,
                    chatBadge = state.proposedDiffs.count { !it.discarded && !it.applied },
                    threePane = threePane
                )
                HorizontalDivider(color = NexcodePalette.Divider)
                if (effectiveTab == EditorTab.CODE && state.tabs.isNotEmpty()) {
                    FileTabsRow(state = state, viewModel = viewModel)
                    HorizontalDivider(color = NexcodePalette.Divider)
                }
                when (effectiveTab) {
                    EditorTab.CODE -> EditorPanel(
                        state = state,
                        viewModel = viewModel,
                        diagnostics = diagnostics,
                        onShowProblems = {
                            viewModel.setBottomPanelTab(BottomPanelTab.PROBLEMS)
                        },
                        diagnosticLine = pendingDiagnosticLine,
                        onDiagnosticLineConsumed = { pendingDiagnosticLine = null },
                        modifier = Modifier.weight(1f)
                    )
                    EditorTab.CHAT -> agentContent(Modifier.weight(1f))
                    EditorTab.PREVIEW -> {
                        LaunchedEffect(state.workspace?.treeUri) { viewModel.preparePreviewAssets() }
                        PreviewPanel(
                            file = state.openFile,
                            assetRoot = state.previewAssetRoot,
                            assetRevision = state.previewAssetRevision,
                            isPreparingAssets = state.isPreparingPreviewAssets,
                            assetMessage = state.previewAssetMessage,
                            onRefreshAssets = viewModel::refreshPreviewAssets,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                HorizontalDivider(color = NexcodePalette.Divider)
                TerminalPanel(
                    tab = state.bottomPanelTab,
                    expanded = state.bottomPanelExpanded,
                    sessions = state.terminalSessions,
                    activeSessionId = state.activeTerminalId,
                    outputLines = state.outputLines,
                    diagnostics = diagnostics,
                    contentHeight = terminalContentHeight,
                    onSelectTab = viewModel::setBottomPanelTab,
                    onToggleExpanded = viewModel::toggleBottomPanel,
                    onNewSession = viewModel::openTerminalSession,
                    onCloseSession = viewModel::closeTerminalSession,
                    onSelectSession = viewModel::selectTerminalSession,
                    onSendInput = viewModel::sendTerminalInput,
                    onClearOutput = viewModel::clearOutput,
                    onDiagnosticClick = { diagnostic ->
                        viewModel.setEditorTab(EditorTab.CODE)
                        pendingDiagnosticLine = diagnostic.line
                        if (state.bottomPanelExpanded) viewModel.toggleBottomPanel()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ModeTabs(tab: EditorTab, onSelect: (EditorTab) -> Unit, chatBadge: Int, threePane: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(NexcodePalette.Surface).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModeTab("CÓDIGO", NexcodeIconKind.CODE, tab == EditorTab.CODE) { onSelect(EditorTab.CODE) }
        // Three-pane: the Agent is the persistent right panel, so there is
        // no CHAT mode in the centre (design-direction §5.1).
        if (!threePane) {
            ModeTab("CHAT", NexcodeIconKind.CHAT, tab == EditorTab.CHAT, badge = chatBadge) { onSelect(EditorTab.CHAT) }
        }
        ModeTab("PREVIEW", NexcodeIconKind.PREVIEW, tab == EditorTab.PREVIEW) { onSelect(EditorTab.PREVIEW) }
    }
}

@Composable
private fun ModeTab(label: String, icon: NexcodeIconKind, active: Boolean, badge: Int = 0, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(48.dp)
            .clickable(onClick = onClick)
            .background(if (active) NexcodePalette.AccentMuted else NexcodePalette.Surface)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NexcodeIcon(icon, modifier = Modifier.size(18.dp), tint = if (active) NexcodePalette.Accent else NexcodePalette.TextSecondary)
        Text(
            label,
            color = if (active) NexcodePalette.TextPrimary else NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 8.dp)
        )
        if (badge > 0) {
            Text(" $badge", color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FileTabsRow(state: NexcodeUiState, viewModel: NexcodeViewModel) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().background(NexcodePalette.Surface).padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        items(state.tabs, key = { it.documentId }) { tab ->
            Row(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .background(if (tab.documentId == state.activeTabId) NexcodePalette.AccentMuted else NexcodePalette.Background)
                    .clickable { viewModel.activateTab(tab.documentId) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    (if (tab.isDirty) "• " else "") + tab.name,
                    color = if (tab.documentId == state.activeTabId) NexcodePalette.Accent else NexcodePalette.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1
                )
                IconButton(onClick = { viewModel.closeTab(tab.documentId) }, modifier = Modifier.size(48.dp)) {
                    NexcodeIcon(NexcodeIconKind.CLOSE, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun EditorPanel(
    state: NexcodeUiState,
    viewModel: NexcodeViewModel,
    diagnostics: List<com.x4r.nexcode.core.editor.Diagnostic>,
    onShowProblems: () -> Unit,
    diagnosticLine: Int?,
    onDiagnosticLineConsumed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var goToLine by remember { mutableStateOf("") }
    var currentMatch by remember { mutableIntStateOf(0) }
    var requestedSelection by remember { mutableStateOf<TextRange?>(null) }
    var confirmReplaceAll by remember { mutableStateOf(false) }
    val file = state.openFile
    val openText = file?.content.orEmpty()
    val findResult = remember(openText, findQuery) {
        if (findQuery.isEmpty()) null else FindReplace.find(openText, findQuery, matchCase = false)
    }
    val matchCount = findResult?.count ?: 0
    val matchIndex = if (matchCount == 0) 0 else currentMatch.coerceIn(0, matchCount - 1)

    LaunchedEffect(diagnosticLine, openText) {
        val line = diagnosticLine ?: return@LaunchedEffect
        val offset = lineStartOffset(openText, line)
        if (offset != null) requestedSelection = TextRange(offset)
        onDiagnosticLineConsumed()
    }

    fun jumpToMatch(index: Int) {
        val result = findResult ?: return
        if (result.positions.isEmpty()) return
        val clamped = index.coerceIn(0, result.positions.size - 1)
        currentMatch = clamped
        requestedSelection = TextRange(result.positions[clamped], result.positions[clamped] + findQuery.length)
    }

    Column(modifier = modifier.fillMaxWidth().background(NexcodePalette.CodeBackground)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(48.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("EDITOR", color = NexcodePalette.TextPrimary, fontSize = 10.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp, end = 12.dp))
            Text(
                when {
                    state.isLoading -> "CARREGANDO"
                    file == null -> "SEM ARQUIVO"
                    !file.canWrite -> "SOMENTE LEITURA"
                    state.isSaving -> "SALVANDO"
                    state.isDirty -> "MODIFICADO"
                    else -> "SALVO"
                },
                color = if (state.isDirty || state.isSaving || state.isLoading) NexcodePalette.Accent else NexcodePalette.TextSecondary,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp
            )
            if (file != null) {
                IconButton(onClick = viewModel::undoEdit, enabled = state.canUndo, modifier = Modifier.size(48.dp)) {
                    NexcodeIcon(NexcodeIconKind.UNDO, modifier = Modifier.size(20.dp), tint = if (state.canUndo) NexcodePalette.Accent else NexcodePalette.TextSecondary.copy(alpha = 0.45f))
                }
                IconButton(onClick = viewModel::redoEdit, enabled = state.canRedo, modifier = Modifier.size(48.dp)) {
                    NexcodeIcon(NexcodeIconKind.REDO, modifier = Modifier.size(20.dp), tint = if (state.canRedo) NexcodePalette.Accent else NexcodePalette.TextSecondary.copy(alpha = 0.45f))
                }
                IconButton(onClick = { showFind = !showFind }, modifier = Modifier.size(48.dp)) {
                    NexcodeIcon(NexcodeIconKind.SEARCH, modifier = Modifier.size(20.dp), tint = if (showFind) NexcodePalette.Accent else NexcodePalette.TextSecondary)
                }
            }
            if (file?.canWrite == true) {
                IconButton(onClick = viewModel::saveCurrentFile, enabled = state.isDirty && !state.isSaving && !state.isLoading, modifier = Modifier.size(48.dp)) {
                    NexcodeIcon(NexcodeIconKind.SAVE, modifier = Modifier.size(20.dp), tint = if (state.isDirty) NexcodePalette.Accent else NexcodePalette.TextSecondary.copy(alpha = 0.45f))
                }
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.75f))
        if (showFind && file != null) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BasicTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it; currentMatch = 0 },
                        singleLine = true,
                        textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(NexcodePalette.Accent),
                        modifier = Modifier.weight(1f).background(NexcodePalette.Surface).padding(horizontal = 8.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box {
                                if (findQuery.isEmpty()) Text("Buscar…", color = NexcodePalette.TextSecondary, fontSize = 11.sp)
                                inner()
                            }
                        }
                    )
                    Text(
                        if (findQuery.isEmpty()) "" else "${if (matchCount == 0) 0 else matchIndex + 1} de $matchCount",
                        color = NexcodePalette.TextSecondary,
                        fontSize = 10.sp
                    )
                    IconButton(onClick = { jumpToMatch(matchIndex - 1) }, enabled = matchCount > 0, modifier = Modifier.size(48.dp)) {
                        NexcodeIcon(NexcodeIconKind.BACK, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { jumpToMatch(matchIndex + 1) }, enabled = matchCount > 0, modifier = Modifier.size(48.dp)) {
                        NexcodeIcon(NexcodeIconKind.FORWARD, modifier = Modifier.size(18.dp))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BasicTextField(
                        value = replaceText,
                        onValueChange = { replaceText = it },
                        singleLine = true,
                        textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(NexcodePalette.Accent),
                        modifier = Modifier.weight(1f).background(NexcodePalette.Surface).padding(horizontal = 8.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box {
                                if (replaceText.isEmpty()) Text("Substituir por…", color = NexcodePalette.TextSecondary, fontSize = 11.sp)
                                inner()
                            }
                        }
                    )
                    TextButton(onClick = { confirmReplaceAll = true }, enabled = findQuery.isNotEmpty() && matchCount > 0) {
                        Text("SUBSTITUIR TUDO", color = NexcodePalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                    BasicTextField(
                        value = goToLine,
                        onValueChange = { goToLine = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(NexcodePalette.Accent),
                        modifier = Modifier.width(64.dp).background(NexcodePalette.Surface).padding(horizontal = 8.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box {
                                if (goToLine.isEmpty()) Text("Linha", color = NexcodePalette.TextSecondary, fontSize = 11.sp)
                                inner()
                            }
                        }
                    )
                    TextButton(onClick = {
                        val line = goToLine.trim().toIntOrNull()
                        if (line != null && line >= 1) {
                            var offset = 0
                            var current = 1
                            while (current < line && offset < openText.length) {
                                val next = openText.indexOf('\n', offset)
                                if (next < 0) break
                                offset = next + 1
                                current++
                            }
                            requestedSelection = TextRange(offset)
                        }
                    }) {
                        Text("IR", color = NexcodePalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.75f))
        }
        if (file == null) {
            Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nenhum arquivo aberto", color = NexcodePalette.TextPrimary, fontSize = 14.sp)
                Text("Selecione um arquivo de texto no explorador para editar.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp)
                Text("SUPORTADO: Kotlin · Java · XML · JSON · Markdown · Gradle · scripts", color = NexcodePalette.TextSecondary, fontSize = 10.sp, lineHeight = 15.sp)
            }
        } else {
            val errors = diagnostics.count { it.severity == DiagnosticSeverity.ERROR }
            val warnings = diagnostics.count { it.severity == DiagnosticSeverity.WARNING }
            if (errors > 0 || warnings > 0) {
                Text(
                    "Problemas: $errors erros · $warnings avisos — ${diagnostics.firstOrNull()?.let { "linha ${it.line}: ${it.message}" } ?: ""}",
                    color = if (errors > 0) NexcodePalette.TextPrimary else NexcodePalette.TextSecondary,
                    fontSize = 10.sp,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onShowProblems).padding(horizontal = 16.dp, vertical = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.75f))
            }
            // Tux watermark (design-direction §6.6): behind the code, 6%
            // opacity, never animated — the editor keeps CodeBackground and
            // the mark never sits behind any other screen's text.
            Box(modifier = Modifier.fillMaxSize()) {
                TuxWatermark(modifier = Modifier.fillMaxSize())
                CodeEditor(
                    text = file.content,
                    enabled = file.canWrite && !state.isSaving && !state.isLoading && !state.isAgentApplying,
                    onTextChange = viewModel::updateEditorText,
                    fileName = file.name,
                    documentKey = file.documentId,
                    requestedSelection = requestedSelection,
                    onSelectionConsumed = { requestedSelection = null },
                    modifier = Modifier.fillMaxSize().padding(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                )
            }
        }
    }

    if (confirmReplaceAll) {
        AlertDialog(
            onDismissRequest = { confirmReplaceAll = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Substituir todas as ocorrências?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "$matchCount ocorrências de “$findQuery” serão substituídas por “$replaceText”.",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplaceAll = false
                    if (findQuery.isNotEmpty()) {
                        val (replaced, _) = FindReplace.replaceAll(openText, findQuery, replaceText, matchCase = false)
                        viewModel.updateEditorText(replaced)
                    }
                }) { Text("Substituir tudo", color = NexcodePalette.Accent) }
            },
            dismissButton = { TextButton(onClick = { confirmReplaceAll = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun PreviewPanel(
    file: OpenWorkspaceFile?,
    assetRoot: String?,
    assetRevision: Int,
    isPreparingAssets: Boolean,
    assetMessage: String?,
    onRefreshAssets: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (file != null && (file.name.endsWith(".html", ignoreCase = true) || file.name.endsWith(".htm", ignoreCase = true))) {
        HtmlLivePreview(
            html = file.content,
            assetRoot = assetRoot,
            assetRevision = assetRevision,
            relativePath = file.relativePath ?: file.name,
            isPreparingAssets = isPreparingAssets,
            assetMessage = assetMessage,
            onRefreshAssets = onRefreshAssets,
            modifier = modifier.fillMaxSize()
        )
        return
    }

    Column(
        modifier = modifier.fillMaxSize()
            .background(NexcodePalette.Background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        if (file == null) {
            Text("Nenhum arquivo aberto", color = NexcodePalette.TextPrimary, fontSize = 14.sp)
            Text("Abra um arquivo para ver a pré-visualização.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
            return@Column
        }
        Text("PREVIEW — ${file.name}", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(color = NexcodePalette.Divider, modifier = Modifier.padding(vertical = 12.dp))
        if (file.name.endsWith(".md", ignoreCase = true)) {
            file.content.lines().forEach { line ->
                when {
                    line.startsWith("### ") -> Text(line.removePrefix("### "), color = NexcodePalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    line.startsWith("## ") -> Text(line.removePrefix("## "), color = NexcodePalette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                    line.startsWith("# ") -> Text(line.removePrefix("# "), color = NexcodePalette.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                    line.startsWith("- ") || line.startsWith("* ") -> Text(line, color = NexcodePalette.TextPrimary, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.padding(start = 12.dp, top = 2.dp))
                    line.isBlank() -> Spacer(Modifier.height(6.dp))
                    else -> Text(line, color = NexcodePalette.TextPrimary, fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        } else {
            Text(
                "Sem pré-visualização para este tipo de arquivo.",
                color = NexcodePalette.TextPrimary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                "A aba Preview oferece renderização de Markdown e HTML autocontido. Arquivos locais referenciados por caminho ainda não são resolvidos a partir do SAF.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun WelcomePanel(
    onOpenFolder: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Tux watermark behind the welcome too (design-direction §6.6 — the
    // welcome is a brand screen). Recent projects are NOT shown: there is
    // no real data for them, and the direction forbids inventing the list.
    Box(modifier = modifier.fillMaxWidth()) {
        TuxWatermark(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("Um workspace.\nUm ambiente de desenvolvimento completo.", color = NexcodePalette.TextPrimary, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium)
            Text(
                "Abra uma pasta para conectar seus arquivos reais ao editor. O acesso será limitado ao diretório que você escolher.",
                color = NexcodePalette.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 14.dp)
            )
            Button(
                onClick = onOpenFolder,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 24.dp),
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NexcodePalette.Brand,
                    contentColor = NexcodePalette.TextOnBrand
                )
            ) {
                Text(
                    "ABRIR PASTA DO PROJETO",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
            TextButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("CONFIGURAÇÕES", color = NexcodePalette.TextSecondary, fontSize = 11.sp)
            }
            Text(
                "Nenhum arquivo é copiado, a menos que uma ferramenta futura de build precise explicitamente de uma cópia privada.",
                color = NexcodePalette.TextSecondary,
                fontSize = 10.sp,
                lineHeight = 15.sp,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

@Composable
private fun PromptComposer(onSend: (String) -> Unit, enabled: Boolean, onConnectProvider: () -> Unit) {
    var prompt by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NexcodePalette.Background)
            .padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NexcodePalette.SurfaceMuted)
                .padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = prompt,
                onValueChange = { prompt = it },
                enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = 32.dp, max = 76.dp).padding(vertical = 7.dp),
                textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 12.sp, lineHeight = 17.sp),
                cursorBrush = SolidColor(NexcodePalette.Accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send
                ),
                decorationBox = { innerTextField ->
                    Box {
                        if (prompt.isBlank()) {
                            Text(
                                if (enabled) "Pergunte sobre este projeto…" else "Conecte um provedor para usar o chat.",
                                color = NexcodePalette.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        innerTextField()
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val value = prompt.trim()
                    if (value.isNotEmpty()) {
                        onSend(value)
                        prompt = ""
                    }
                },
                enabled = enabled && prompt.isNotBlank(),
                modifier = Modifier.size(48.dp)
            ) {
                NexcodeIcon(
                    NexcodeIconKind.SEND,
                    modifier = Modifier.size(22.dp),
                    tint = if (enabled && prompt.isNotBlank()) NexcodePalette.Accent else NexcodePalette.TextSecondary.copy(alpha = 0.45f)
                )
            }
        }
        if (!enabled) {
            Text(
                "SEM PROVEDOR — CONECTAR",
                color = NexcodePalette.Accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onConnectProvider).padding(start = 6.dp, top = 5.dp)
            )
        }
    }
}
