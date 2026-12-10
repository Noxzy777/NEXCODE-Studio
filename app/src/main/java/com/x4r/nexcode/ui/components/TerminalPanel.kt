package com.x4r.nexcode.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.editor.Diagnostic
import com.x4r.nexcode.core.editor.DiagnosticSeverity
import com.x4r.nexcode.feature.terminal.TerminalBackend
import com.x4r.nexcode.feature.terminal.TerminalSessionUi
import com.x4r.nexcode.ui.icons.NexcodeIcon
import com.x4r.nexcode.ui.icons.NexcodeIconKind
import com.x4r.nexcode.ui.state.BottomPanelTab
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * Bottom panel (REDESIGN.md R4): TERMINAL / OUTPUT / PROBLEMS as tabs in a
 * collapsible strip — never a separate screen.
 */
@Composable
fun TerminalPanel(
    tab: BottomPanelTab,
    expanded: Boolean,
    sessions: List<TerminalSessionUi>,
    activeSessionId: String?,
    outputLines: List<String>,
    diagnostics: List<Diagnostic>,
    contentHeight: Dp,
    onSelectTab: (BottomPanelTab) -> Unit,
    onToggleExpanded: () -> Unit,
    onNewSession: () -> Unit,
    onCloseSession: (String) -> Unit,
    onSelectSession: (String) -> Unit,
    onSendInput: (String, String) -> Unit,
    onClearOutput: () -> Unit,
    onDiagnosticClick: (Diagnostic) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.background(NexcodePalette.Surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(BottomPanelTab.entries, key = { it.name }) { panelTab ->
                    val label = when (panelTab) {
                        BottomPanelTab.TERMINAL -> "TERMINAL"
                        BottomPanelTab.OUTPUT -> "OUTPUT"
                        BottomPanelTab.PROBLEMS -> "PROBLEMS${if (diagnostics.isNotEmpty()) " (${diagnostics.size})" else ""}"
                    }
                    BottomTab(label, tab == panelTab) { onSelectTab(panelTab) }
                }
            }
            IconButton(onClick = onToggleExpanded, modifier = Modifier.size(48.dp).semantics { contentDescription = if (expanded) "Recolher painel inferior" else "Expandir painel inferior" }) {
                NexcodeIcon(
                    if (expanded) NexcodeIconKind.CHEVRON_DOWN else NexcodeIconKind.CHEVRON_RIGHT,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider)
        if (expanded && contentHeight > 0.dp && contentHeight < 96.dp) {
            Box(
                modifier = Modifier.fillMaxWidth().height(contentHeight).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    "Espaço reduzido pelo teclado. Recolha o painel para liberar a área de edição.",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else if (expanded && contentHeight >= 96.dp) {
            when (tab) {
                BottomPanelTab.TERMINAL -> TerminalTab(
                    sessions = sessions,
                    activeSessionId = activeSessionId,
                    onNewSession = onNewSession,
                    onCloseSession = onCloseSession,
                    onSelectSession = onSelectSession,
                    onSendInput = onSendInput,
                    modifier = Modifier.fillMaxWidth().height(contentHeight)
                )
                BottomPanelTab.OUTPUT -> OutputTab(
                    lines = outputLines,
                    onClear = onClearOutput,
                    modifier = Modifier.fillMaxWidth().height(contentHeight)
                )
                BottomPanelTab.PROBLEMS -> ProblemsTab(
                    diagnostics = diagnostics,
                    onDiagnosticClick = onDiagnosticClick,
                    modifier = Modifier.fillMaxWidth().height(contentHeight)
                )
            }
        }
    }
}

@Composable
private fun BottomTab(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (active) NexcodePalette.TextPrimary else NexcodePalette.TextSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(if (active) NexcodePalette.AccentMuted else NexcodePalette.Surface)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    )
}

@Composable
private fun TerminalTab(
    sessions: List<TerminalSessionUi>,
    activeSessionId: String?,
    onNewSession: () -> Unit,
    onCloseSession: (String) -> Unit,
    onSelectSession: (String) -> Unit,
    onSendInput: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    val active = sessions.firstOrNull { it.id == activeSessionId } ?: sessions.firstOrNull()
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                items(sessions, key = { it.id }) { session ->
                    Text(
                        "${session.title}${if (!session.running) " (encerrado)" else ""}",
                        color = if (session.id == active?.id) NexcodePalette.Accent else NexcodePalette.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.heightIn(min = 48.dp).clickable { onSelectSession(session.id) }.padding(horizontal = 8.dp, vertical = 12.dp)
                    )
                }
            }
            IconButton(onClick = onNewSession, modifier = Modifier.size(48.dp).semantics { contentDescription = "Nova sessão de terminal" }) {
                NexcodeIcon(NexcodeIconKind.PLUS, modifier = Modifier.size(20.dp))
            }
            if (active != null) {
                IconButton(onClick = { onCloseSession(active.id) }, modifier = Modifier.size(48.dp).semantics { contentDescription = "Fechar sessão de terminal" }) {
                    NexcodeIcon(NexcodeIconKind.CLOSE, modifier = Modifier.size(20.dp))
                }
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.7f))
        if (active == null) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nenhuma sessão de terminal", color = NexcodePalette.TextPrimary, fontSize = 12.sp)
                Text(
                    "Abra uma sessão para rodar um shell real no aparelho (PTY quando a biblioteca nativa está presente, senão pipe).",
                    color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 16.sp
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f).background(NexcodePalette.TerminalBg).padding(horizontal = 12.dp, vertical = 6.dp)) {
                items(active.lines) { line ->
                    Text(
                        line,
                        color = NexcodePalette.TerminalFg,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (active.backend == TerminalBackend.PTY) "PTY" else "PIPE",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(end = 8.dp)
                )
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    enabled = active.running,
                    textStyle = TextStyle(color = NexcodePalette.TerminalFg, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(NexcodePalette.TerminalCursor),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    modifier = Modifier
                        .weight(1f)
                        .background(NexcodePalette.TerminalBg)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    decorationBox = { inner ->
                        androidx.compose.foundation.layout.Box {
                            if (input.isEmpty()) Text("$ ", color = NexcodePalette.TextSecondary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            inner()
                        }
                    }
                )
                IconButton(
                    onClick = {
                        val value = input
                        if (value.isNotBlank() && active.running) {
                            onSendInput(active.id, value + "\n")
                            input = ""
                        }
                    },
                    enabled = active.running,
                    modifier = Modifier.size(48.dp)
                ) {
                    NexcodeIcon(NexcodeIconKind.SEND, modifier = Modifier.size(20.dp), tint = NexcodePalette.Accent)
                }
            }
        }
    }
}

