package com.x4r.nexcode.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.agent.AgentPlan
import com.x4r.nexcode.core.agent.AgentStepStatus
import com.x4r.nexcode.core.diff.DiffKind
import com.x4r.nexcode.core.model.ChatMessage
import com.x4r.nexcode.core.model.MessageRole
import com.x4r.nexcode.ui.state.ProposedDiff
import com.x4r.nexcode.ui.theme.NexcodePalette
import com.x4r.nexcode.ui.theme.NexcodeShapes

/**
 * Assistant panel (Chat tab / Agent panel, REDESIGN.md R3/C8, design-direction §5.1/§7).
 *
 * - Without a provider: honest empty state with ONE action ("Conectar provedor",
 *   now to the AI Control Center).
 * - With a provider: provider + context chip ("Arquivo · N linhas"), messages,
 *   quick actions (Explicar / Revisar), the visible agent plan and per-hunk
 *   diff review.
 * - 1.0.0 (sketch 02): the panel is the AGENT panel — header NEXCODEX, a
 *   BUILD APP button (same action as the top-bar Build) and a MODELOS row
 *   (active model + "Trocar modelo" to the Control Center) live inside it.
 *   The model list itself lives in the Control Center: ProviderConfig holds
 *   a single configured model, so no model catalogue is invented here.
 * - Offline state: when the active provider's last probe failed
 *   ([providerUnreachable]), the panel says so with the cause and offers
 *   "Tentar novamente" / "Trocar provedor" instead of a generic error.
 * - User bubbles use the 8dp radius allowed by C1; everything else is square.
 */
