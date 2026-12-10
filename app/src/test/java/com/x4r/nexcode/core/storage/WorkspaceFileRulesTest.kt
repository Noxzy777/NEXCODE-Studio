package com.x4r.nexcode.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileRulesTest {
    @Test
    fun trimsValidFileName() {
        assertEquals("MainActivity.kt", WorkspaceFileRules.validateName("  MainActivity.kt  "))
    }

    @Test
    fun rejectsEmptyName() {
        val error = runCatching { WorkspaceFileRules.validateName("   ") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun rejectsPathTraversalAndSeparators() {
        listOf("..", ".", "../outside.txt", "folder/file.kt", "folder\\file.kt").forEach { name ->
            assertTrue("Expected '$name' to be rejected", runCatching { WorkspaceFileRules.validateName(name) }.isFailure)
        }
    }

    @Test
    fun rejectsVeryLongNames() {
        assertTrue(runCatching { WorkspaceFileRules.validateName("a".repeat(181)) }.isFailure)
    }

    @Test
    fun recognizesCommonDeveloperTextFiles() {
        listOf("Main.kt", "build.gradle.kts", "AndroidManifest.xml", "config.json", "README.md", ".gitignore").forEach {
            assertTrue("Expected $it to be editable", WorkspaceFileRules.isEditableText(it, null))
        }
    }

    @Test
    fun doesNotTreatCommonBinaryExtensionsAsText() {
        listOf("app.apk", "image.png", "database.db", "archive.zip").forEach {
            assertFalse("Expected $it not to be editable", WorkspaceFileRules.isEditableText(it, "application/octet-stream"))
        }
    }

    @Test
    fun acceptsTextMimeTypesWithoutKnownExtension() {
        assertTrue(WorkspaceFileRules.isEditableText("notes.unknown", "text/plain"))
    }

    @Test
    fun recognizesDotFilesAndExtensionlessDeveloperFiles() {
        listOf(".gitignore", ".editorconfig", "Makefile", "Dockerfile", "LICENSE", "gradlew").forEach {
            assertTrue("Expected $it to be editable", WorkspaceFileRules.isEditableText(it, null))
        }
    }

    @Test
    fun sha256IsStableAndChangesWithContent() {
        val first = WorkspaceFileRules.sha256("hello")
        val same = WorkspaceFileRules.sha256("hello".toByteArray())
        val changed = WorkspaceFileRules.sha256("hello!")
        assertEquals(first, same)
        assertFalse(first == changed)
        assertEquals(64, first.length)
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            first
        )
    }

    @Test
    fun rejectsControlCharactersInNames() {
        listOf("hello\nworld", "bad\u0000name", "tab\there").forEach { name ->
            assertTrue("Expected control character in '$name' to be rejected", runCatching {
                WorkspaceFileRules.validateName(name)
            }.isFailure)
        }
    }

    @Test
    fun recognizesEnvironmentVariantFiles() {
        assertTrue(WorkspaceFileRules.isEditableText(".env.local", null))
        assertTrue(WorkspaceFileRules.isEditableText(".env.production", null))
    }

    @Test
    fun binaryExtensionWinsOverMisleadingTextMimeType() {
        assertFalse(WorkspaceFileRules.isEditableText("image.png", "text/plain"))
    }
}
