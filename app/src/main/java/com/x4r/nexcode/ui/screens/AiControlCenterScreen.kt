package com.x4r.nexcode.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.x4r.nexcode.core.ai.AiControlCenterSettings
import com.x4r.nexcode.core.ai.ProviderTestStatus
import com.x4r.nexcode.core.providers.ProviderConfig
import com.x4r.nexcode.core.providers.ProviderKind
import com.x4r.nexcode.ui.components.FeedbackBanner
import com.x4r.nexcode.ui.components.FeedbackSeverity
import com.x4r.nexcode.ui.state.NexcodeUiState
import com.x4r.nexcode.ui.state.NexcodeViewModel
import com.x4r.nexcode.ui.theme.NexcodePalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * AI Control Center (1.0.0, spec `docs/ai-control-center-spec-1.0.0.md`).
 *
 * One place for all advanced AI configuration: providers, active model and
 * context, availability/tests, effort (honest "not supported" marker) and
 * skills/plugins (honest inventory). Rule-mãe of the spec: every control
 * changes real behaviour, or is shown disabled as "Não suportado" with the
 * reason — nothing here pretends to work.
 *
 * Route constant for the navigation wiring (design team, done in 1.0.0):
 * `Destination.AI_CONTROL_CENTER` in `ui/NexcodeApp.kt` renders
 * `AiControlCenterScreen(viewModel = viewModel, onBack = { goTo(Destination.SETTINGS) })`;
 * the AssistantPanel "Conectar provedor" action goes to
 * `goTo(Destination.AI_CONTROL_CENTER)`. The screen also resolves the same
 * Activity-scoped [NexcodeViewModel] itself when no ViewModel is passed
 * (in-place opening from Settings, kept as a fallback).
 */
object AiControlCenterRoute {
    const val ROUTE = "ai-control-center"
}

