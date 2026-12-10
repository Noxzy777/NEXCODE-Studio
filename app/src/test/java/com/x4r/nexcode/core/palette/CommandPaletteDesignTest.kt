package com.x4r.nexcode.core.palette

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design-system tests — command palette navigation
 * (design-direction-1.0.0.md §5.2/§7.3).
 *
 * The 1.0.0 destinations (AI Control Center, NEXCODEX / MCP, trocar modelo)
 * must be reachable from the palette; every registered command has an
 * executor in NexcodeApp (ids are asserted here, wiring is asserted by the
 * app shell's when-branch over the same ids).
 */
class CommandPaletteDesignTest {

    private val all = CommandPalette.allCommands(
        hasWorkspace = true, hasOpenFile = true, hasProvider = true
    )

    @Test fun `new 1_0_0 destinations are in the palette`() {
        val ids = all.map { it.id }
        assertTrue(ids.contains("ai-control-center"))
        assertTrue(ids.contains("mcp"))
        assertTrue(ids.contains("switch-model"))
        assertTrue(ids.contains("connect-provider"))
        assertTrue(ids.contains("build-project"))
        assertTrue(ids.contains("settings"))
    }

    @Test fun `command ids are unique`() {
        val ids = all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun `every command has a title, hint and category`() {
        all.forEach { command ->
            assertTrue("command ${command.id} has no title", command.title.isNotBlank())
            assertTrue("command ${command.id} has no hint", command.hint.isNotBlank())
            assertTrue("command ${command.id} has no category", command.category.isNotBlank())
        }
    }

    @Test fun `filter finds the AI Control Center by query`() {
        val found = CommandPalette.filter(all, "control")
        assertTrue(found.any { it.id == "ai-control-center" })
        val mcp = CommandPalette.filter(all, "mcp")
        assertTrue(mcp.any { it.id == "mcp" })
        val model = CommandPalette.filter(all, "modelo")
        assertTrue(model.any { it.id == "switch-model" })
    }
}
