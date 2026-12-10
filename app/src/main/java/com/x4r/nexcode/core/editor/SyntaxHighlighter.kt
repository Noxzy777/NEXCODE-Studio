package com.x4r.nexcode.core.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle

/*
 * =============================================================================
 * INTEGRATION NOTE — how the parent (feature/editor) wires this in.
 * =============================================================================
 * SyntaxHighlighter is PURE logic: it takes plain text + a Language and
 * returns an AnnotatedString. It knows nothing about the app theme, the
 * ViewModel, files, or Android framework classes.
 *
 * Wiring (parent's job, in CodeEditor.kt / NexcodeViewModel):
 *
 *   1. Keep the SOURCE OF TRUTH as plain text in the ViewModel, e.g.
 *        var codeText by mutableStateOf("")
 *      Never store the AnnotatedString as state — it is a derived view.
 *
 *   2. Derive the highlighted value only for display:
 *        val highlighted = remember(codeText, language, colors) {
 *            SyntaxHighlighter.highlight(codeText, language, colors)
 *        }
 *      Re-highlighting is a single O(n) pass; for very large files consider
 *      debouncing (e.g. highlight only after 150 ms of no typing) or
 *      highlighting only the visible region. Do NOT re-highlight on every
 *      cursor move — only when the text itself changes.
 *
 *   3. Use BasicTextField with a TextFieldValue that carries the annotated
 *      text, so the cursor/selection survive recomposition:
 *
 *        var fieldValue by remember {
 *            mutableStateOf(TextFieldValue(AnnotatedString(codeText)))
 *        }
 *        BasicTextField(
 *            value = fieldValue,
 *            onValueChange = { newValue ->
 *                // 1) Take the PLAIN text out of the annotated value.
 *                val newPlain = newValue.annotatedString.text
 *                // 2) Push plain text to the ViewModel (history, save, ...).
 *                onTextChange(newPlain)
 *                // 3) Preserve the cursor/selection exactly as the user left
 *                //    it by copying the selection into a fresh TextFieldValue
 *                //    built from the NEW highlighted text. Building the new
 *                //    value from the old one's selection (not from
 *                //    TextRange(newPlain.length)) is what keeps the caret
 *                //    from jumping to the end on every keystroke.
 *                fieldValue = TextFieldValue(
 *                    annotatedString = SyntaxHighlighter.highlight(
 *                        newPlain, language, colors
 *                    ),
 *                    selection = newValue.selection
 *                )
 *            }
 *        )
 *
 *      Important: onTextChange must receive `newValue.annotatedString.text`
 *      (plain text). If the ViewModel is fed the AnnotatedString itself,
 *      spans would leak into saved files and into undo history.
 *
 *   4. Colours come from the caller as HighlightColors (Long ARGB values).
 *      Map them from NexcodePalette in the UI layer, e.g.
 *        HighlightColors(keyword = NexcodePalette.Accent.toArgb().toLong() ...)
 *      — this file deliberately does NOT import the app theme, so the
 *      highlighter stays unit-testable on the JVM without Android/Compose
 *      theme dependencies. (Only androidx.compose.ui.text is used, for
 *      AnnotatedString/SpanStyle, which unit tests can load.)
 *
 *   5. Language comes from the file extension via languageForFileName()
 *      (Main.kt -> KOTLIN, build.gradle.kts -> GRADLE, ...). Unknown
 *      extensions fall back to PLAIN (no spans, zero cost).
 *
 * Limitations (by design):
 *   - Single-pass, context-free tokenizer: no cross-line state except
 *     block comments / raw strings, no semantic analysis, no error
 *     recovery beyond "unterminated token runs to end of file".
 *   - Kotlin string templates ("$var", "${expr}") are coloured as one
 *     string span; the interpolated identifiers are NOT re-coloured.
 *   - Regex literals, KDoc tags and XML entities are not specially handled.
 * =============================================================================
 */

