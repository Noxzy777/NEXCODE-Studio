package com.x4r.nexcode.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWorkspaceContextTest {
    private fun file(path: String, content: String) = AgentWorkspaceFileSnapshot(
        path = path,
        documentId = "doc:$path",
        parentDocumentId = "root",
        content = content,
        sha256 = "hash:$path",
        lastModifiedMillis = 1L,
        sizeBytes = content.toByteArray().size.toLong(),
        canWrite = true,
        canDelete = true
    )

    @Test fun `duplicate basenames keep distinct workspace relative paths`() {
        val result = AgentWorkspaceContextBuilder.build(
            listOf(file("src/Main.kt", "one"), file("test/Main.kt", "two")),
            activePath = null,
            maxChars = 1_000
        )
        assertEquals(2, result.includedFiles)
        assertTrue(result.text.contains("src/Main.kt"))
        assertTrue(result.text.contains("test/Main.kt"))
    }

    @Test fun `active file is prioritized within strict context budget`() {
        val files = listOf(file("a/First.kt", "A".repeat(500)), file("z/Active.kt", "ACTIVE"))
        val result = AgentWorkspaceContextBuilder.build(files, activePath = "z/Active.kt", maxChars = 100)
        assertTrue(result.text.contains("z/Active.kt"))
        assertTrue(result.text.length <= 100)
        assertTrue(result.omittedFiles > 0)
    }

    @Test fun `path validation rejects traversal absolute and windows separators`() {
        listOf("../secret", "/etc/passwd", "src/../../x", "src\\Main.kt", "src//Main.kt", "./Main.kt")
            .forEach { assertFalse("must reject $it", AgentWorkspacePath.isSafeRelativePath(it)) }
        assertTrue(AgentWorkspacePath.isSafeRelativePath("app/src/Main File.kt"))
    }

    @Test fun `credential files are omitted and redacted files are not writable by the agent`() {
        val files = listOf(
            file(".env", "API_KEY=do-not-send"),
            file("config/credentials.json", "{\"token\":\"private\"}"),
            file("src/Settings.kt", "const val API_KEY = \"short-value\""),
            file("src/Main.kt", "class Main")
        )
        val result = AgentWorkspaceContextBuilder.build(files, activePath = null, maxChars = 2_000)
        assertFalse(result.text.contains("do-not-send"))
        assertFalse(result.text.contains("private"))
        assertFalse(result.text.contains("short-value"))
        assertTrue(result.text.contains("[redacted]"))
        assertTrue("src/Settings.kt" in result.includedPaths)
        assertFalse("src/Settings.kt" in result.modifiablePaths)
        assertFalse(".env" in result.includedPaths)
        assertTrue("src/Main.kt" in result.modifiablePaths)
    }

    @Test fun `sensitive credential stores never enter provider context`() {
        listOf(
            ".aws/credentials",
            ".docker/config.json",
            ".kube/config",
            "keys/id_rsa",
            "signing/release.p8",
            "config/team.env"
        ).forEach { path ->
            assertTrue("must exclude $path", AgentWorkspaceContextBuilder.isSensitiveFile(path))
        }
    }

    @Test fun `excluded build and vendor folders are recognized`() {
        listOf(".git", "build", "node_modules", ".gradle", "vendor")
            .forEach { assertTrue(AgentWorkspaceContextBuilder.isExcludedDirectory(it)) }
        assertFalse(AgentWorkspaceContextBuilder.isExcludedDirectory("src"))
    }
}
