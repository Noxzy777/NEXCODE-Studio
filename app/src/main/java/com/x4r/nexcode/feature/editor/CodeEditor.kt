package com.x4r.nexcode.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.x4r.nexcode.core.editor.Autocomplete
import com.x4r.nexcode.core.editor.GutterWindow
import com.x4r.nexcode.core.editor.HighlightColors
import com.x4r.nexcode.core.editor.SyntaxHighlighter
import com.x4r.nexcode.ui.theme.NexcodePalette

/**
 * Editor surface — Fase A + redesign.
 *
 * Plain text is the source of truth (owned by the ViewModel); highlighting is
 * a derived view re-computed only when the text changes. Undo/redo, tabs and
 * find/replace live in the ViewModel / parent screen, not here.
 *
 * Compose 1.9 note: Foundation 1.9 removed the `BasicTextField(value:
 * TextFieldValue, onValueChange, …)` overloads, so this editor uses the new
 * [TextFieldState] API (`state`, `snapshotFlow { state.text }`, `state.edit
 * { replace(…) }`). The old overload compiled in 0.2.0 because the call did
 * not pass `scrollState`; adding it made overload resolution pick the new
 * API — hence the migration instead of a workaround.
 *
 * Gutter (AUD-H02, fixed in the redesign): the line-number gutter shares the
 * editor's own [androidx.compose.foundation.ScrollState] — the same state the
 * [BasicTextField] scrolls with — so the numbers move with the text instead
 * of staying static. Files above [MAX_NUMBERED_LINES] render only the
 * visible window (see [GutterWindow]) instead of a fake "5000+".
 *
 * Typography (REDESIGN.md §4.2): code 13sp / 20sp monospace; gutter 11sp / 20sp.
 * Keywords use [NexcodePalette.CodeKeyword] (#9DB89A), distinct from the
 * action Accent; comments use #7E8C7E (fixed contrast).
 */
