package com.x4r.nexcode.core.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutocompleteTest {

    @Test
    fun prefixFiltersKeywordsFirst() {
        val suggestions = Autocomplete.suggest("va", "val value = 1", "kotlin")
        assertTrue("keyword 'val' should be suggested", "val" in suggestions)
        assertTrue("keyword 'var' should be suggested", "var" in suggestions)
        assertTrue("identifier 'value' should be suggested", "value" in suggestions)
        assertTrue(
            "keywords come before file identifiers",
            suggestions.indexOf("val") < suggestions.indexOf("value")
        )
        assertTrue("all suggestions start with prefix", suggestions.all { it.startsWith("va") })
    }

    @Test
    fun matchingIsCaseInsensitive() {
        val suggestions = Autocomplete.suggest("VA", "val value", "kotlin")
        assertTrue("val matches VA", "val" in suggestions)
        val mixed = Autocomplete.suggest("VaL", "val value", "kotlin")
        assertEquals(listOf("val", "value"), mixed)
    }

    @Test
    fun identifiersAreDeduplicatedAndCappedAtTwelve() {
        val file = (1..30).joinToString(" ") { "myVariable$it" } + " myVariable1 myVariable1"
        val suggestions = Autocomplete.suggest("my", file, "kotlin")
        assertEquals("max 12 suggestions", 12, suggestions.size)
        assertEquals("no duplicates", suggestions.size, suggestions.distinct().size)
        assertTrue("all start with prefix", suggestions.all { it.startsWith("my") })
    }

    @Test
    fun shortWordsAndEmptyPrefixGiveNothing() {
        val suggestions = Autocomplete.suggest("ab", "ab abc abcd", "kotlin")
        assertTrue("2-letter words are not identifiers", "ab" !in suggestions)
        assertTrue("3-letter word is suggested", "abc" in suggestions)
        assertTrue("empty prefix returns nothing", Autocomplete.suggest("", "val x", "kotlin").isEmpty())
    }

    @Test
    fun currentWordExtractsWordBeforeCursor() {
        assertEquals("val", Autocomplete.currentWord("fun val", 7))
        assertEquals("myVar", Autocomplete.currentWord("val myVar = 1", 9))
        assertEquals("", Autocomplete.currentWord("val ", 4))
        assertEquals("", Autocomplete.currentWord("", 0))
        assertEquals("abc", Autocomplete.currentWord("abc", 99)) // cursor clamped
        assertEquals("b", Autocomplete.currentWord("a+b", 3))
    }

    @Test
    fun unknownLanguageStillSuggestsFileIdentifiers() {
        val suggestions = Autocomplete.suggest("use", "userName userData", "unknown-lang")
        assertEquals(listOf("userName", "userData"), suggestions)
        assertTrue(Autocomplete.suggest("fun", "nothing here", "unknown-lang").isEmpty())
    }
}
