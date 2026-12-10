package com.x4r.nexcode.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AgentResponseParserTest {
    @Test fun `extracts plan text and fenced multi file diff`() {
        val response = """Plano:
1. Atualizar repositório.
2. Adicionar teste.

```diff
--- a/src/A.kt
+++ b/src/A.kt
@@ -1 +1 @@
-old
+new
--- /dev/null
+++ b/src/B.kt
@@ -0,0 +1 @@
+hello
```
"""
        val parsed = AgentResponseParser.parse(response)
        assertEquals("Plano:\n1. Atualizar repositório.\n2. Adicionar teste.", parsed?.planSummary)
        assertNotNull(parsed?.unifiedDiff)
        assertEquals(2, parsed?.fileSectionCount)
    }

    @Test fun `skips an earlier non diff code block`() {
        val response = """Plano em etapas.
```text
não é patch
```
```diff
--- a/src/Main.kt
+++ b/src/Main.kt
@@ -1 +1 @@
-old
+new
```
"""
        val parsed = AgentResponseParser.parse(response)
        assertEquals("Plano em etapas.\n```text\nnão é patch\n```", parsed?.planSummary)
        assertNotNull(parsed?.unifiedDiff)
    }

    @Test fun `rejects response with no diff`() {
        assertNull(AgentResponseParser.parse("Não encontrei uma alteração segura."))
    }

    @Test fun `bounds plan summary and diff size`() {
        val parsed = AgentResponseParser.parse("A".repeat(8_000) + "\n```diff\n--- a/A.kt\n+++ b/A.kt\n@@ -1 +1 @@\n-a\n+b\n```")
        assertEquals(4_000, parsed?.planSummary?.length)
    }
}
