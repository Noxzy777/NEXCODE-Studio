package com.x4r.nexcode.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.x4r.nexcode.core.palette.CommandPalette
import com.x4r.nexcode.core.palette.PaletteCommand
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * Command palette (REDESIGN.md C5): search actions and files by keyboard/text.
 * One search field, grouped results, 48dp rows, no stock Material icons.
 */
@Composable
fun CommandPaletteDialog(
    entries: List<PaletteCommand>,
    onSelect: (PaletteCommand) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val results = remember(query, entries) { CommandPalette.filter(entries, query) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = NexcodePalette.Surface,
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("COMMAND PALETTE", color = NexcodePalette.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = NexcodePalette.TextPrimary, fontSize = 14.sp),
                    cursorBrush = SolidColor(NexcodePalette.Accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .background(NexcodePalette.Background)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        androidx.compose.foundation.layout.Box {
                            if (query.isEmpty()) Text("Buscar ação ou arquivo…", color = NexcodePalette.TextSecondary, fontSize = 14.sp)
                            inner()
                        }
                    }
                )
                if (results.isEmpty()) {
                    Text(
                        if (query.isBlank()) "Digite para buscar ações e arquivos." else "Nenhum resultado para “$query”.",
                        color = NexcodePalette.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(top = 8.dp)) {
                        items(results) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(entry) }
                                    .padding(horizontal = 4.dp, vertical = 12.dp)
                            ) {
                                Text(entry.title, color = NexcodePalette.TextPrimary, fontSize = 13.sp)
                                Text(
                                    "${entry.hint} · ${entry.category}",
                                    color = NexcodePalette.TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
