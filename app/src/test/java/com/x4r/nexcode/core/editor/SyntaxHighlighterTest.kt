package com.x4r.nexcode.core.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyntaxHighlighterTest {

    private val colors = HighlightColors(
        keyword = 0xFF111111,
        string = 0xFF222222,
        comment = 0xFF333333,
        number = 0xFF444444,
        annotation = 0xFF555555,
        plain = 0xFF666666
    )

    /** True when [offset] in [result] is covered by a span of [argb]. */
    private fun hasColor(result: AnnotatedString, offset: Int, argb: Long): Boolean {
        val expected = Color(argb)
        return result.spanStyles.any {
            it.start <= offset && offset < it.end && it.item.color == expected
        }
    }

    private fun hasNoSpan(result: AnnotatedString, offset: Int): Boolean =
        result.spanStyles.none { it.start <= offset && offset < it.end }

    @Test
    fun kotlinKeywordsStringsAndCommentsGetCorrectSpans() {
        val code = "fun main() { val greeting = \"hello\" // say hi\n}"
        val result = SyntaxHighlighter.highlight(code, Language.KOTLIN, colors)
        assertEquals(code, result.text)
        assertTrue("fun should be keyword", hasColor(result, 0, colors.keyword))
        assertTrue("val should be keyword", hasColor(result, code.indexOf("val"), colors.keyword))
        assertTrue(
            "string content should be string",
            hasColor(result, code.indexOf("hello"), colors.string)
        )
        assertTrue(
            "comment should be comment",
            hasColor(result, code.indexOf("say hi"), colors.comment)
        )
        assertTrue(
            "identifier 'main' should have no span",
            hasNoSpan(result, code.indexOf("main"))
        )
    }

    @Test
    fun kotlinBlockCommentAndUnterminatedStringAreGraceful() {
        val code = "/* multi\nline */ val x = \"unterminated"
        val result = SyntaxHighlighter.highlight(code, Language.KOTLIN, colors)
        assertEquals(code, result.text)
        assertTrue("block comment start", hasColor(result, 0, colors.comment))
        assertTrue("block comment middle", hasColor(result, 5, colors.comment))
        assertTrue("val after comment is keyword", hasColor(result, code.indexOf("val"), colors.keyword))
        assertTrue(
            "unterminated string runs to end of file",
            hasColor(result, code.length - 1, colors.string)
        )
    }

    @Test
    fun numbersAnnotationsAndCharLiteralsAreHighlighted() {
        val code = "@Deprecated fun f(): Char { return 'a' + 42 + 0xFF }"
        val result = SyntaxHighlighter.highlight(code, Language.KOTLIN, colors)
        assertTrue("annotation", hasColor(result, 0, colors.annotation))
        assertTrue("char literal", hasColor(result, code.indexOf("'a'"), colors.string))
        assertTrue("decimal number", hasColor(result, code.indexOf("42"), colors.number))
        assertTrue("hex number", hasColor(result, code.indexOf("0xFF"), colors.number))
        assertTrue("keyword return", hasColor(result, code.indexOf("return"), colors.keyword))
    }

    @Test
    fun escapedQuotesDoNotEndStringEarly() {
        val code = "val s = \"a \\\"b\\\" c\" val t = 1"
        val result = SyntaxHighlighter.highlight(code, Language.KOTLIN, colors)
        // The second `val` (after the closing quote) must still be a keyword.
        val secondVal = code.indexOf("val", code.indexOf("val") + 1)
        assertTrue("escaped quote stays inside string", hasColor(result, code.indexOf("b"), colors.string))
        assertTrue("val after string is keyword", hasColor(result, secondVal, colors.keyword))
    }

    @Test
    fun jsonKeysValuesAndBooleans() {
        val json = "{\"name\": \"nex\", \"count\": 3, \"ok\": true}"
        val result = SyntaxHighlighter.highlight(json, Language.JSON, colors)
        assertTrue("key is keyword colour", hasColor(result, json.indexOf("name"), colors.keyword))
        assertTrue("string value", hasColor(result, json.indexOf("nex"), colors.string))
        assertTrue("number value", hasColor(result, json.indexOf("3"), colors.number))
        assertTrue("boolean", hasColor(result, json.indexOf("true"), colors.keyword))
    }

    @Test
    fun xmlTagsAttributesAndComments() {
        val xml = "<!-- note --><TextView android:text=\"hi\" />"
        val result = SyntaxHighlighter.highlight(xml, Language.XML, colors)
        assertTrue("xml comment", hasColor(result, 2, colors.comment))
        assertTrue("tag name", hasColor(result, xml.indexOf("TextView"), colors.keyword))
        assertTrue(
            "attribute name",
            hasColor(result, xml.indexOf("android:text"), colors.annotation)
        )
        assertTrue("attribute value", hasColor(result, xml.indexOf("hi"), colors.string))
    }

    @Test
    fun shellCommentsAndKeywords() {
        val sh = "# comment\nif [ -f x ]; then echo \"done\"; fi"
        val result = SyntaxHighlighter.highlight(sh, Language.SHELL, colors)
        assertTrue("shell comment", hasColor(result, 0, colors.comment))
        assertTrue("if keyword", hasColor(result, sh.indexOf("if"), colors.keyword))
        assertTrue("string", hasColor(result, sh.indexOf("done"), colors.string))
        assertTrue("fi keyword", hasColor(result, sh.lastIndexOf("fi"), colors.keyword))
    }

    @Test
    fun plainLanguageProducesNoSpansAndEmptyTextIsSafe() {
        val result = SyntaxHighlighter.highlight("fun val \"x\" // c", Language.PLAIN, colors)
        assertTrue("plain text has no spans", result.spanStyles.isEmpty())
        assertEquals("", SyntaxHighlighter.highlight("", Language.KOTLIN, colors).text)
    }

    @Test
    fun languageForFileNameMapsCommonExtensions() {
        assertEquals(Language.KOTLIN, SyntaxHighlighter.languageForFileName("MainActivity.kt"))
        assertEquals(Language.GRADLE, SyntaxHighlighter.languageForFileName("app/build.gradle.kts"))
        assertEquals(Language.JAVA, SyntaxHighlighter.languageForFileName("Foo.java"))
        assertEquals(Language.XML, SyntaxHighlighter.languageForFileName("layout.xml"))
        assertEquals(Language.JSON, SyntaxHighlighter.languageForFileName("config.json"))
        assertEquals(Language.MARKDOWN, SyntaxHighlighter.languageForFileName("README.md"))
        assertEquals(Language.SHELL, SyntaxHighlighter.languageForFileName("run.sh"))
        assertEquals(Language.PLAIN, SyntaxHighlighter.languageForFileName("notes.xyz"))
    }

    @Test
    fun stringInsideCommentIsNotAString() {
        val code = "// \"not a string\"\nval s = \"real\""
        val result = SyntaxHighlighter.highlight(code, Language.KOTLIN, colors)
        assertTrue("quoted text in comment stays comment", hasColor(result, code.indexOf("not a"), colors.comment))
        assertTrue("real string is string", hasColor(result, code.indexOf("real"), colors.string))
    }
}