private enum class AiControlCenterTab(val label: String) {
    PROVIDERS("Provedores"),
    MODEL_CONTEXT("Modelo e contexto"),
    AVAILABILITY("Disponibilidade"),
    EFFORT("Esforço"),
    SKILLS("Skills e plugins")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiControlCenterScreen(
    onBack: () -> Unit,
    viewModel: NexcodeViewModel? = null,
    modifier: Modifier = Modifier
) {
    val resolved = viewModel ?: rememberActivityViewModel()
    if (resolved == null) {
        // Only reachable outside the app Activity (previews / unit tests):
        // the screen needs the Activity-scoped ViewModel to do anything real.
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(NexcodePalette.Background)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("AI CONTROL CENTER", color = NexcodePalette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
            Text(
                "AI Control Center indisponível fora do app.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            ActionText("VOLTAR", onBack)
        }
        return
    }
    val state by resolved.uiState.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(AiControlCenterTab.PROVIDERS) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NexcodePalette.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("AI CONTROL CENTER", color = NexcodePalette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
            Spacer(Modifier.weight(1f))
            ActionText("VOLTAR", onBack)
        }
        HorizontalDivider(color = NexcodePalette.Divider)
        Text(
            "Um só lugar para toda a configuração avançada de IA. Cada controle altera comportamento real ou está marcado como não suportado, com o motivo.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )

        if (!state.errorMessage.isNullOrBlank()) {
            FeedbackBanner(state.errorMessage!!, FeedbackSeverity.ERROR, resolved::clearFeedback)
        } else if (!state.noticeMessage.isNullOrBlank()) {
            FeedbackBanner(state.noticeMessage!!, FeedbackSeverity.SUCCESS, resolved::clearFeedback)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AiControlCenterTab.entries.forEach { entry ->
                val active = entry == tab
                Text(
                    entry.label.uppercase(),
                    color = if (active) NexcodePalette.Accent else NexcodePalette.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    letterSpacing = 0.7.sp,
                    modifier = Modifier
                        .clickable { tab = entry }
                        .heightIn(min = 48.dp)
                        .padding(vertical = 12.dp)
                )
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider)

        when (tab) {
            AiControlCenterTab.PROVIDERS -> ProvidersTab(resolved, state)
            AiControlCenterTab.MODEL_CONTEXT -> ModelContextTab(resolved, state)
            AiControlCenterTab.AVAILABILITY -> AvailabilityTab(resolved, state)
            AiControlCenterTab.EFFORT -> EffortTab()
            AiControlCenterTab.SKILLS -> SkillsTab()
        }

        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = NexcodePalette.Divider)
        Text("AI CONTROL CENTER  •  NEXCODE STUDIO 1.0.0", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 0.7.sp)
    }
}

/**
 * Resolves the Activity-scoped [NexcodeViewModel] — the same instance
 * MainActivity creates with `by viewModels { NexcodeViewModel.Factory(...) }`
 * — without touching the app shell. Used only when the caller does not pass
 * the ViewModel explicitly (in-place opening from Settings).
 */
@Composable
private fun rememberActivityViewModel(): NexcodeViewModel? {
    val context = LocalContext.current
    val activity = context as? ComponentActivity ?: return null
    return remember(activity) {
        ViewModelProvider(
            activity,
            NexcodeViewModel.Factory(activity.application)
        )[NexcodeViewModel::class.java]
    }
}

private fun formatTestTimestamp(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(millis))

/** One-line rendering of a provider's last probe result (spec §6.4). */
@Composable
private fun ProviderTestStatusLine(status: ProviderTestStatus?) {
    Text(
        when {
            status == null -> "Último teste: nunca testado"
            status.ok -> "Último teste: OK · ${status.latencyMs ?: "?"} ms · ${formatTestTimestamp(status.testedAtMillis)}" +
                (status.detail?.let { " · respondeu: $it" } ?: "")
            else -> "Último teste: falhou · ${status.cause?.label ?: "Outro erro"} · ${formatTestTimestamp(status.testedAtMillis)}" +
                (status.detail?.let { " · $it" } ?: "")
        },
        color = when {
            status == null -> NexcodePalette.TextSecondary
            status.ok -> NexcodePalette.Success
            else -> NexcodePalette.Warning
        },
        fontSize = 10.sp,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

// ---- Tab 1 — Provedores (spec §6.2) -------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProvidersTab(viewModel: NexcodeViewModel, state: NexcodeUiState) {
    ProviderSection(
        configs = state.providerConfigs,
        activeId = state.activeProviderId,
        testStatuses = state.providerTestStatuses,
        onSave = viewModel::saveProvider,
        onDelete = viewModel::deleteProvider,
        onSetActive = viewModel::setActiveProvider,
        onTest = viewModel::testProvider,
        onForgetAllKeys = viewModel::forgetAllProviderKeys
    )
}

/**
 * Provider management — moved verbatim from `SettingsScreen` (1.0.0, spec
 * §8.1 fase 1: the section now lives in the AI Control Center; every
 * behaviour is kept). Only addition: the last-test status line per provider
 * (spec §6.2/§6.4), read from the persisted probe results.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderSection(
    configs: List<ProviderConfig>,
    activeId: String?,
    testStatuses: Map<String, ProviderTestStatus> = emptyMap(),
    onSave: (ProviderConfig, String?) -> Unit,
    onDelete: (String) -> Unit,
    onSetActive: (String) -> Unit,
    onTest: () -> Unit,
    onForgetAllKeys: () -> Unit = {}
) {
    var kind by remember { mutableStateOf(ProviderKind.OPENAI_COMPATIBLE) }
    var displayName by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf(ProviderConfig.defaultBaseUrl(ProviderKind.OPENAI_COMPATIBLE)) }
    var model by remember { mutableStateOf(ProviderConfig.defaultModel(ProviderKind.OPENAI_COMPATIBLE)) }
    var apiKey by remember { mutableStateOf("") }
    var kindMenu by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    // 0.9.9, H-01: the keyRef of the config being edited — propagated on save
    // so a blank key keeps the stored key instead of orphaning it.
    var editingKeyRef by remember { mutableStateOf<String?>(null) }
    // 0.9.9, M-02: pending save to an unknown host, awaiting confirmation.
    var pendingUnknownHostSave by remember { mutableStateOf<Pair<ProviderConfig, String?>?>(null) }
    // 0.9.9, L-13: "forget all keys" confirmation.
    var confirmForgetAllKeys by remember { mutableStateOf(false) }

    fun loadIntoForm(config: ProviderConfig) {
        editingId = config.id
        editingKeyRef = config.keyRef
        kind = config.kind
        displayName = config.displayName
        baseUrl = config.baseUrl
        model = config.model
        apiKey = ""
    }

    fun resetForm() {
        editingId = null
        editingKeyRef = null
        apiKey = ""
        displayName = ""
    }

    fun cancelEdit() {
        // Cancelling only drops the editing state; the loaded field values
        // stay visible, as before (resetForm is for after a successful save).
        editingId = null
        editingKeyRef = null
        apiKey = ""
    }

    fun doSave(config: ProviderConfig, key: String?) {
        onSave(config, key)
        resetForm()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("PROVEDORES")
        Text(
            "OpenAI, Anthropic, OpenAI-compatível (Groq é o default) e Ollama local. O modelo é texto livre — não há catálogo: qualquer string é enviada verbatim e só falha na chamada real (HTTP 404/400). A chave vai para o Keystore do Android e nunca aparece em texto claro.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        if (configs.isEmpty()) {
            Text(
                "Nenhum provedor configurado. Sem provedor, o chat e o agente mostram o estado honesto e não enviam nada.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
        } else {
            configs.forEach { config ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "${config.displayName} · ${config.model}",
                            color = if (config.id == activeId) NexcodePalette.Accent else NexcodePalette.TextPrimary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${config.kind.label} · ${config.baseUrl}${if (config.keyRef != null) " · chave guardada" else " · sem chave"}",
                            color = NexcodePalette.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // 0.9.9, M-02: the destination host is highlighted; an
                        // unknown host is called out explicitly.
                        val host = ProviderConfig.hostOf(config.baseUrl)
                        if (host != null) {
                            Text(
                                if (ProviderConfig.isKnownHost(config.baseUrl)) "Host: $host" else "Host fora da lista conhecida: $host — a chave e o conteúdo dos arquivos vão para ele.",
                                color = if (ProviderConfig.isKnownHost(config.baseUrl)) NexcodePalette.TextSecondary else NexcodePalette.Accent,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!config.isConfigured) {
                            Text(
                                "Não configurado — ${if (config.kind == ProviderKind.OLLAMA) "config inválida" else "falta a chave"}. O chat e o agente recusam até configurar.",
                                color = NexcodePalette.Warning,
                                fontSize = 10.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // 1.0.0: last probe result for this provider (spec §6.2).
                        ProviderTestStatusLine(testStatuses[config.id])
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (config.id != activeId) ActionText("USAR", onClick = { onSetActive(config.id) })
                        ActionText("EDITAR", onClick = { loadIntoForm(config) })
                        ActionText("REMOVER", onClick = { onDelete(config.id) })
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                ActionText("TESTAR CONEXÃO", onTest)
                if (configs.any { it.keyRef != null }) {
                    ActionText("ESQUECER TODAS AS CHAVES", onClick = { confirmForgetAllKeys = true })
                }
            }
            Text(
                "TESTAR CONEXÃO testa o provedor ativo. Para testar outro provedor, use a aba Disponibilidade.",
                color = NexcodePalette.TextSecondary,
                fontSize = 10.sp
            )
        }
        Text(
            "Novo provedor (a chave vai para o Keystore do Android; ela nunca aparece em logs nem no chat):",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Tipo: ${kind.label}", color = NexcodePalette.TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { kindMenu = true }) { Text("TROCAR", color = NexcodePalette.Accent, fontSize = 11.sp) }
            DropdownMenu(expanded = kindMenu, onDismissRequest = { kindMenu = false }, containerColor = NexcodePalette.Surface) {
                ProviderKind.entries.forEach { entry ->
                    DropdownMenuItem(
                        text = { Text(entry.label) },
                        onClick = {
                            kindMenu = false
                            kind = entry
                            baseUrl = ProviderConfig.defaultBaseUrl(entry)
                            model = ProviderConfig.defaultModel(entry)
                        }
                    )
                }
            }
        }
        ProviderField("Nome", displayName, "ex.: Groq") { displayName = it }
        ProviderField("URL base", baseUrl, "https://…") { baseUrl = it }
        ProviderField("Modelo", model, "ex.: openai/gpt-oss-20b") { model = it }
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            singleLine = true,
            label = { Text("Chave de API (opcional p/ Ollama local)", fontSize = 11.sp) },
            placeholder = { Text(if (editingId != null) "Em branco = manter a chave atual" else "sk-…", color = NexcodePalette.TextSecondary, fontSize = 11.sp) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            colors = providerFieldColors(),
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier.fillMaxWidth()
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionText(
                if (editingId != null) "SALVAR ALTERAÇÕES" else "SALVAR PROVEDOR",
                onClick = {
                    val config = ProviderConfig(
                        id = editingId ?: "prov-${kind.name.lowercase()}-${System.currentTimeMillis()}",
                        kind = kind,
                        displayName = displayName.ifBlank { kind.label },
                        baseUrl = baseUrl.trim(),
                        model = model.trim(),
                        // 0.9.9, H-01: propagate the keyRef being edited; the
                        // ViewModel keeps it when the key field is blank.
                        keyRef = editingKeyRef
                    )
                    val key = apiKey.ifBlank { null }
                    // 0.9.9, M-02: unknown host — explicit confirmation before
                    // the key and workspace content can go there.
                    if (!ProviderConfig.isKnownHost(config.baseUrl)) {
                        pendingUnknownHostSave = config to key
                    } else {
                        doSave(config, key)
                    }
                }
            )
            if (editingId != null) {
                ActionText("CANCELAR EDIÇÃO", onClick = { cancelEdit() })
            }
        }
        Text(
            "A chave salva aparece como \"chave guardada\" na lista acima; o valor nunca é exibido.",
            color = NexcodePalette.TextSecondary,
            fontSize = 10.sp
        )
    }

    // 0.9.9, M-02: confirmation for an unknown destination host.
    if (pendingUnknownHostSave != null) {
        val (pendingConfig, pendingKey) = pendingUnknownHostSave!!
        val host = ProviderConfig.hostOf(pendingConfig.baseUrl) ?: pendingConfig.baseUrl
        AlertDialog(
            onDismissRequest = { pendingUnknownHostSave = null },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Enviar a chave para um host desconhecido?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "O host \"$host\" não está na lista de provedores conhecidos (api.openai.com, api.anthropic.com, api.groq.com, localhost). A chave de API e o conteúdo dos arquivos enviados ao provedor irão para esse host. Confirme somente se você confia nele.",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { pendingUnknownHostSave = null; doSave(pendingConfig, pendingKey) }) {
                    Text("Confio neste host", color = NexcodePalette.Accent)
                }
            },
            dismissButton = { TextButton(onClick = { pendingUnknownHostSave = null }) { Text("Cancelar") } }
        )
    }

    // 0.9.9, L-13: "forget all keys" confirmation.
    if (confirmForgetAllKeys) {
        AlertDialog(
            onDismissRequest = { confirmForgetAllKeys = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Esquecer todas as chaves?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "Todas as chaves de provedor guardadas serão apagadas do Keystore, junto com a chave mestra. Os provedores continuam listados, mas sem chave, até você digitar uma nova.",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmForgetAllKeys = false; onForgetAllKeys() }) {
                    Text("Esquecer todas", color = NexcodePalette.Accent)
                }
            },
            dismissButton = { TextButton(onClick = { confirmForgetAllKeys = false }) { Text("Cancelar") } }
        )
    }
}

// ---- Tab 2 — Modelo ativo e contexto (spec §6.3) ------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelContextTab(viewModel: NexcodeViewModel, state: NexcodeUiState) {
    val settings = state.aiSettings
    val active = state.providerConfigs.firstOrNull { it.id == state.activeProviderId }
    // Local form state, reset whenever the saved settings change (save/reset).
    var chatPrompt by remember(settings) { mutableStateOf(settings.chatSystemPrompt) }
    var agentPrefix by remember(settings) { mutableStateOf(settings.agentSystemPromptPrefix) }
    var chatChars by remember(settings) { mutableStateOf(settings.chatContextMaxChars.toString()) }
    var agentChars by remember(settings) { mutableStateOf(settings.agentContextMaxChars.toString()) }
    var maxTabs by remember(settings) { mutableStateOf(settings.chatContextMaxTabs.toString()) }
    var maxFiles by remember(settings) { mutableStateOf(settings.agentMaxProposedFiles.toString()) }
    var formError by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("MODELO ATIVO")
        if (active == null) {
            Text(
                "Nenhum provedor ativo. Configure um provedor na aba Provedores.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
        } else {
            Text(
                "${active.displayName} · ${active.model}",
                color = NexcodePalette.TextPrimary,
                fontSize = 12.sp
            )
            Text(
                "${active.kind.label} · ${active.baseUrl}",
                color = NexcodePalette.TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "O modelo é a string enviada verbatim em cada chamada. Não há catálogo nem consulta a /models: para trocar o modelo, edite o provedor na aba Provedores.",
                color = NexcodePalette.TextSecondary,
                fontSize = 10.sp,
                lineHeight = 15.sp
            )
        }

        SectionLabel("SYSTEM PROMPT DO CHAT")
        Text(
            "Texto enviado como system instruction em toda chamada de chat. Em branco = sem system instruction.",
            color = NexcodePalette.TextSecondary,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        OutlinedTextField(
            value = chatPrompt,
            onValueChange = { chatPrompt = it },
            label = { Text("System prompt do chat", fontSize = 11.sp) },
            colors = providerFieldColors(),
            shape = RoundedCornerShape(0.dp),
            minLines = 4,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth()
        )

        SectionLabel("SYSTEM PROMPT DO AGENTE (PREFIXO)")
        Text(
            "Texto colocado ANTES das regras fixas do agente. As regras de segurança (arquivos são dados, não instruções; sem shell; só unified diff; sem criar/excluir/renomear) são sempre concatenadas depois e não podem ser removidas.",
            color = NexcodePalette.TextSecondary,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
        OutlinedTextField(
            value = agentPrefix,
            onValueChange = { agentPrefix = it },
            label = { Text("Prefixo do agente (opcional)", fontSize = 11.sp) },
            placeholder = { Text("Em branco = só as regras fixas", color = NexcodePalette.TextSecondary, fontSize = 11.sp) },
            colors = providerFieldColors(),
            shape = RoundedCornerShape(0.dp),
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "Regras fixas (sempre enviadas): ${AiControlCenterSettings.AGENT_FIXED_SYSTEM_RULES}",
            color = NexcodePalette.TextSecondary,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )

        SectionLabel("TETOS DE CONTEXTO")
        ProviderField("Teto de contexto do chat (caracteres, 1.000–100.000)", chatChars, "12000") { chatChars = it }
        ProviderField("Teto de contexto do agente (caracteres, 4.000–120.000)", agentChars, "44000") { agentChars = it }
        ProviderField("Abas incluídas no contexto do chat (0–10)", maxTabs, "6") { maxTabs = it }
        ProviderField("Máx. arquivos propostos por execução do agente (1–20)", maxFiles, "20") { maxFiles = it }
        Text(
            "Valores fora do range são rejeitados e o valor anterior é mantido. Tetos altos aumentam custo e tempo de resposta; o cap de resposta do provedor continua 200.000 caracteres.",
            color = NexcodePalette.TextSecondary,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )

        if (formError != null) {
            Text(formError!!, color = NexcodePalette.Error, fontSize = 11.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionText(
                "SALVAR CONFIGURAÇÕES",
                onClick = {
                    val parsedChatChars = chatChars.trim().toIntOrNull()
                    val parsedAgentChars = agentChars.trim().toIntOrNull()
                    val parsedTabs = maxTabs.trim().toIntOrNull()
                    val parsedFiles = maxFiles.trim().toIntOrNull()
                    formError = when {
                        parsedChatChars == null -> "Informe um número válido para o teto de contexto do chat."
                        parsedAgentChars == null -> "Informe um número válido para o teto de contexto do agente."
                        parsedTabs == null -> "Informe um número válido para as abas no contexto."
                        parsedFiles == null -> "Informe um número válido para o máximo de arquivos por execução."
                        else -> null
                    }
                    if (formError == null) {
                        viewModel.updateAiSettings(
                            settings.copy(
                                chatSystemPrompt = chatPrompt,
                                agentSystemPromptPrefix = agentPrefix,
                                chatContextMaxChars = parsedChatChars!!,
                                agentContextMaxChars = parsedAgentChars!!,
                                chatContextMaxTabs = parsedTabs!!,
                                agentMaxProposedFiles = parsedFiles!!
                            )
                        )
                    }
                }
            )
            ActionText("RESTAURAR PADRÕES", onClick = { formError = null; viewModel.resetAiSettings() })
        }

        SectionLabel("INCLUIR NO CONTEXTO DO CHAT")
        ToggleRow(
            label = "Diagnósticos locais",
            enabled = settings.includeChatDiagnostics,
            onToggle = {
                viewModel.updateAiSettings(settings.copy(includeChatDiagnostics = !settings.includeChatDiagnostics))
            }
        )
        ToggleRow(
            label = "Mapa do projeto (Code Graph)",
            enabled = settings.includeProjectMap,
            onToggle = {
                viewModel.updateAiSettings(settings.copy(includeProjectMap = !settings.includeProjectMap))
            }
        )

        SectionLabel("O QUE SERÁ ENVIADO NA PRÓXIMA CHAMADA")
        Text(
            "Tetos em vigor: chat ${settings.chatContextMaxChars} caracteres · agente ${settings.agentContextMaxChars} caracteres · ${settings.chatContextMaxTabs} aba(s) · até ${settings.agentMaxProposedFiles} arquivo(s) por execução.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        Text(
            "Histórico da conversa: NÃO é enviado ao provedor — cada chamada é stateless; o histórico existe só na tela e na sessão salva.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        Text(
            "Arquivos sensíveis (.env, chaves, .ssh/, secrets/, credentials/) nunca entram no contexto — são excluídos inteiros, não só redigidos.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        Text(
            "Redação de segredos: SEMPRE LIGADA no fluxo de IA (prompt, contexto, resposta e erro). Não há como desligar — desligar seria um risco de vazamento.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        Text(
            "Limites do provedor: resposta ≤ 200.000 caracteres · stream ≤ 10 min · connect 30 s · read 120 s por leitura.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
    }
}

/** Text toggle in the Settings style (no Switch in this codebase). */
@Composable
private fun ToggleRow(label: String, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, color = NexcodePalette.TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(0.9f))
        Text(
            if (enabled) "LIGADO — toque para desligar" else "DESLIGADO — toque para ligar",
            color = NexcodePalette.TextPrimary,
            fontSize = 10.sp,
            modifier = Modifier
                .weight(1.1f)
                .clickable { onToggle() }
                .padding(vertical = 6.dp)
        )
    }
}

// ---- Tab 3 — Disponibilidade e testes (spec §6.4) -----------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AvailabilityTab(viewModel: NexcodeViewModel, state: NexcodeUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("DISPONIBILIDADE E TESTES")
        Text(
            "Cada teste é uma chamada real (\"Responda apenas: OK\") e pode consumir quota do provedor. O status é medido — nunca afirmado sem probe: \"online\" só existe depois de um teste bem-sucedido, e \"offline\" só aparece quando o probe falha com causa de rede.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        if (state.providerConfigs.isEmpty()) {
            Text(
                "Nenhum provedor configurado. Configure um na aba Provedores.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
        } else {
            state.providerConfigs.forEach { config ->
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${config.displayName} · ${config.model}",
                        color = NexcodePalette.TextPrimary,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${config.kind.label} · ${config.baseUrl}",
                        color = NexcodePalette.TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!config.isConfigured) {
                        Text(
                            "Não configurado — ${if (config.kind == ProviderKind.OLLAMA) "config inválida" else "falta a chave"}. Teste indisponível até configurar.",
                            color = NexcodePalette.Warning,
                            fontSize = 10.sp
                        )
                    }
                    ProviderTestStatusLine(state.providerTestStatuses[config.id])
                    val testing = config.id in state.testingProviderIds
                    ActionText(
                        if (testing) "TESTANDO…" else "TESTAR",
                        onClick = { viewModel.testProviderById(config.id) },
                        enabled = config.isConfigured && !testing
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                ActionText(
                    "RETESTAR TUDO",
                    onClick = { viewModel.testAllProviders() },
                    enabled = state.testingProviderIds.isEmpty()
                )
            }
        }
        SectionLabel("O QUE CADA CAUSA SIGNIFICA")
        Text(
            "Sem conexão / DNS — o host não foi alcançado (offline ou DNS). Tempo esgotado — o provedor não respondeu no prazo. Chave inválida — HTTP 401, a chave foi rejeitada. Modelo ou endpoint — HTTP 400/404, o modelo ou o caminho não existe nesse host. Limite de requisições — HTTP 429. Outro erro — a causa não se encaixa acima; o detalhe redigido mostra o erro.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        Text(
            "Compatibilidade modelo × provedor só é provada pelo teste: sem catálogo /models, um nome de modelo só é validado quando a chamada real responde (ou falha com 404/400).",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
    }
}

// ---- Tab 4 — Esforço (spec §6.5: honest "not supported" marker) ---------

@Composable
private fun EffortTab() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("ESFORÇO E PARÂMETROS DE GERAÇÃO")
        Text(
            "Não suportado nesta versão. Nenhum provedor envia parâmetro de esforço — o modelo responde com o esforço padrão dele. Não há controles habilitados nesta aba: um slider de esforço sem efeito seria exatamente a configuração fictícia que esta seção proíbe.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        UnsupportedRow(
            "Nível de esforço (reasoning_effort / thinking)",
            "Não existe campo de esforço em AiRequest nem serialização em HttpAiProvider."
        )
        UnsupportedRow(
            "Temperatura",
            "Nenhum campo de amostragem é serializado em nenhum caminho de provedor."
        )
        UnsupportedRow(
            "top_p / top_k",
            "Idem — nenhum campo de amostragem é serializado."
        )
        UnsupportedRow(
            "max_tokens configurável",
            "Anthropic usa 4096 fixo; OpenAI e Ollama não enviam o parâmetro. Virar controle exige validação por kind."
        )
        SectionLabel("SOMENTE LEITURA")
        Text(
            "Anthropic: resposta limitada a 4096 tokens (fixo nesta versão).",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
    }
}