/**
 * ARGB colours (0xAARRGGBB) for each token class. Passed in by the caller so
 * this file never imports the app theme. Defaults are the NEXCODE tokens
 * (design-direction-1.0.0.md §6.4) — the same values as
 * [com.x4r.nexcode.ui.theme.NexcodeArgb] (CodeKeyword 0xFF9DB89A, CodeString
 * 0xFFB8C4A8, CodeComment 0xFF7E8C7E, CodeNumber 0xFFD0B48C, TextPrimary
 * 0xFFE7EAE7). No default may contain purple, violet or saturated blue:
 * the old Palenight defaults (keyword #C792EA purple, annotation #82AAFF
 * blue) leaked the v1.0.0 promo accident into any caller that did not pass
 * explicit colours.
 */
data class HighlightColors(
    val keyword: Long = 0xFF9DB89A,
    val string: Long = 0xFFB8C4A8,
    val comment: Long = 0xFF7E8C7E,
    val number: Long = 0xFFD0B48C,
    val annotation: Long = 0xFF9DB89A,
    val plain: Long = 0xFFE7EAE7
)

enum class Language {
    KOTLIN, JAVA, GRADLE, XML, JSON, MARKDOWN, SHELL, PLAIN
}

object SyntaxHighlighter {

    // ------------------------------------------------------------------
    // Keyword tables (public so Autocomplete can reuse them).
    // ------------------------------------------------------------------

    val KOTLIN_KEYWORDS: Set<String> = setOf(
        "fun", "val", "var", "class", "object", "interface", "import", "package",
        "if", "else", "when", "for", "while", "do", "return", "break", "continue",
        "null", "true", "false", "this", "super", "try", "catch", "finally",
        "throw", "data", "sealed", "suspend", "private", "public", "internal",
        "protected", "open", "abstract", "override", "companion", "init", "by",
        "lazy", "lateinit", "const", "crossinline", "noinline", "reified", "in",
        "out", "is", "as", "typealias", "enum", "annotation", "constructor",
        "get", "set", "where", "vararg", "inner", "tailrec", "operator", "infix",
        "inline", "external", "expect", "actual"
    )