@Composable
fun AssistantPanel(
    messages: List<ChatMessage>,
    hasProvider: Boolean,
    providerName: String?,
    providerModel: String?,
    contextFileName: String?,
    contextLineCount: Int,
    isStreaming: Boolean,
    isAgentRunning: Boolean,
    isAgentApplying: Boolean,
    agentPlan: AgentPlan?,
    proposedDiffs: List<ProposedDiff>,
    onConnectProvider: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    onCancelStream: () -> Unit,
    onApproveStep: (String) -> Unit,
    onSkipStep: (String) -> Unit,
    onCancelPlan: () -> Unit,
    onApplyDiff: (String, Set<Int>) -> Unit,
    onDiscardDiff: (String) -> Unit,
    onRewindCheckpoint: (String) -> Unit,
    onStartAgent: () -> Unit,
    // 1.0.0 — Agent panel (sketch 02). All defaulted so existing call sites keep working.
    onBuildApp: () -> Unit = {},
    onOpenModelSettings: () -> Unit = {},
    buildEnabled: Boolean = true,
    buildRunning: Boolean = false,
    providerUnreachable: Boolean = false,
    providerUnreachableDetail: String? = null,
    onRetryProvider: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().background(NexcodePalette.Background)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("NEXCODEX", color = NexcodePalette.TextPrimary, fontSize = 11.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (hasProvider) {
                Text(
                    "$providerName · $providerModel",
                    color = NexcodePalette.Accent,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp)
                )
            } else {
                Text("SEM PROVEDOR", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 0.8.sp)
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider)
        // BUILD APP + MODELOS (sketch 02): the agent panel owns the build
        // action and the model switch, not only Settings.
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onBuildApp,
                enabled = buildEnabled,
                shape = NexcodeShapes.Control,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (buildRunning) NexcodePalette.Warning else NexcodePalette.Brand,
                    contentColor = NexcodePalette.TextOnBrand,
                    disabledContainerColor = NexcodePalette.SurfaceRaised,
                    disabledContentColor = NexcodePalette.TextSecondary
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(
                    if (buildRunning) "CANCELAR BUILD" else "BUILD APP",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("MODELOS", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                if (hasProvider) {
                    Text(
                        providerModel ?: "—",
                        color = NexcodePalette.TextPrimary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 150.dp).padding(end = 12.dp)
                    )
                    Text(
                        "TROCAR",
                        color = NexcodePalette.Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onOpenModelSettings).padding(vertical = 12.dp)
                    )
                } else {
                    Text(
                        "CONECTAR PROVEDOR",
                        color = NexcodePalette.Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onConnectProvider).padding(vertical = 12.dp)
                    )
                }
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider)
        if (contextFileName != null) {
            Text(
                "Contexto: $contextFileName · $contextLineCount linhas",
                color = NexcodePalette.TextSecondary,
                fontSize = 10.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.7f))
        }
        if (!hasProvider) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Assistente sem provedor", color = NexcodePalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "O assistente precisa de um provedor de IA para responder — OpenAI, Anthropic, Groq (OpenAI-compatível) ou Ollama local. A chave fica no Keystore do Android e nunca é enviada para outro lugar.",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                TextButton(onClick = onConnectProvider) {
                    Text("CONECTAR PROVEDOR", color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            if (providerUnreachable) {
                Column(
                    modifier = Modifier.fillMaxWidth().background(NexcodePalette.Surface).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Sem conexão com o provedor ${providerName ?: ""}".trim(),
                        color = NexcodePalette.Warning,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!providerUnreachableDetail.isNullOrBlank()) {
                        Text(providerUnreachableDetail, color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Text(
                            "TENTAR NOVAMENTE",
                            color = NexcodePalette.Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onRetryProvider).padding(vertical = 12.dp)
                        )
                        Text(
                            "TROCAR PROVEDOR",
                            color = NexcodePalette.Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onOpenModelSettings).padding(vertical = 12.dp)
                        )
                    }
                }
                HorizontalDivider(color = NexcodePalette.Divider)
            }
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages) { message ->
                    when (message.role) {
                        MessageRole.USER -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(NexcodePalette.SurfaceRaised, RoundedCornerShape(8.dp))
                                    .padding(12.dp)
                            ) {
                                Text("VOCÊ", color = NexcodePalette.Accent, fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                                Text(message.content, color = NexcodePalette.TextPrimary, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        MessageRole.ASSISTANT -> {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text("NEXCODEX", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                                Text(message.content, color = NexcodePalette.TextPrimary, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        MessageRole.SYSTEM -> {
                            Text(message.content, color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp)
                        }
                    }
                }
                if (isStreaming || isAgentRunning || isAgentApplying) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                when {
                                    isAgentApplying -> "Gravando alterações aprovadas…"
                                    isAgentRunning -> "Analisando o workspace e preparando diffs…"
                                    else -> "Gerando resposta…"
                                },
                                color = NexcodePalette.TextSecondary,
                                fontSize = 11.sp
                            )
                            if (isAgentRunning) {
                                Text(
                                    "CANCELAR AGENTE",
                                    color = NexcodePalette.Error,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable(onClick = onCancelPlan).padding(vertical = 12.dp)
                                )
                            } else if (isStreaming) {
                                Text(
                                    "CANCELAR",
                                    color = NexcodePalette.Error,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onCancelStream).padding(vertical = 12.dp)
                                )
                            }
                        }
                    }
                }
                if (agentPlan != null) {
                    item { AgentPlanCard(agentPlan, isAgentRunning, onApproveStep, onSkipStep, onCancelPlan, onRewindCheckpoint) }
                }
                items(proposedDiffs.filter { !it.discarded }) { diff ->
                    DiffReviewCard(diff, isAgentApplying, onApplyDiff, onDiscardDiff)
                }
            }
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item { QuickAction("Explicar arquivo") { onQuickPrompt("Explique o arquivo aberto: o que ele faz, em tópicos curtos.") } }
                item { QuickAction("Revisar código") { onQuickPrompt("Revise o arquivo aberto: aponte bugs, riscos e melhorias concretas, com linhas.") } }
                item { QuickAction("Iniciar agente", onStartAgent) }
            }
        }
    }
}

@Composable
private fun QuickAction(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = NexcodePalette.TextPrimary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .background(NexcodePalette.SurfaceRaised, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    )
}