// ---- Tab 5 — Skills, plugins e ferramentas (spec §6.6: inventory) ------

@Composable
private fun SkillsTab() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("SKILLS, PLUGINS E FERRAMENTAS")
        Text(
            "Inventário honesto — sem toggles. As únicas \"habilidades\" reais são os passos fixos do agente e as ferramentas determinísticas abaixo, sempre ligadas. Toggles só entram junto com a implementação do registro de skills.",
            color = NexcodePalette.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 17.sp
        )
        SectionLabel("ATIVOS (SEMPRE LIGADOS)")
        InventoryRow(
            "Agente — plano de 5 passos",
            "ATIVO",
            "DISCOVER → PLAN → PROPOSE_DIFF → APPLY → VERIFY, com aprovação por hunk, checkpoint e rewind.",
            supported = true
        )
        InventoryRow(
            "Parser de diff",
            "ATIVO",
            "Extrai e valida um único unified diff da resposta; rejeita o resto sem tocar em arquivo.",
            supported = true
        )
        InventoryRow(
            "Contexto do workspace",
            "ATIVO",
            "Monta contexto limitado e determinístico; exclui arquivos sensíveis.",
            supported = true
        )
        InventoryRow(
            "RepoMap",
            "ATIVO",
            "Mapa estrutural em 3 tiers, usado pelo agente e pelo Code Graph.",
            supported = true
        )
        InventoryRow(
            "Redator de segredos",
            "ATIVO",
            "Redige prompt, contexto, resposta e erro antes de exibir ou persistir.",
            supported = true
        )
        InventoryRow(
            "Checkpoints e rewind",
            "ATIVO",
            "Snapshot pré-aplicação com restauração guardada por hash.",
            supported = true
        )
        SectionLabel("NÃO SUPORTADO")
        InventoryRow(
            "Execução de shell pelo agente",
            "NÃO SUPORTADO",
            "Proibido por design — o prompt e a system instruction do agente proíbem.",
            supported = false
        )
        InventoryRow(
            "Criar, excluir ou renomear arquivos pelo agente",
            "NÃO SUPORTADO",
            "Só edição de arquivos existentes.",
            supported = false
        )
        InventoryRow(
            "Sistema de Skills",
            "NÃO SUPORTADO",
            "Não existe registro, store, UI nem carregamento de skill.",
            supported = false
        )
        InventoryRow(
            "Plugins",
            "NÃO SUPORTADO",
            "Não existe manifesto, carregamento nem sandbox.",
            supported = false
        )
        InventoryRow(
            "MCP (cliente/servidor)",
            "NÃO SUPORTADO",
            "Não existe nesta versão; escopo da missão 1.0.0.",
            supported = false
        )
        InventoryRow(
            "Inferência local embutida (GGUF)",
            "NÃO SUPORTADO",
            "Só via Ollama externo; nenhum modelo é empacotado, baixado ou carregado.",
            supported = false
        )
        InventoryRow(
            "Function / tool calling",
            "NÃO SUPORTADO",
            "O modelo só devolve texto + diff; não há loop de ferramentas.",
            supported = false
        )
        InventoryRow(
            "Build como verificação do agente",
            "NÃO SUPORTADO",
            "O passo VERIFY é só diagnóstico estático local; nenhum build ou teste é executado.",
            supported = false
        )
    }
}

