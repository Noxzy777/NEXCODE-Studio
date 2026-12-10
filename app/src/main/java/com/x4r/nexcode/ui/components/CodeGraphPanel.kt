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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.repomap.SymbolOccurrence
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * CodeGraph screen (Fase G foundation): the RepoMap index plus "onde é usado"
 * navigation. The map text is the real generated index, not a sample.
 */
@Composable
fun CodeGraphScreen(
    status: String,
    repoMapText: String,
    usages: List<SymbolOccurrence>,
    onBuildGraph: () -> Unit,
    onFindUsages: (String) -> Unit,
    onClearUsages: () -> Unit,
    onOpenUsage: (SymbolOccurrence) -> Unit,
    modifier: Modifier = Modifier
) {
    var symbol by remember { mutableStateOf("") }
    Column(modifier = modifier.fillMaxSize().background(NexcodePalette.Background).padding(horizontal = 20.dp, vertical = 18.dp)) {
        Text("MAPA DO PROJETO", color = NexcodePalette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        HorizontalDivider(color = NexcodePalette.Divider, modifier = Modifier.padding(vertical = 12.dp))
        Text(status, color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBuildGraph) {
                Text("ATUALIZAR MAPA", color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            if (usages.isNotEmpty()) {
                TextButton(onClick = onClearUsages) { Text("LIMPAR USOS", color = NexcodePalette.TextSecondary, fontSize = 11.sp) }
            }
        }
        if (repoMapText.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(NexcodePalette.Surface)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(repoMapText, color = NexcodePalette.TextSecondary, fontSize = 11.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
            }
        } else {
            Text(
                "O mapa ainda não foi gerado. Ele indexa os arquivos abertos e os do explorador (até 100 arquivos) e lista classes, funções e objetos.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.weight(1f))
        }
        HorizontalDivider(color = NexcodePalette.Divider, modifier = Modifier.padding(vertical = 8.dp))
        Text("ONDE É USADO", color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = symbol,
                onValueChange = { symbol = it },
                singleLine = true,
                textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(NexcodePalette.Accent),
                modifier = Modifier.weight(1f).background(NexcodePalette.Surface).padding(horizontal = 12.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    androidx.compose.foundation.layout.Box {
                        if (symbol.isEmpty()) Text("nome do símbolo…", color = NexcodePalette.TextSecondary, fontSize = 12.sp)
                        inner()
                    }
                }
            )
            TextButton(onClick = { if (symbol.isNotBlank()) onFindUsages(symbol.trim()) }) {
                Text("BUSCAR", color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (usages.isNotEmpty()) {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp).padding(top = 8.dp)) {
                items(usages) { usage ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onOpenUsage(usage) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${usage.relPath}:${usage.line}", color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            Text("${usage.kind} · ${usage.name}", color = NexcodePalette.TextSecondary, fontSize = 10.sp)
                        }
                    }
                    HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.5f))
                }
            }
        }
    }
}
