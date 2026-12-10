package com.x4r.nexcode.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.ui.icons.NexcodeIcon
import com.x4r.nexcode.ui.icons.NexcodeIconKind
import com.x4r.nexcode.ui.layout.StudioLayoutPolicy
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * Studio top bar (REDESIGN.md C2): project name + workspace state + the one
 * filled Build button + command palette + "···" menu. No fake status text:
 * the dot shows the real workspace state.
 */
@Composable
fun StudioTopBar(
    projectName: String,
    hasWorkspace: Boolean,
    buildEnabled: Boolean,
    buildRunning: Boolean,
    onMenuClick: () -> Unit,
    showMenuButton: Boolean,
    onBuildClick: () -> Unit,
    onCommandPaletteClick: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenGraph: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenApkInspector: () -> Unit,
    onOpenAiControlCenter: () -> Unit = {},
    onOpenMcp: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val compact = StudioLayoutPolicy.useCompactTopBar(maxWidth.value.toInt())
        Column(modifier = Modifier.fillMaxWidth().background(NexcodePalette.Surface)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showMenuButton) {
                    IconButton(onClick = onMenuClick, modifier = Modifier.size(48.dp).semantics { contentDescription = "Abrir explorador" }) {
                        NexcodeIcon(NexcodeIconKind.MENU, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(start = if (showMenuButton) 4.dp else 12.dp)) {
                    Text(
                        projectName,
                        color = NexcodePalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(if (hasWorkspace) NexcodePalette.Success else NexcodePalette.Warning, CircleShape)
                        )
                        Text(
                            if (hasWorkspace) "Workspace local" else "Sem workspace",
                            color = NexcodePalette.TextSecondary,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(start = 6.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!compact) {
                    IconButton(onClick = onCommandPaletteClick, modifier = Modifier.size(48.dp).semantics { contentDescription = "Abrir paleta de comandos" }) {
                        NexcodeIcon(NexcodeIconKind.SEARCH, modifier = Modifier.size(20.dp))
                    }
                }
                // Build is the one emerald element per screen (design-direction
                // §6.2): Brand fill + TextOnBrand label. Running stays Warning;
                // disabled stays a flat SurfaceRaised button, visible, not hidden.
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                        .background(
                            if (buildRunning) NexcodePalette.Warning else if (buildEnabled) NexcodePalette.Brand else NexcodePalette.SurfaceRaised,
                            RoundedCornerShape(2.dp)
                        )
                        .clickable(enabled = buildEnabled, onClick = onBuildClick)
                        .semantics(mergeDescendants = true) { contentDescription = if (buildRunning) "Cancelar build" else "Executar build" }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (buildRunning) "Cancelar" else "Build",
                        color = if (buildRunning) NexcodePalette.TextOnBrand else if (buildEnabled) NexcodePalette.TextOnBrand else NexcodePalette.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = "Mais ações" }) {
                    NexcodeIcon(NexcodeIconKind.MORE, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = NexcodePalette.Surface
                ) {
                    if (compact) {
                        DropdownMenuItem(text = { Text("Paleta de comandos") }, onClick = { menuExpanded = false; onCommandPaletteClick() })
                    }
                    DropdownMenuItem(text = { Text("Buscar no projeto") }, onClick = { menuExpanded = false; onOpenSearch() })
                    DropdownMenuItem(text = { Text("Mapa do projeto") }, onClick = { menuExpanded = false; onOpenGraph() })
                    DropdownMenuItem(text = { Text("AI Control Center") }, onClick = { menuExpanded = false; onOpenAiControlCenter() })
                    DropdownMenuItem(text = { Text("NEXCODEX / MCP") }, onClick = { menuExpanded = false; onOpenMcp() })
                    DropdownMenuItem(text = { Text("Configurações") }, onClick = { menuExpanded = false; onOpenSettings() })
                    DropdownMenuItem(text = { Text("Inspecionar APK") }, onClick = { menuExpanded = false; onOpenApkInspector() })
                }
            }
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(NexcodePalette.Divider))
        }
    }
}