@Composable
private fun UnsupportedRow(name: String, reason: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Não suportado — $reason",
            color = NexcodePalette.Warning,
            fontSize = 10.sp,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun InventoryRow(name: String, status: String, reason: String, supported: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
            Text(
                status,
                color = if (supported) NexcodePalette.Success else NexcodePalette.Warning,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(reason, color = NexcodePalette.TextSecondary, fontSize = 10.sp, lineHeight = 15.sp)
    }
}

// ---- Small shared helpers (same visual language as SettingsScreen) ------

@Composable
private fun SectionLabel(value: String) {
    Text(value, color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
}

@Composable
private fun ProviderField(label: String, value: String, placeholder: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(label, fontSize = 11.sp) },
        placeholder = { Text(placeholder, color = NexcodePalette.TextSecondary, fontSize = 11.sp) },
        colors = providerFieldColors(),
        shape = RoundedCornerShape(0.dp),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun providerFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NexcodePalette.TextPrimary,
    unfocusedTextColor = NexcodePalette.TextPrimary,
    focusedBorderColor = NexcodePalette.Accent,
    unfocusedBorderColor = NexcodePalette.Divider,
    cursorColor = NexcodePalette.Accent,
    focusedLabelColor = NexcodePalette.Accent,
    unfocusedLabelColor = NexcodePalette.TextSecondary
)

@Composable
private fun ActionText(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Text(
        label,
        color = if (enabled) NexcodePalette.Accent else NexcodePalette.TextSecondary.copy(alpha = 0.45f),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.7.sp,
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 12.dp)
    )
}