    val JAVA_KEYWORDS: Set<String> = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
        "class", "const", "continue", "default", "do", "double", "else", "enum",
        "extends", "final", "finally", "float", "for", "goto", "if", "implements",
        "import", "instanceof", "int", "interface", "long", "native", "new",
        "package", "private", "protected", "public", "return", "short", "static",
        "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
        "transient", "try", "void", "volatile", "while", "true", "false", "null",
        "var", "record", "sealed", "permits", "yield"
    )

    val GRADLE_KEYWORDS: Set<String> = KOTLIN_KEYWORDS + setOf(
        "plugins", "dependencies", "implementation", "api", "testImplementation",
        "androidTestImplementation", "debugImplementation", "compileOnly",
        "runtimeOnly", "kapt", "annotationProcessor", "android", "application",
        "repositories", "mavenCentral", "google", "maven", "gradle", "tasks",
        "buildscript", "ext", "version", "group", "id", "kotlin", "java",
        "sourceCompatibility", "targetCompatibility", "jvmTarget", "namespace",
        "compileSdk", "minSdk", "targetSdk", "defaultConfig", "buildTypes",
        "release", "debug", "signingConfig", "classpath", "allprojects"
    )

    val JSON_KEYWORDS: Set<String> = setOf("true", "false", "null")

    val SHELL_KEYWORDS: Set<String> = setOf(
        "if", "then", "else", "elif", "fi", "for", "while", "until", "do", "done",
        "case", "esac", "in", "function", "select", "time", "coproc", "return",
        "exit", "break", "continue", "export", "local", "readonly", "declare",
        "source", "eval", "exec", "shift", "trap", "unset", "alias", "unalias",
        "true", "false"
    )

    /** Keywords for a language, used by [highlight] and by Autocomplete. */
    fun keywordsFor(language: Language): Set<String> = when (language) {
        Language.KOTLIN -> KOTLIN_KEYWORDS
        Language.JAVA -> JAVA_KEYWORDS
        Language.GRADLE -> GRADLE_KEYWORDS
        Language.JSON -> JSON_KEYWORDS
        Language.SHELL -> SHELL_KEYWORDS
        Language.XML, Language.MARKDOWN, Language.PLAIN -> emptySet()
    }

    /** Best-effort language guess from a file name / path. Unknown -> PLAIN. */
    fun languageForFileName(fileName: String): Language {
        val name = fileName.substringAfterLast('/').substringAfterLast('\\')
        val lower = name.lowercase()
        return when {
            lower == "build.gradle" || lower == "settings.gradle" ||
                lower.endsWith(".gradle") || lower.endsWith(".gradle.kts") -> Language.GRADLE
            lower.endsWith(".kt") || lower.endsWith(".kts") -> Language.KOTLIN
            lower.endsWith(".java") -> Language.JAVA
            lower.endsWith(".xml") -> Language.XML
            lower.endsWith(".json") -> Language.JSON
            lower.endsWith(".md") || lower.endsWith(".markdown") -> Language.MARKDOWN
            lower.endsWith(".sh") || lower.endsWith(".bash") || lower.endsWith(".zsh") ||
                name == "gradlew" || name == "Makefile" || name == "Dockerfile" -> Language.SHELL
            else -> Language.PLAIN
        }
    }

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    /**
     * Tokenizes [text] in a single left-to-right pass and returns it as an
     * [AnnotatedString] with colour spans. Unterminated strings, char
     * literals and block comments are coloured to the end of the text
     * (graceful degradation, no crash, no dropped text). Fast enough for
     * ~200 KB files: O(n) time, O(number of spans) extra memory, no regex
     * over the whole text.
     */
    fun highlight(
        text: String,
        language: Language,
        colors: HighlightColors = HighlightColors()
    ): AnnotatedString {
        if (text.isEmpty()) return AnnotatedString("")
        val builder = AnnotatedString.Builder(text)
        when (language) {
            Language.XML -> highlightXml(text, builder, colors)
            Language.JSON -> highlightJson(text, builder, colors)
            Language.MARKDOWN -> highlightMarkdown(text, builder, colors)
            else -> highlightCode(text, language, builder, colors)
        }
        return builder.toAnnotatedString()
    }

    // ------------------------------------------------------------------
    // Generic C-like scanner: Kotlin / Java / Gradle / Shell / Plain.
    // ------------------------------------------------------------------

    private fun highlightCode(
        text: String,
        language: Language,
        builder: AnnotatedString.Builder,
        colors: HighlightColors
    ) {
        if (language == Language.PLAIN) return // No spans at all.
        val keywords = keywordsFor(language)
        val isShell = language == Language.SHELL
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            when {
                // Line comment: // (C-like) or # (shell). '#' only starts a
                // shell comment; in other languages it is plain text.
                c == '/' && i + 1 < n && text[i + 1] == '/' && !isShell -> {
                    val end = lineEnd(text, i)
                    builder.addStyle(span(colors.comment), i, end)
                    i = end
                }
                c == '#' && isShell -> {
                    val end = lineEnd(text, i)
                    builder.addStyle(span(colors.comment), i, end)
                    i = end
                }
                // Block comment /* ... */ (unterminated -> to end of file).
                c == '/' && i + 1 < n && text[i + 1] == '*' && !isShell -> {
                    val close = text.indexOf("*/", i + 2)
                    val end = if (close == -1) n else close + 2
                    builder.addStyle(span(colors.comment), i, end)
                    i = end
                }
                // Kotlin raw string """...""" (unterminated -> to end).
                c == '"' && !isShell && i + 2 < n &&
                    text[i + 1] == '"' && text[i + 2] == '"' &&
                    language == Language.KOTLIN -> {
                    val close = text.indexOf("\"\"\"", i + 3)
                    val end = if (close == -1) n else close + 3
                    builder.addStyle(span(colors.string), i, end)
                    i = end
                }
                // String "..." with backslash escapes (unterminated -> EOL/EOF).
                c == '"' -> {
                    val end = scanString(text, i)
                    builder.addStyle(span(colors.string), i, end)
                    i = end
                }
                // Char literal 'x' / '\n' (single line only; unterminated
                // -> to end of line).
                c == '\'' && !isShell -> {
                    val end = scanChar(text, i)
                    builder.addStyle(span(colors.string), i, end)
                    i = end
                }
                // $variable / ${...} in shell, and $VAR in strings is already
                // inside the string span; bare $var outside strings:
                c == '$' && isShell && i + 1 < n && isWordStart(text[i + 1]) -> {
                    val end = scanWord(text, i + 1)
                    builder.addStyle(span(colors.annotation), i, end)
                    i = end
                }
                // Annotation @Foo / @Deprecated(...)
                c == '@' && i + 1 < n && isWordStart(text[i + 1]) -> {
                    val end = scanWord(text, i + 1)
                    builder.addStyle(span(colors.annotation), i, end)
                    i = end
                }
                // Number: decimal, hex 0x.., float, with _ separators and
                // f/F/L suffixes. A digit starts it; '.' alone does not.
                c.isDigit() -> {
                    val end = scanNumber(text, i)
                    builder.addStyle(span(colors.number), i, end)
                    i = end
                }
                // Identifier / keyword.
                isWordStart(c) -> {
                    val end = scanWord(text, i)
                    val word = text.substring(i, end)
                    if (word in keywords) {
                        builder.addStyle(span(colors.keyword), i, end)
                    }
                    i = end
                }
                else -> i++
            }
        }
    }

    // ------------------------------------------------------------------
    // XML: tags, attribute names/values, comments, text.
    // ------------------------------------------------------------------

    private fun highlightXml(
        text: String,
        builder: AnnotatedString.Builder,
        colors: HighlightColors
    ) {
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            when {
                text.startsWith("<!--", i) -> {
                    val close = text.indexOf("-->", i + 4)
                    val end = if (close == -1) n else close + 3
                    builder.addStyle(span(colors.comment), i, end)
                    i = end
                }
                c == '<' -> {
                    // Tag name (after '<' or '</') -> keyword colour.
                    var j = i + 1
                    if (j < n && text[j] == '/') j++
                    if (j < n && (text[j].isLetter() || text[j] == '_' || text[j] == ':')) {
                        val nameEnd = scanXmlName(text, j)
                        builder.addStyle(span(colors.keyword), i, nameEnd)
                        i = nameEnd
                    } else {
                        i++
                    }
                    // Inside the tag: attribute names -> annotation,
                    // quoted values -> string, until '>' or end of file.
                    while (i < n && text[i] != '>') {
                        val ch = text[i]
                        when {
                            ch == '"' || ch == '\'' -> {
                                val end = scanQuoted(text, i)
                                builder.addStyle(span(colors.string), i, end)
                                i = end
                            }
                            isWordStart(ch) -> {
                                val end = scanXmlName(text, i)
                                // Attribute name only if followed by '='.
                                var k = end
                                while (k < n && text[k].isWhitespace()) k++
                                if (k < n && text[k] == '=') {
                                    builder.addStyle(span(colors.annotation), i, end)
                                }
                                i = end
                            }
                            else -> i++
                        }
                    }
                    if (i < n) i++ // consume '>'
                }
                c == '&' -> {
                    // Entity &amp; &lt; ... -> number colour (distinct).
                    val semi = text.indexOf(';', i)
                    val end = if (semi == -1 || semi - i > 10) i + 1 else semi + 1
                    builder.addStyle(span(colors.number), i, end)
                    i = end
                }
                else -> i++
            }
        }
    }

    // ------------------------------------------------------------------
    // JSON: keys (string followed by ':'), string values, numbers,
    // booleans/null.
    // ------------------------------------------------------------------

    private fun highlightJson(
        text: String,
        builder: AnnotatedString.Builder,
        colors: HighlightColors
    ) {
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            when {
                c == '"' -> {
                    val end = scanString(text, i)
                    // Key if the next non-whitespace char is ':'.
                    var k = end
                    while (k < n && text[k].isWhitespace()) k++
                    if (k < n && text[k] == ':') {
                        builder.addStyle(span(colors.keyword), i, end)
                    } else {
                        builder.addStyle(span(colors.string), i, end)
                    }
                    i = end
                }
                c.isDigit() || (c == '-' && i + 1 < n && text[i + 1].isDigit()) -> {
                    val end = scanNumber(text, i)
                    builder.addStyle(span(colors.number), i, end)
                    i = end
                }
                isWordStart(c) -> {
                    val end = scanWord(text, i)
                    if (text.substring(i, end) in JSON_KEYWORDS) {
                        builder.addStyle(span(colors.keyword), i, end)
                    }
                    i = end
                }
                else -> i++
            }
        }
    }

    // ------------------------------------------------------------------
    // Markdown: headings, inline code, bold/italic markers are left plain.
    // ------------------------------------------------------------------

    private fun highlightMarkdown(
        text: String,
        builder: AnnotatedString.Builder,
        colors: HighlightColors
    ) {
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            val atLineStart = i == 0 || text[i - 1] == '\n'
            when {
                // Heading: '#' at line start, whole line -> keyword colour.
                c == '#' && atLineStart -> {
                    val end = lineEnd(text, i)
                    builder.addStyle(span(colors.keyword), i, end)
                    i = end
                }
                // Inline code `...` (unterminated -> to end of line).
                c == '`' -> {
                    val close = text.indexOf('`', i + 1)
                    val eol = lineEnd(text, i)
                    val end = if (close == -1 || close > eol) eol else close + 1
                    builder.addStyle(span(colors.string), i, end)
                    i = end
                }
                else -> i++
            }
        }
    }

    // ------------------------------------------------------------------
    // Small scanners (all O(length of the token), no regex).
    // ------------------------------------------------------------------

    private fun span(argb: Long): SpanStyle = SpanStyle(color = Color(argb))

    private fun isWordStart(c: Char): Boolean = c.isLetter() || c == '_'

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    /** Index just past the end of the current line (excludes '\n'). */
    private fun lineEnd(text: String, from: Int): Int {
        val nl = text.indexOf('\n', from)
        return if (nl == -1) text.length else nl
    }

    /** Index just past the word starting at [from]. */
    private fun scanWord(text: String, from: Int): Int {
        var i = from
        while (i < text.length && isWordChar(text[i])) i++
        return i
    }

    /** Index just past an XML name (letters, digits, '_', '-', '.', ':'). */
    private fun scanXmlName(text: String, from: Int): Int {
        var i = from
        while (i < text.length) {
            val c = text[i]
            if (c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == ':') i++ else break
        }
        return i
    }

    /**
     * Index just past a "..." string starting at [from]. Backslash escapes
     * the next char. Unterminated string ends at end-of-line or end of
     * file (never runs past the line in code languages — a newline ends it).
     */
    private fun scanString(text: String, from: Int): Int {
        var i = from + 1
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> i += 2 // Skip the escaped character.
                c == '"' -> return i + 1
                c == '\n' -> return i // Unterminated: stop at end of line.
                else -> i++
            }
        }
        return text.length
    }

    /** Index just past a quoted value ('...' or "...") starting at [from]. */
    private fun scanQuoted(text: String, from: Int): Int {
        val quote = text[from]
        var i = from + 1
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> i += 2
                c == quote -> return i + 1
                else -> i++
            }
        }
        return text.length
    }

    /**
     * Index just past a char literal starting at [from]. Single line only;
     * unterminated ends at end-of-line or end of file.
     */
    private fun scanChar(text: String, from: Int): Int {
        var i = from + 1
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' -> i += 2
                c == '\'' -> return i + 1
                c == '\n' -> return i
                else -> i++
            }
        }
        return text.length
    }

    /** Index just past a numeric literal starting at [from]. */
    private fun scanNumber(text: String, from: Int): Int {
        var i = from
        val n = text.length
        if (i + 1 < n && text[i] == '0' && (text[i + 1] == 'x' || text[i + 1] == 'X')) {
            i += 2
            while (i < n && (text[i].isDigit() || text[i] in 'a'..'f' ||
                    text[i] in 'A'..'F' || text[i] == '_')) i++
            return i
        }
        var seenDot = false
        var seenExp = false
        while (i < n) {
            val c = text[i]
            when {
                c.isDigit() || c == '_' -> i++
                c == '.' && !seenDot && !seenExp &&
                    i + 1 < n && text[i + 1].isDigit() -> {
                    seenDot = true
                    i++
                }
                (c == 'e' || c == 'E') && !seenExp -> {
                    seenExp = true
                    i++
                    if (i < n && (text[i] == '+' || text[i] == '-')) i++
                }
                c == 'f' || c == 'F' || c == 'L' || c == 'D' -> {
                    i++
                    break
                }
                else -> break
            }
        }
        return i
    }
}
