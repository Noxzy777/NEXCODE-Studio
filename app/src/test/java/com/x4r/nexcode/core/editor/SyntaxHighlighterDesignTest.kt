package com.x4r.nexcode.core.editor

import androidx.compose.ui.graphics.Color
import com.x4r.nexcode.ui.theme.NexcodeArgb
import com.x4r.nexcode.ui.theme.NexcodeContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design-system tests — syntax highlight defaults
 * (design-direction-1.0.0.md §6.4, §8 fase 2).
 *
 * The old defaults were the Material "Palenight" palette (keyword #C792EA
 * purple, annotation #82AAFF blue). Any caller that did not pass explicit
 * colours got purple/blue code. Defaults are now the NEXCODE tokens, and
 * no highlighted span in a real sample may be saturated blue/purple.
 */
class SyntaxHighlighterDesignTest {

    @Test fun `defaults are the Nexcode tokens`() {
        val defaults = HighlightColors()
        assertEquals(NexcodeArgb.CodeKeyword, defaults.keyword)
        assertEquals(NexcodeArgb.CodeString, defaults.string)
        assertEquals(NexcodeArgb.CodeComment, defaults.comment)
        assertEquals(NexcodeArgb.CodeNumber, defaults.number)
        assertEquals(NexcodeArgb.CodeAnnotation, defaults.annotation)
        assertEquals(NexcodeArgb.TextPrimary, defaults.plain)
    }

    @Test fun `no default is saturated blue or purple`() {
        val defaults = HighlightColors()
        listOf(
            defaults.keyword, defaults.string, defaults.comment,
            defaults.number, defaults.annotation, defaults.plain
        ).forEach { argb ->
            assertFalse(
                "Highlight default ${argb.toString(16)} is saturated blue/purple",
                NexcodeContrast.isSaturatedBlueOrPurple(argb)
            )
        }
    }

    @Test fun `highlighting with defaults colours keywords with the token green`() {
        val highlighted = SyntaxHighlighter.highlight(
            "fun main() {\n    // comment\n    val s = \"text\"\n    val n = 42\n}",
            Language.KOTLIN
        )
        val keywordSpans = highlighted.spanStyles.filter {
            it.item.color == Color(NexcodeArgb.CodeKeyword)
        }
        assertTrue("expected a keyword span in the sample", keywordSpans.isNotEmpty())
        val commentSpans = highlighted.spanStyles.filter {
            it.item.color == Color(NexcodeArgb.CodeComment)
        }
        assertTrue("expected a comment span in the sample", commentSpans.isNotEmpty())
        val stringSpans = highlighted.spanStyles.filter {
            it.item.color == Color(NexcodeArgb.CodeString)
        }
        assertTrue("expected a string span in the sample", stringSpans.isNotEmpty())
    }

    @Test fun `no span in a highlighted sample is saturated blue or purple`() {
        val sample = "fun f(x: Int): String {\n    @Deprecated(\"old\")\n    return \"v\" + x.toString() // 42\n}"
        val highlighted = SyntaxHighlighter.highlight(sample, Language.KOTLIN)
        highlighted.spanStyles.forEach { span ->
            val argb = span.item.color.value.toLong()
            assertFalse(
                "span '${sample.substring(span.start, span.end)}' is saturated blue/purple",
                NexcodeContrast.isSaturatedBlueOrPurple(argb)
            )
        }
    }
}
