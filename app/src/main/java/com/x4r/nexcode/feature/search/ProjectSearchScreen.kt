package com.x4r.nexcode.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.x4r.nexcode.core.storage.WorkspaceSearchMatch
import com.x4r.nexcode.core.storage.WorkspaceSearchReport
import com.x4r.nexcode.ui.theme.NexcodePalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectSearchScreen(
    workspaceName: String?,
    report: WorkspaceSearchReport?,
    isSearching: Boolean,
    searchError: String?,
    searchQuery: String,
    matchCase: Boolean,
    onQueryChange: (String, Boolean) -> Unit,
    onSearch: (String, Boolean) -> Unit,
    onOpenMatch: (WorkspaceSearchMatch) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NexcodePalette.Background)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text("SEARCH IN WORKSPACE", color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
            Text(workspaceName ?: "Nenhum workspace aberto", color = NexcodePalette.TextSecondary, fontSize = 10.sp)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { onQueryChange(it, matchCase) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = workspaceName != null && !isSearching,
                placeholder = { Text("Pesquisar nome ou conteúdo…", color = NexcodePalette.TextSecondary, fontSize = 12.sp) },
                colors = searchFieldColors(),
                shape = RoundedCornerShape(0.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { if (searchQuery.isNotBlank() && !isSearching) onSearch(searchQuery, matchCase) }
                )
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = matchCase,
                        onCheckedChange = { onQueryChange(searchQuery, it) },
                        enabled = !isSearching,
                        colors = CheckboxDefaults.colors(
                            checkedColor = NexcodePalette.Accent,
                            uncheckedColor = NexcodePalette.TextSecondary,
                            checkmarkColor = NexcodePalette.Background
                        )
                    )
                    Text("Diferenciar maiúsculas/minúsculas", color = NexcodePalette.TextSecondary, fontSize = 10.sp)
                }
                TextButton(
                    onClick = { onSearch(searchQuery, matchCase) },
                    enabled = workspaceName != null && searchQuery.isNotBlank() && !isSearching
                ) {
                    Text(
                        if (isSearching) "PESQUISANDO…" else "PESQUISAR",
                        color = if (isSearching) NexcodePalette.TextSecondary else NexcodePalette.Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        HorizontalDivider(color = NexcodePalette.Divider)

        if (!searchError.isNullOrBlank()) {
            Text(searchError, color = NexcodePalette.Error, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
        } else if (isSearching) {
            Text("Pesquisando arquivos e conteúdo…", color = NexcodePalette.TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
        } else if (report == null) {
            Text(
                if (workspaceName == null) "Abra uma pasta para pesquisar nos arquivos do projeto." else "Digite um nome de arquivo ou trecho de código para começar.",
                color = NexcodePalette.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    "${report.matches.size} resultados · ${report.scannedFiles} arquivos analisados · ${report.skippedLargeOrUnsupportedFiles} ignorados",
                    color = NexcodePalette.TextSecondary,
                    fontSize = 10.sp
                )
                if (report.isTruncated) {
                    Text(
                        "Resultado limitado para proteger o desempenho do dispositivo. Refine a pesquisa para ver mais correspondências.",
                        color = NexcodePalette.Accent,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(top = 5.dp)
                    )
                }
            }
            if (report.matches.isEmpty()) {
                Text("Nenhuma correspondência encontrada.", color = NexcodePalette.TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(
                        items = report.matches,
                        key = { match -> "${match.entry.documentId}:${match.lineNumber ?: 0}:${match.isFilenameMatch}" }
                    ) { match ->
                        SearchResultRow(match = match, onClick = { onOpenMatch(match) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(match: WorkspaceSearchMatch, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(match.entry.name, color = NexcodePalette.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (match.isFilenameMatch) "NOME" else "LINHA ${match.lineNumber}",
                color = NexcodePalette.Accent,
                fontSize = 10.sp
            )
        }
        Text(match.relativePath, color = NexcodePalette.TextSecondary, fontSize = 10.sp, maxLines = 1)
        match.preview?.let {
            Text(it, color = NexcodePalette.TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 2)
        }
    }
    HorizontalDivider(color = NexcodePalette.Divider.copy(alpha = 0.7f))
}

@Composable
private fun searchFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NexcodePalette.TextPrimary,
    unfocusedTextColor = NexcodePalette.TextPrimary,
    disabledTextColor = NexcodePalette.TextSecondary,
    focusedBorderColor = NexcodePalette.Accent,
    unfocusedBorderColor = NexcodePalette.Divider,
    disabledBorderColor = NexcodePalette.Divider,
    cursorColor = NexcodePalette.Accent,
    focusedPlaceholderColor = NexcodePalette.TextSecondary,
    unfocusedPlaceholderColor = NexcodePalette.TextSecondary
)