@Composable
private fun AgentPlanCard(
    plan: AgentPlan,
    isAgentRunning: Boolean,
    onApproveStep: (String) -> Unit,
    onSkipStep: (String) -> Unit,
    onCancelPlan: () -> Unit,
    onRewindCheckpoint: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().background(NexcodePalette.Surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("PLANO DO AGENTE", color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Text(plan.goal, color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
        if (plan.summary.isNotBlank()) {
            Text(plan.summary, color = NexcodePalette.TextPrimary, fontSize = 11.sp, lineHeight = 17.sp)
        }
        if (plan.filesAnalyzed > 0) {
            Text(
                "CONTEXTO · ${plan.filesAnalyzed} arquivo(s) incluído(s)${if (plan.filesOmitted > 0) " · ${plan.filesOmitted} omitido(s)" else ""}",
                color = NexcodePalette.TextSecondary,
                fontSize = 9.sp,
                letterSpacing = 0.5.sp
            )
        }
        plan.steps.forEach { step ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val marker = when (step.status) {
                    AgentStepStatus.DONE -> "✓"
                    AgentStepStatus.RUNNING -> "…"
                    AgentStepStatus.FAILED -> "!"
                    AgentStepStatus.BLOCKED -> "⊘"
                    AgentStepStatus.WAITING_APPROVAL -> "?"
                    AgentStepStatus.SKIPPED -> "–"
                    AgentStepStatus.PENDING -> "·"
                }
                Text(marker, color = NexcodePalette.Accent, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Column(modifier = Modifier.weight(1f)) {
                    Text(step.title, color = NexcodePalette.TextPrimary, fontSize = 11.sp)
                    Text(step.detail, color = NexcodePalette.TextSecondary, fontSize = 10.sp)
                    step.error?.let { Text(it, color = NexcodePalette.Error, fontSize = 10.sp) }
                }
                if (step.status == AgentStepStatus.WAITING_APPROVAL) {
                    if (step.kind == com.x4r.nexcode.core.agent.AgentStepKind.APPLY) {
                        Text("APROVAÇÃO POR HUNK ABAIXO", color = NexcodePalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("APROVAR", color = NexcodePalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.heightIn(min = 48.dp).clickable { onApproveStep(step.id) }.padding(8.dp))
                        Text("PULAR", color = NexcodePalette.TextSecondary, fontSize = 10.sp, modifier = Modifier.heightIn(min = 48.dp).clickable { onSkipStep(step.id) }.padding(8.dp))
                    }
                }
            }
        }
        if (isAgentRunning && !plan.cancelled) {
            Text("CANCELAR AGENTE", color = NexcodePalette.Error, fontSize = 10.sp, modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onCancelPlan).padding(vertical = 8.dp))
        }
        if (plan.checkpoints.isNotEmpty()) {
            val last = plan.checkpoints.last()
            Text("Checkpoint: ${last.label}", color = NexcodePalette.TextSecondary, fontSize = 10.sp)
            Text(
                "RESTAURAR ÚLTIMO CHECKPOINT",
                color = NexcodePalette.Accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.heightIn(min = 48.dp).clickable { onRewindCheckpoint(last.id) }.padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun DiffReviewCard(
    diff: ProposedDiff,
    isAgentApplying: Boolean,
    onApplyDiff: (String, Set<Int>) -> Unit,
    onDiscardDiff: (String) -> Unit
) {
    var selected by remember(diff.id, diff.hunks) { mutableStateOf(diff.hunks.indices.toSet()) }
    Column(
        modifier = Modifier.fillMaxWidth().background(NexcodePalette.Surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("DIFF PROPOSTO — ${diff.path}", color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        if (diff.applied) {
            Text("Todos os hunks foram aplicados. O conteúdo anterior está no checkpoint.", color = NexcodePalette.Success, fontSize = 11.sp)
        } else {
            diff.hunks.forEachIndexed { index, hunk ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (index in selected) NexcodePalette.AccentMuted else NexcodePalette.Background)
                        .heightIn(min = 48.dp)
                        .clickable { selected = if (index in selected) selected - index else selected + index }
                        .padding(8.dp)
                ) {
                    Text(hunk.header, color = NexcodePalette.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    hunk.lines.forEach { line ->
                        val color = when (line.kind) {
                            DiffKind.ADDED -> NexcodePalette.Success
                            DiffKind.REMOVED -> NexcodePalette.Error
                            DiffKind.CONTEXT -> NexcodePalette.TextSecondary
                        }
                        val prefix = when (line.kind) {
                            DiffKind.ADDED -> "+ "
                            DiffKind.REMOVED -> "- "
                            DiffKind.CONTEXT -> "  "
                        }
                        Text(
                            prefix + line.text,
                            color = color,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    "APLICAR SELECIONADOS (${selected.size})",
                    color = NexcodePalette.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.heightIn(min = 48.dp).clickable(enabled = selected.isNotEmpty() && !isAgentApplying) { onApplyDiff(diff.id, selected) }.padding(vertical = 12.dp)
                )
                Text(
                    "DESCARTAR",
                    color = NexcodePalette.Error,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.heightIn(min = 48.dp).clickable(enabled = !isAgentApplying) { onDiscardDiff(diff.id) }.padding(vertical = 12.dp)
                )
            }
        }
    }
}