@Composable
private fun OutputTab(lines: List<String>, onClear: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SAÍDA", color = NexcodePalette.TextSecondary, fontSize = 11.sp, letterSpacing = 0.8.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "LIMPAR",
                color = NexcodePalette.Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onClear).padding(vertical = 12.dp, horizontal = 8.dp)
            )
        }
        HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.7f))
        if (lines.isEmpty()) {
            Text("Nenhuma saída ainda. O resultado de builds e comandos aparece aqui.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)) {
                items(lines) { line ->
                    Text(line, color = NexcodePalette.TextPrimary, fontSize = 11.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun ProblemsTab(
    diagnostics: List<Diagnostic>,
    onDiagnosticClick: (Diagnostic) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        if (diagnostics.isEmpty()) {
            Text("Nenhum problema no arquivo aberto.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(diagnostics) { diagnostic ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onDiagnosticClick(diagnostic) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NexcodeIcon(
                            if (diagnostic.severity == DiagnosticSeverity.ERROR) NexcodeIconKind.ERROR else NexcodeIconKind.WARNING,
                            modifier = Modifier.size(18.dp),
                            tint = if (diagnostic.severity == DiagnosticSeverity.ERROR) NexcodePalette.Error else NexcodePalette.Warning
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                "Linha ${diagnostic.line}, coluna ${diagnostic.column} — ${diagnostic.message}",
                                color = NexcodePalette.TextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                            Text(
                                when (diagnostic.severity) {
                                    DiagnosticSeverity.ERROR -> "Erro"
                                    DiagnosticSeverity.WARNING -> "Aviso"
                                    DiagnosticSeverity.INFO -> "Informação"
                                },
                                color = NexcodePalette.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }
                    HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.5f))
                }
            }
        }
    }
}
