package com.x4r.nexcode.feature.explorer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.storage.WorkspaceEntry
import com.x4r.nexcode.ui.components.FeedbackBanner
import com.x4r.nexcode.ui.components.FeedbackSeverity
import com.x4r.nexcode.ui.icons.NexcodeIcon
import com.x4r.nexcode.ui.icons.NexcodeIconKind
import com.x4r.nexcode.ui.state.ExplorerTreeItem
import com.x4r.nexcode.ui.theme.NexcodePalette

private enum class ExplorerDialogMode { CREATE_FILE, CREATE_FOLDER }

/**
 * Project explorer (REDESIGN.md P0/P1).
 *
 * - Rows are 48dp (was 38dp); every touch target is >= 48x48dp.
 * - Vector icons from the house set; no Unicode glyphs.
 * - Loading is a spinner + label, never a "·".
 * - Feedback goes through the single [FeedbackBanner].
 * - Minimum text is 10sp.
 */
@Composable
fun ProjectExplorer(
    workspaceName: String?,
    items: List<ExplorerTreeItem>,
    selectedDirectoryName: String,
    canCreateChildren: Boolean,
    isLoading: Boolean,
    loadingDirectories: Set<String>,
    errorMessage: String?,
    noticeMessage: String?,
    onOpenWorkspace: () -> Unit,
    onRefresh: () -> Unit,
    onSelectRootDirectory: () -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onToggleDirectory: (WorkspaceEntry) -> Unit,
    onOpenFile: (WorkspaceEntry) -> Unit,
    onRename: (WorkspaceEntry, String) -> Unit,
    onDelete: (WorkspaceEntry) -> Unit,
    onClearFeedback: () -> Unit,
    // 1.0.0 (sketch 02): the settings gear is fixed at the foot of the
    // Workspace panel — always in the same place, never buried in a menu.
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var dialogMode by remember { mutableStateOf<ExplorerDialogMode?>(null) }
    var dialogValue by remember { mutableStateOf("") }
    var renamingEntry by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var renamingValue by remember { mutableStateOf("") }
    var deletingEntry by remember { mutableStateOf<WorkspaceEntry?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NexcodePalette.Background)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                Text("EXPLORER", color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                Text(
                    workspaceName ?: "Nenhum workspace aberto",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            ExplorerToolbarAction(NexcodeIconKind.FILE, "Novo arquivo", enabled = workspaceName != null && canCreateChildren) { dialogValue = ""; dialogMode = ExplorerDialogMode.CREATE_FILE }
            ExplorerToolbarAction(NexcodeIconKind.FOLDER, "Nova pasta", enabled = workspaceName != null && canCreateChildren) { dialogValue = ""; dialogMode = ExplorerDialogMode.CREATE_FOLDER }
            ExplorerToolbarAction(NexcodeIconKind.REFRESH, "Atualizar", enabled = workspaceName != null, onClick = onRefresh)
        }
        HorizontalDivider(color = NexcodePalette.Divider)

        if (!errorMessage.isNullOrBlank()) {
            FeedbackBanner(errorMessage, FeedbackSeverity.ERROR, onClearFeedback)
        } else if (!noticeMessage.isNullOrBlank()) {
            FeedbackBanner(noticeMessage, FeedbackSeverity.SUCCESS, onClearFeedback)
        }

        Column(modifier = Modifier.weight(1f)) {
            if (workspaceName == null) {
                EmptyExplorer(onOpenWorkspace = onOpenWorkspace)
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onSelectRootDirectory)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NexcodeIcon(NexcodeIconKind.FOLDER, modifier = Modifier.size(20.dp), tint = NexcodePalette.Accent)
                    Text(
                        workspaceName,
                        color = if (selectedDirectoryName == workspaceName) NexcodePalette.Accent else NexcodePalette.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 10.dp)
                    )
                    Text("CRIAR EM: $selectedDirectoryName", color = NexcodePalette.TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.7f))
                if (isLoading && items.isEmpty()) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = NexcodePalette.Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Text("Carregando workspace…", color = NexcodePalette.TextSecondary, fontSize = 12.sp)
                    }
                } else if (items.isEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Pasta vazia", color = NexcodePalette.TextPrimary, fontSize = 14.sp)
                        Text("Crie um arquivo ou uma pasta para começar.", color = NexcodePalette.TextSecondary, fontSize = 12.sp)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(items, key = { it.entry.documentId }) { item ->
                            ExplorerEntryRow(
                                item = item,
                                isLoading = item.entry.documentId in loadingDirectories,
                                onClick = {
                                    if (item.entry.isDirectory) onToggleDirectory(item.entry) else onOpenFile(item.entry)
                                },
                                onRename = {
                                    renamingEntry = item.entry
                                    renamingValue = item.entry.name
                                },
                                onDelete = { deletingEntry = item.entry }
                            )
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onOpenSettings)
                .semantics { contentDescription = "Abrir configurações" }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NexcodeIcon(NexcodeIconKind.SETTINGS, modifier = Modifier.size(20.dp).padding(start = 14.dp))
            Text(
                "Configurações",
                color = NexcodePalette.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp)
            )
        }
    }

    if (dialogMode != null) {
        val isFile = dialogMode == ExplorerDialogMode.CREATE_FILE
        AlertDialog(
            onDismissRequest = { dialogMode = null },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text(if (isFile) "Novo arquivo" else "Nova pasta", color = NexcodePalette.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Criar em: $selectedDirectoryName", color = NexcodePalette.TextSecondary, fontSize = 11.sp)
                    OutlinedTextField(
                        value = dialogValue,
                        onValueChange = { dialogValue = it },
                        singleLine = true,
                        placeholder = { Text(if (isFile) "MainActivity.kt" else "feature", color = NexcodePalette.TextSecondary) },
                        colors = editorFieldColors(),
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = dialogValue
                    dialogMode = null
                    if (isFile) onCreateFile(value) else onCreateFolder(value)
                }, enabled = dialogValue.isNotBlank()) { Text("Criar") }
            },
            dismissButton = { TextButton(onClick = { dialogMode = null }) { Text("Cancelar") } }
        )
    }

    renamingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { renamingEntry = null },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Renomear item", color = NexcodePalette.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renamingValue,
                    onValueChange = { renamingValue = it },
                    singleLine = true,
                    colors = editorFieldColors(),
                    shape = RoundedCornerShape(0.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    renamingEntry = null
                    onRename(entry, renamingValue)
                }, enabled = renamingValue.isNotBlank()) { Text("Renomear") }
            },
            dismissButton = { TextButton(onClick = { renamingEntry = null }) { Text("Cancelar") } }
        )
    }

    deletingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { deletingEntry = null },
            containerColor = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            title = { Text("Excluir ${if (entry.isDirectory) "pasta" else "arquivo"}?", color = NexcodePalette.TextPrimary) },
            text = { Text("Essa ação será executada no provedor de arquivos e pode não ser reversível. Confira se não há alterações não salvas.", color = NexcodePalette.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { deletingEntry = null; onDelete(entry) }) { Text("Excluir", color = NexcodePalette.Error) }
            },
            dismissButton = { TextButton(onClick = { deletingEntry = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun ExplorerEntryRow(
    item: ExplorerTreeItem,
    isLoading: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember(item.entry.documentId) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(if (item.selected) NexcodePalette.AccentMuted else NexcodePalette.Background)
            .clickable(onClick = onClick)
            .padding(start = (12 + item.depth * 16).dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = NexcodePalette.Accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
        } else if (item.entry.isDirectory) {
            NexcodeIcon(
                if (item.expanded) NexcodeIconKind.CHEVRON_DOWN else NexcodeIconKind.CHEVRON_RIGHT,
                modifier = Modifier.size(18.dp),
                tint = NexcodePalette.TextSecondary
            )
        } else {
            Box(Modifier.size(18.dp))
        }
        NexcodeIcon(
            if (item.entry.isDirectory) NexcodeIconKind.FOLDER else NexcodeIconKind.FILE,
            modifier = Modifier.size(20.dp).padding(start = 4.dp),
            tint = if (item.entry.isDirectory) NexcodePalette.Accent else NexcodePalette.TextSecondary
        )
        Text(
            item.entry.name,
            color = if (item.selected) NexcodePalette.Accent else NexcodePalette.TextPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 8.dp)
        )
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
                NexcodeIcon(NexcodeIconKind.MORE, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = NexcodePalette.Surface
            ) {
                if (item.entry.canRename) {
                    DropdownMenuItem(text = { Text("Renomear") }, onClick = { menuExpanded = false; onRename() })
                }
                if (item.entry.canDelete) {
                    DropdownMenuItem(text = { Text("Excluir") }, onClick = { menuExpanded = false; onDelete() })
                }
                if (!item.entry.canRename && !item.entry.canDelete) {
                    DropdownMenuItem(text = { Text("Sem ações disponíveis") }, enabled = false, onClick = {})
                }
            }
        }
    }
}

@Composable
private fun ExplorerToolbarAction(icon: NexcodeIconKind, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp).semantics { contentDescription = description }
    ) {
        NexcodeIcon(icon, modifier = Modifier.size(20.dp), tint = if (enabled) NexcodePalette.TextPrimary else NexcodePalette.TextSecondary.copy(alpha = 0.4f))
    }
}

@Composable
private fun EmptyExplorer(onOpenWorkspace: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Nenhum projeto aberto", color = NexcodePalette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text("Escolha uma pasta. O NEXCODE terá acesso somente ao local que você selecionar.", color = NexcodePalette.TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
        Button(
            onClick = onOpenWorkspace,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(2.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.Accent, contentColor = NexcodePalette.Background)
        ) {
            Text("ABRIR PASTA DO PROJETO", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NexcodePalette.TextPrimary,
    unfocusedTextColor = NexcodePalette.TextPrimary,
    focusedBorderColor = NexcodePalette.Accent,
    unfocusedBorderColor = NexcodePalette.Divider,
    cursorColor = NexcodePalette.Accent,
    focusedLabelColor = NexcodePalette.Accent,
    unfocusedLabelColor = NexcodePalette.TextSecondary
)
