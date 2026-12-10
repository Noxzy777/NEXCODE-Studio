package com.x4r.nexcode.core.palette

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPaletteTest {
    private val commands = CommandPalette.allCommands(hasWorkspace = true, hasOpenFile = true, hasProvider = false)

    @Test fun `empty query returns everything in registry order`() {
        assertEquals(commands, CommandPalette.filter(commands, ""))
    }

    @Test fun `title prefix ranks first`() {
        val results = CommandPalette.filter(commands, "salv")
        assertEquals("save", results.first().id)
    }

    @Test fun `search matches hint text too`() {
        val results = CommandPalette.filter(commands, "saf")
        assertTrue(results.any { it.id == "open-workspace" })
    }

    @Test fun `no match returns empty`() {
        assertTrue(CommandPalette.filter(commands, "zzzqqq").isEmpty())
    }

    @Test fun `APK inspector command is always discoverable`() {
        assertTrue(commands.any { it.id == "open-apk-inspector" })
    }

    @Test fun `build command appears only when a workspace is open`() {
        val without = CommandPalette.allCommands(false, false, false)
        val with = CommandPalette.allCommands(true, false, false)
        assertTrue(without.none { it.id == "build-project" })
        assertTrue(with.any { it.id == "build-project" })
    }

    @Test fun `provider-gated commands appear only with a provider`() {
        val without = CommandPalette.allCommands(true, true, false)
        val with = CommandPalette.allCommands(true, true, true)
        assertTrue(without.none { it.id == "agent-plan" })
        assertTrue(with.any { it.id == "agent-plan" })
    }

    @Test fun `file commands appear only with an open file`() {
        val without = CommandPalette.allCommands(true, false, false)
        assertTrue(without.none { it.id == "explain" })
    }
}