@Composable
fun CodeEditor(
    text: String,
    enabled: Boolean,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    fileName: String = "",
    documentKey: String = fileName,
    requestedSelection: TextRange? = null,
    onSelectionConsumed: () -> Unit = {}
) {
    val language = remember(fileName) { SyntaxHighlighter.languageForFileName(fileName) }
    val colors = remember {
        HighlightColors(
            keyword = NexcodePalette.CodeKeyword.toArgb().toLong(),
            string = NexcodePalette.CodeString.toArgb().toLong(),
            comment = NexcodePalette.CodeComment.toArgb().toLong(),
            number = NexcodePalette.CodeNumber.toArgb().toLong(),
            annotation = NexcodePalette.CodeAnnotation.toArgb().toLong(),
            plain = NexcodePalette.TextPrimary.toArgb().toLong()
        )
    }
    fun highlight(value: String): AnnotatedString =
        if (value.length > MAX_HIGHLIGHT_CHARS) AnnotatedString(value)
        else SyntaxHighlighter.highlight(value, language, colors)

    // TextFieldState's constructor is internal; the public factory is
    // rememberTextFieldState, keyed on the document so switching tabs resets
    // the field to the new file's content. The factory only takes a plain
    // String, so the highlighted spans are applied once, right after the
    // state is created, via edit { replace(…) } (which accepts CharSequence).
    val state = key(documentKey) {
        rememberTextFieldState(initialText = text)
    }
    LaunchedEffect(documentKey) {
        val highlighted = highlight(text)
        val oldLength = state.text.length
        state.edit { replace(0, oldLength, highlighted) }
    }
    var suggestions by remember(documentKey) { mutableStateOf(emptyList<String>()) }
    // Shared with the gutter: BasicTextField scrolls this state, the gutter
    // reads it (offset only — it never writes), so both move together.
    val editorScrollState = rememberScrollState()

    // External text changes (tab switch, undo/redo, find & replace, agent
    // apply) must win over the field's internal value; the caret is
    // preserved when possible.
    LaunchedEffect(text, documentKey) {
        val current = state.text.toString()
        if (current != text) {
            val selection = requestedSelection
                ?: TextRange(state.selection.start.coerceIn(0, text.length))
            val highlighted = highlight(text)
            val oldLength = state.text.length
            state.edit {
                replace(0, oldLength, highlighted)
                this.selection = selection
            }
            if (requestedSelection != null) onSelectionConsumed()
        }
    }

    // Go-to-line / find navigation: move the caret without changing text.
    LaunchedEffect(requestedSelection) {
        if (requestedSelection != null) {
            state.edit { selection = requestedSelection }
            onSelectionConsumed()
        }
    }

    // User typing: forward the plain text to the ViewModel, refresh
    // suggestions, and re-apply highlighting locally. `lastHandled` guards
    // against the loop that re-highlighting would otherwise cause (each
    // replace() emits a new CharSequence instance with the same characters).
    LaunchedEffect(state, documentKey) {
        var lastHandled = state.text.toString()
        snapshotFlow { state.text.toString() }.collect { plain ->
            if (plain != lastHandled) {
                lastHandled = plain
                val cursor = state.selection.start
                val word = Autocomplete.currentWord(plain, cursor)
                suggestions = if (enabled && word.length >= 2) {
                    Autocomplete.suggest(word, plain, language.name)
                } else {
                    emptyList()
                }
                onTextChange(plain)
                val oldLength = state.text.length
                state.edit {
                    replace(0, oldLength, highlight(plain))
                    selection = TextRange(cursor.coerceIn(0, plain.length))
                }
            }
        }
    }

    Column(modifier = modifier) {
        if (suggestions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(suggestions) { suggestion ->
                    Text(
                        suggestion,
                        color = NexcodePalette.Accent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .background(NexcodePalette.SurfaceRaised)
                            .clickable {
                                val plain = state.text.toString()
                                val cursor = state.selection.start
                                val word = Autocomplete.currentWord(plain, cursor)
                                val start = (cursor - word.length).coerceAtLeast(0)
                                val completed = plain.replaceRange(start, cursor, suggestion)
                                suggestions = emptyList()
                                onTextChange(completed)
                                val oldLength = state.text.length
                                state.edit {
                                    replace(0, oldLength, highlight(completed))
                                    selection = TextRange((start + suggestion.length).coerceIn(0, completed.length))
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
        }
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val density = LocalDensity.current
            val lineHeightPx = with(density) { 20.sp.toPx() }.toInt()
            val viewportPx = with(density) { maxHeight.toPx() }.toInt()
            val lineCount = (text.count { it == '\n' } + 1).coerceAtLeast(1)
            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) {
                // Synced gutter: offset by the editor's scroll position.
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .width(40.dp)
                        .fillMaxSize()
                        .clipToBounds()
                ) {
                    val gutterText: String
                    val gutterOffsetPx: Int
                    if (lineCount <= MAX_NUMBERED_LINES) {
                        gutterText = remember(lineCount) { (1..lineCount).joinToString("\n") }
                        gutterOffsetPx = -editorScrollState.value
                    } else {
                        val range = GutterWindow.visibleRange(
                            editorScrollState.value, lineHeightPx, viewportPx, lineCount
                        )
                        gutterText = (range.firstLine..range.lastLine).joinToString("\n")
                        gutterOffsetPx = -range.offsetPx
                    }
                    Text(
                        text = gutterText,
                        color = NexcodePalette.TextSecondary.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        lineHeight = 20.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .offset { IntOffset(0, gutterOffsetPx) }
                            .padding(top = 0.dp)
                            .fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End
                    )
                }
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    state = state,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    textStyle = TextStyle(
                        color = if (enabled) NexcodePalette.TextPrimary else NexcodePalette.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(NexcodePalette.Accent),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = KeyboardType.Text,
                        autoCorrect = false
                    ),
                    scrollState = editorScrollState
                )
            }
        }
    }
}

private const val MAX_NUMBERED_LINES = 5_000
private const val MAX_HIGHLIGHT_CHARS = 200_000
