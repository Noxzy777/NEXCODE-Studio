package com.x4r.nexcode.core.repomap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoMapTest {

    private val mainKt = """
        package com.x4r.nexcode

        class MainActivity : ComponentActivity() {
            override fun onCreate(savedInstanceState: Bundle?) {
            }
        }

        fun helper(name: String): String = name
        private val version = "0.2.0"
    """.trimIndent()

    @Test fun `extracts kotlin class fun and val symbols`() {
        val symbols = RepoSymbolExtractor.extract("MainActivity.kt", mainKt)
        assertTrue(symbols.any { it.name == "MainActivity" && it.kind.contains("class") })
        assertTrue(symbols.any { it.name == "helper" })
        assertTrue(symbols.any { it.name == "version" })
    }

    @Test fun `extracts python defs`() {
        val symbols = RepoSymbolExtractor.extract("app.py", "class Server:\n    def start(self):\n        pass\n")
        assertTrue(symbols.any { it.name == "Server" })
        assertTrue(symbols.any { it.name == "start" })
    }

    @Test fun `unknown extensions yield no symbols`() {
        assertTrue(RepoSymbolExtractor.extract("notes.txt", "hello").isEmpty())
    }

    @Test fun `generator tiers shrink under a small budget`() {
        val entries = listOf(
            FileEntry("a/Main.kt", RepoSymbolExtractor.extract("a/Main.kt", mainKt)),
            FileEntry("b/Other.kt", RepoSymbolExtractor.extract("b/Other.kt", "class Other {\n fun run() {}\n}\n"))
        )
        val full = RepoMapGenerator.generate(entries, maxChars = 10_000)
        assertTrue(full.contains("MainActivity"))
        val tiny = RepoMapGenerator.generate(entries, maxChars = 30)
        assertTrue(tiny.length <= 40) // tier 3 fits (21 chars) and still names the files
        assertTrue(tiny.contains("Main.kt"))
    }

    @Test fun `cache finds usages of a symbol`() {
        val files = mapOf(
            "Main.kt" to mainKt,
            "Other.kt" to "fun useIt() {\n    helper(\"x\")\n}\n"
        )
        val cache = RepoMapCache { files }
        val usages = cache.findUsages("helper")
        assertEquals(2, usages.size) // definition + call site
        assertTrue(usages.any { it.relPath == "Other.kt" && it.line == 2 })
    }

    @Test fun `cache findSymbol returns definition sites`() {
        val cache = RepoMapCache { mapOf("Main.kt" to mainKt) }
        val found = cache.findSymbol("MainActivity")
        assertEquals(1, found.size)
        assertEquals("Main.kt", found[0].relPath)
    }
}
