package com.x4r.nexcode.feature.settings

import com.x4r.nexcode.BuildConfig

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.env.LinuxEnvironmentStatus
import com.x4r.nexcode.core.env.LinuxEnvironmentState
import com.x4r.nexcode.core.storage.WorkspaceSummary
import com.x4r.nexcode.feature.shizuku.NexcodeShizukuManager
import com.x4r.nexcode.feature.shizuku.ShizukuState
import com.x4r.nexcode.ui.components.FeedbackBanner
import com.x4r.nexcode.ui.components.FeedbackSeverity
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * Settings (REDESIGN.md P0/P1).
 *
 * - The "RUNTIME STATUS" architecture list is gone (H10-V23): Settings holds
 *   configuration, not a NOT IMPLEMENTED inventory.
 * - 1.0.0: provider configuration lives in the AI Control Center
 *   (ui/screens/AiControlCenterScreen.kt, a top-level destination); Settings
 *   keeps only the entry point, which navigates there via
 *   [onOpenAiControlCenter]. The provider callbacks that used to be passed
 *   here were removed — the Control Center talks to the ViewModel directly.
 *   Settings keeps environment and security: Workspace, Shizuku, Pocket
 *   Linux, Android SDK, privacy. Section order is unchanged (mission
 *   decision 4).
 * - PT-BR throughout; technical terms (Build, Terminal, Output) stay in EN
 *   by the documented rule. Minimum text 10sp.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    workspace: WorkspaceSummary?,
    isDirty: Boolean,
    errorMessage: String?,
    noticeMessage: String?,
    // 0.9.9, Equipe A (defaults keep the existing NexcodeApp call site working;
    // the coordinator wires the new callbacks when the app shell is updated):
    errorDetail: String? = null,
    onForgetAllKeys: () -> Unit = {},
    outputRedactionEnabled: Boolean = true,
    onToggleOutputRedaction: (Boolean) -> Unit = {},
    shizukuState: ShizukuState,
    onRefreshShizuku: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onBindShizuku: () -> Unit,
    onTestShizukuUid: () -> Unit,
    linuxStatus: LinuxEnvironmentStatus?,
    linuxDistroStatuses: Map<String, String>,
    installingLinuxDistro: String?,
    onRefreshLinux: () -> Unit,
    onInstallLinux: () -> Unit,
    onOpenLinuxTerminal: () -> Unit,
    onCancelLinuxInstall: () -> Unit,
    onInstallLinuxDistro: (String) -> Unit,
    onOpenLinuxDistro: (String) -> Unit,
    androidSdkStatus: String?,
    isInstallingAndroidSdk: Boolean,
    androidSdkDownloadedBytes: Long,
    androidSdkTotalBytes: Long?,
    onRefreshAndroidSdk: () -> Unit,
    onInstallAndroidSdk: () -> Unit,
    onCancelAndroidSdkInstall: () -> Unit,
    onOpenFolder: () -> Unit,
    onForgetWorkspace: () -> Unit,
    onClearFeedback: () -> Unit,
    // 1.0.0: AI Control Center is a top-level destination (NexcodeApp
    // Destination.AI_CONTROL_CENTER); Settings only links to it.
    onOpenAiControlCenter: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var confirmClose by remember { mutableStateOf(false) }
    // 0.9.9, L-12: technical error detail, hidden behind an expandable "detalhes".
    var showErrorDetail by remember { mutableStateOf(false) }
    // 0.9.9, L-14: turning output redaction off asks for confirmation first.
    var confirmDisableRedaction by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NexcodePalette.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("CONFIGURAÇÕES", color = NexcodePalette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        HorizontalDivider(color = NexcodePalette.Divider)

        if (!errorMessage.isNullOrBlank()) {
            FeedbackBanner(errorMessage, FeedbackSeverity.ERROR, onClearFeedback)
            // 0.9.9, L-12: the redacted technical detail lives behind "detalhes".
            if (!errorDetail.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (showErrorDetail) "OCULTAR DETALHES" else "DETALHES",
                        color = NexcodePalette.Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp,
                        modifier = Modifier.clickable { showErrorDetail = !showErrorDetail }.padding(vertical = 6.dp)
                    )
                    if (showErrorDetail) {
                        Text(errorDetail, color = NexcodePalette.TextSecondary, fontSize = 10.sp, lineHeight = 15.sp)
                    }
                }
            }
        } else if (!noticeMessage.isNullOrBlank()) {
            FeedbackBanner(noticeMessage, FeedbackSeverity.SUCCESS, onClearFeedback)
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("WORKSPACE")
            Text(
                workspace?.displayName ?: "Nenhum workspace aberto",
                color = NexcodePalette.TextPrimary,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (workspace != null) "O acesso está limitado à pasta escolhida no seletor do Android." else "Escolha uma pasta de projeto para conectar os arquivos reais ao editor.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionText("ABRIR PASTA", onOpenFolder)
                if (workspace != null) {
                    ActionText(
                        "FECHAR WORKSPACE",
                        onClick = { confirmClose = true },
                        enabled = !isDirty
                    )
                }
            }
            if (isDirty) {
                Text("Salve o arquivo aberto antes de fechar ou trocar o workspace.", color = NexcodePalette.Accent, fontSize = 10.sp)
            }
        }

        HorizontalDivider(color = NexcodePalette.Divider)
        // 1.0.0: provider management lives in the AI Control Center
        // (ui/screens/AiControlCenterScreen.kt, a top-level destination) —
        // this is only the entry point.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("AI CONTROL CENTER")
            Text(
                "Provedores, modelo e contexto, disponibilidade e testes, esforço e skills — tudo da IA em um só lugar. As chaves continuam no Keystore do Android e nunca aparecem em texto claro.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            ActionText("ABRIR AI CONTROL CENTER", onClick = onOpenAiControlCenter)
        }

        HorizontalDivider(color = NexcodePalette.Divider)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("SHIZUKU — SHELL PRIVILEGIADO (OPCIONAL)")
            Text(
                NexcodeShizukuManager.stateDescription(shizukuState),
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            Text(
                // 0.9.9, M-04: the UID depends on the Shizuku server — shell
                // (UID 2000, no root) or root (UID 0, via Sui). Root file
                // browsing is only available when the UID is 0; "TESTAR UID"
                // shows the actual UID. Nothing privileged runs without asking.
                "O Shizuku dá ao NEXCODE um shell privilegiado: UID 2000 (shell, sem root) ou UID 0 (root, via Sui), conforme o servidor Shizuku. A navegação de arquivos como root só funciona com UID 0 — use \"TESTAR UID\" para ver o UID atual. Nada privilegiado executa sem você pedir. A permissão pode ser revogada a qualquer momento no app Shizuku.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionText("ATUALIZAR ESTADO", onRefreshShizuku)
                if (shizukuState == ShizukuState.NO_PERMISSION) {
                    ActionText("SOLICITAR PERMISSÃO", onRequestShizukuPermission)
                }
                // 0.9.9, L-24: GRANTED now means permission + bound service, so
                // "VINCULAR SERVIÇO" also shows in NOT_BOUND (permission granted,
                // service not bound yet); "TESTAR UID" needs the bound service.
                if (shizukuState == ShizukuState.GRANTED || shizukuState == ShizukuState.NOT_BOUND) {
                    ActionText("VINCULAR SERVIÇO", onBindShizuku)
                }
                if (shizukuState == ShizukuState.GRANTED) {
                    ActionText("TESTAR UID", onTestShizukuUid)
                }
            }
        }

        HorizontalDivider(color = NexcodePalette.Divider)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("POCKET LINUX — TERMUX + PROOT")
            Text(
                linuxStatus?.detail ?: "Ambiente Linux privado ainda não verificado.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
            if (linuxStatus != null && linuxStatus.installedPackages.isNotEmpty()) {
                Text(
                    "Instalado: ${linuxStatus.installedPackages.joinToString(", ")}",
                    color = NexcodePalette.TextPrimary,
                    fontSize = 11.sp
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionText("VERIFICAR BASE", onRefreshLinux)
                ActionText("INSTALAR BASE TERMUX", onInstallLinux)
                if (linuxStatus?.state == LinuxEnvironmentState.INSTALLING || installingLinuxDistro != null) {
                    ActionText("CANCELAR", onCancelLinuxInstall)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("DISTRIBUIÇÕES OCI")
                Text("A base Termux é apenas o ambiente hospedeiro. Instale uma distribuição real antes de abrir o terminal.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp)
                listOf("debian" to "DEBIAN 13 · TRIXIE", "ubuntu" to "UBUNTU 26.04 LTS").forEach { (id, label) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(linuxDistroStatuses[id] ?: "Não instalada", color = NexcodePalette.TextSecondary, fontSize = 10.sp, lineHeight = 15.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ActionText(if (installingLinuxDistro == id) "INSTALANDO…" else "INSTALAR", { onInstallLinuxDistro(id) })
                            if (linuxDistroStatuses[id]?.startsWith("Instalada e validada") == true) {
                                ActionText("ABRIR TERMINAL", { onOpenLinuxDistro(id) })
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = NexcodePalette.Divider)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("ANDROID SDK — PLATAFORMA 36")
            Text(androidSdkStatus ?: "Plataforma Android 36 não verificada.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp)
            if (isInstallingAndroidSdk && androidSdkTotalBytes != null && androidSdkTotalBytes > 0L) {
                Text("${androidSdkDownloadedBytes / (1024 * 1024)} / ${androidSdkTotalBytes / (1024 * 1024)} MiB", color = NexcodePalette.TextPrimary, fontSize = 11.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ActionText("VERIFICAR", onRefreshAndroidSdk)
                ActionText(if (isInstallingAndroidSdk) "BAIXANDO…" else "BAIXAR PLATAFORMA 36", onInstallAndroidSdk)
                if (isInstallingAndroidSdk) ActionText("CANCELAR", onCancelAndroidSdkInstall)
            }
        }

        HorizontalDivider(color = NexcodePalette.Divider)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("PRIVACIDADE E ARMAZENAMENTO")
            SettingLine("Acesso ao armazenamento", "Android Storage Access Framework (SAF)")
            SettingLine("Escopo", "Somente a pasta escolhida e seus arquivos descendentes")
            SettingLine("Modo de acesso", workspace?.let { if (it.canWrite) "Leitura / escrita" else "Somente leitura" } ?: "Sem permissão")
            SettingLine("Permissão ampla de armazenamento", "Não solicitada")
            SettingLine("Chaves de provedor", "Android Keystore (AES-256-GCM) — nunca em texto claro")
            SettingLine("Edições locais", "Salvas diretamente no arquivo de origem")
            // 0.9.9, L-14: build output is redacted before display by default.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text("Redação no output do build", color = NexcodePalette.TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(0.9f))
                Text(
                    if (outputRedactionEnabled) "LIGADA — toque para desligar" else "DESLIGADA — toque para ligar",
                    color = NexcodePalette.TextPrimary,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .weight(1.1f)
                        .clickable {
                            if (outputRedactionEnabled) confirmDisableRedaction = true
                            else onToggleOutputRedaction(true)
                        }
                        .padding(vertical = 6.dp)
                )
            }
            if (!outputRedactionEnabled) {
                Text(
                    "Com a redação desligada, o output do build pode exibir segredos do projeto em texto claro.",
                    color = NexcodePalette.Accent,
                    fontSize = 10.sp
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = NexcodePalette.Divider)
        Text("NEXCODE STUDIO  •  ${BuildConfig.VERSION_NAME}  •  ANDROID IDE", color = NexcodePalette.TextSecondary, fontSize = 10.sp, letterSpacing = 0.7.sp)
    }

    if (confirmDisableRedaction) {
        AlertDialog(
            onDismissRequest = { confirmDisableRedaction = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Desligar a redação no output?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "O output do build deixará de ser redigido antes de aparecer na tela. Segredos que o Gradle ecoar (chaves, tokens) poderão aparecer em texto claro.",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDisableRedaction = false; onToggleOutputRedaction(false) }) {
                    Text("Desligar mesmo assim", color = NexcodePalette.Accent)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDisableRedaction = false }) { Text("Manter ligada") } }
        )
    }

    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Fechar workspace?", color = NexcodePalette.TextPrimary) },
            text = {
                Text(
                    "O NEXCODE removerá o acesso persistente a esta pasta. Os arquivos do projeto não serão apagados.",
                    color = NexcodePalette.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClose = false; onForgetWorkspace() }) {
                    Text("Fechar workspace", color = NexcodePalette.Accent)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun SectionLabel(value: String) {
    Text(value, color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
}

@Composable
private fun SettingLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, color = NexcodePalette.TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(0.9f))
        Text(value, color = NexcodePalette.TextPrimary, fontSize = 10.sp, modifier = Modifier.weight(1.1f))
    }
}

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
