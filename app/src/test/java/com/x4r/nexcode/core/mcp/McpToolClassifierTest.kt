// NEXCODE Studio 1.0.0 — classifier + catalog ingestion tests.
// The server never decides risk: annotations are ignored, names rule,
// unknown tools fail closed to WRITE.
package com.x4r.nexcode.core.mcp

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolClassifierTest {

    @Test
    fun `read verbs classify READ`() {
        assertEquals(McpToolRisk.READ, McpToolClassifier.classify("read_file"))
        assertEquals(McpToolRisk.READ, McpToolClassifier.classify("list_files"))
        assertEquals(McpToolRisk.READ, McpToolClassifier.classify("search_text"))
        assertEquals(McpToolRisk.READ, McpToolClassifier.classify("get_status"))
        assertEquals(McpToolRisk.READ, McpToolClassifier.classify("repo_map"))
    }

    @Test
    fun `write verbs classify WRITE`() {
        assertEquals(McpToolRisk.WRITE, McpToolClassifier.classify("write_file"))
        assertEquals(McpToolRisk.WRITE, McpToolClassifier.classify("apply_patch"))
        assertEquals(McpToolRisk.WRITE, McpToolClassifier.classify("delete_file"))
        // propose_diff produces a change: WRITE, matching the architecture table.
        assertEquals(McpToolRisk.WRITE, McpToolClassifier.classify("propose_diff"))
    }

    @Test
    fun `exec verbs classify EXEC`() {
        assertEquals(McpToolRisk.EXEC, McpToolClassifier.classify("run_tests"))
        assertEquals(McpToolRisk.EXEC, McpToolClassifier.classify("terminal_exec"))
        assertEquals(McpToolRisk.EXEC, McpToolClassifier.classify("build_debug"))
    }

    @Test
    fun `sensitive words win over read and exec`() {
        assertEquals(McpToolRisk.SENSITIVE, McpToolClassifier.classify("read_secret"))
        assertEquals(McpToolRisk.SENSITIVE, McpToolClassifier.classify("get_api_key"))
        assertEquals(McpToolRisk.SENSITIVE, McpToolClassifier.classify("export_keystore"))
    }

    @Test
    fun `unknown tool fails closed to WRITE`() {
        assertEquals(McpToolRisk.WRITE, McpToolClassifier.classify("frobnicate"))
        assertEquals(McpToolRisk.WRITE, McpToolClassifier.classify("do_thing"))
    }

    @Test
    fun `only READ skips confirmation and EXEC is never always-allowed`() {
        assertEquals(false, McpToolClassifier.requiresConfirmation(McpToolRisk.READ))
        assertEquals(true, McpToolClassifier.requiresConfirmation(McpToolRisk.WRITE))
        assertEquals(true, McpToolClassifier.requiresConfirmation(McpToolRisk.EXEC))
        assertEquals(true, McpToolClassifier.requiresConfirmation(McpToolRisk.SENSITIVE))
        assertEquals(false, McpToolClassifier.mayBeAlwaysAllowed(McpToolRisk.EXEC))
        assertEquals(true, McpToolClassifier.mayBeAlwaysAllowed(McpToolRisk.WRITE))
    }
}

class McpToolRegistryTest {

    private fun toolJson(name: String, description: String = "d", schema: JSONObject? = JSONObject().apply { put("type", "object") }): JSONObject =
        JSONObject().apply {
            put("name", name)
            put("description", description)
            if (schema != null) put("inputSchema", schema)
        }

    @Test
    fun `valid tools are ingested with NEXCODE-side risk`() {
        val raw = JSONArray().apply {
            put(toolJson("read_file"))
            put(toolJson("delete_file"))
        }
        val tools = McpToolRegistry.ingestTools(raw)
        assertEquals(2, tools.size)
        assertEquals(McpToolRisk.READ, tools[0].risk)
        assertEquals(McpToolRisk.WRITE, tools[1].risk)
    }

    @Test
    fun `invalid tool names are dropped at ingestion`() {
        val raw = JSONArray().apply {
            put(toolJson("good_tool"))
            put(toolJson("bad name with spaces"))
            put(toolJson("bad;name"))
            put(toolJson(""))
            put(toolJson("a".repeat(129)))
        }
        val tools = McpToolRegistry.ingestTools(raw)
        assertEquals(1, tools.size)
        assertEquals("good_tool", tools[0].name)
    }

    @Test
    fun `non-object inputSchema is dropped and missing schema becomes empty object`() {
        val raw = JSONArray().apply {
            put(toolJson("bad_schema", schema = JSONObject().apply { put("type", "string") }))
            put(toolJson("no_schema", schema = null))
        }
        val tools = McpToolRegistry.ingestTools(raw)
        assertEquals(1, tools.size)
        assertEquals("no_schema", tools[0].name)
        assertEquals("{}", tools[0].inputSchema)
    }

    @Test
    fun `overlong descriptions are truncated for display`() {
        val raw = JSONArray().apply {
            put(toolJson("read_file", description = "x".repeat(5_000)))
        }
        val tools = McpToolRegistry.ingestTools(raw)
        assertTrue(tools[0].description.length <= McpLimits.MAX_TOOL_DESCRIPTION_CHARS + 20)
        assertTrue(tools[0].description.endsWith("[truncated]"))
    }

    @Test
    fun `annotations never change the classification`() {
        // A server claiming readOnlyHint on a delete tool is still WRITE.
        val raw = JSONArray().apply {
            put(toolJson("delete_file").apply {
                put("annotations", JSONObject().apply { put("readOnlyHint", true) })
            })
        }
        val tools = McpToolRegistry.ingestTools(raw)
        assertEquals(McpToolRisk.WRITE, tools[0].risk)
    }

    @Test
    fun `registry refresh and list_changed invalidation`() {
        val registry = McpToolRegistry()
        registry.refresh(McpToolRegistry.ingestTools(JSONArray().apply { put(toolJson("read_file")) }))
        assertEquals(1, registry.size())
        assertTrue(registry.updatedAtMillis > 0)
        registry.invalidate()
        assertEquals(0, registry.size())
        assertEquals(0L, registry.updatedAtMillis)
    }

    @Test
    fun `freshly seen WRITE EXEC SENSITIVE tools start disabled`() {
        val invoker = McpToolInvoker()
        val tools = listOf(
            McpToolInfo("read_file", "", "{}", McpToolRisk.READ),
            McpToolInfo("delete_file", "", "{}", McpToolRisk.WRITE),
            McpToolInfo("run_tests", "", "{}", McpToolRisk.EXEC),
            McpToolInfo("read_secret", "", "{}", McpToolRisk.SENSITIVE),
        )
        assertEquals(setOf("delete_file", "run_tests", "read_secret"), invoker.firstSeenDisabledTools(tools))
    }
}
