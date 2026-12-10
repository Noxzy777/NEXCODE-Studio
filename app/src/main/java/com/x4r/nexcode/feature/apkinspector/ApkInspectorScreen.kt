package com.x4r.nexcode.feature.apkinspector

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.ui.components.FeedbackBanner
import com.x4r.nexcode.ui.components.FeedbackSeverity
import com.x4r.nexcode.ui.theme.NexcodePalette

@Composable
fun ApkInspectorScreen(
    result: ApkInspectionResult?,
    isInspecting: Boolean,
    errorMessage: String?,
    onChooseApk: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().background(NexcodePalette.Background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("APK INSPECTOR", color = NexcodePalette.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Text(
            "Análise somente leitura de estrutura, metadados, permissões, componentes e certificados do pacote.",
            color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp
        )
        Button(
            onClick = onChooseApk,
            enabled = !isInspecting,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.Accent, contentColor = NexcodePalette.Background)
        ) {
            Text(if (isInspecting) "ANALISANDO APK…" else "SELECIONAR APK", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!errorMessage.isNullOrBlank()) {
            FeedbackBanner(errorMessage, FeedbackSeverity.ERROR, onDismiss = {})
        }
        if (result == null) {
            Text("Nenhum APK analisado.", color = NexcodePalette.TextSecondary, fontSize = 12.sp)
            return
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(result.fileName, color = NexcodePalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${formatBytes(result.fileSizeBytes)}  •  SHA-256 ${result.sha256}", color = NexcodePalette.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                HorizontalDivider(color = NexcodePalette.Divider, modifier = Modifier.padding(vertical = 8.dp))
                Detail("Pacote", result.packageName)
                Detail("Versão", "${result.versionName} (code ${result.versionCode})")
                Detail("SDK", "mínimo ${result.minSdk ?: "?"}  •  alvo ${result.targetSdk ?: "?"}")
                Detail("Manifest", "${formatBytes(result.manifestBytes)}")
                Detail("DEX", result.dexFiles.joinToString().ifBlank { "Nenhum DEX listado" })
                Detail("Assinatura v1", result.legacyV1SignatureFiles.joinToString().ifBlank { "Arquivos v1 não encontrados" })
                Detail("Certificados SHA-256", result.signerCertificateSha256.joinToString().ifBlank { "Certificado não fornecido pelo PackageManager" })
                HorizontalDivider(color = NexcodePalette.Divider, modifier = Modifier.padding(vertical = 8.dp))
                SectionTitle("PERMISSÕES (${result.permissions.size})")
            }
            items(result.permissions) { Text(it, color = NexcodePalette.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
            item { SectionTitle("COMPONENTES") }
            item { Detail("Activities", result.activities.joinToString().ifBlank { "Nenhuma" }) }
            item { Detail("Services", result.services.joinToString().ifBlank { "Nenhum" }) }
            item { Detail("Receivers", result.receivers.joinToString().ifBlank { "Nenhum" }) }
            item { Detail("Providers", result.providers.joinToString().ifBlank { "Nenhum" }) }
        }
    }
}

@Composable
private fun SectionTitle(value: String) {
    Text(value, color = NexcodePalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
}

@Composable
private fun Detail(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label.uppercase(), color = NexcodePalette.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
        Text(value, color = NexcodePalette.TextPrimary, fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace)
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> "%.2f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024 -> "%.1f KB".format(bytes / 1_024.0)
    else -> "$bytes B"
}
