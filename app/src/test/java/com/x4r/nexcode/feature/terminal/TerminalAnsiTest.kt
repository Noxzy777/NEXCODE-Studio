package com.x4r.nexcode.feature.terminal

import com.x4r.nexcode.ui.theme.NexcodeArgb
import com.x4r.nexcode.ui.theme.NexcodeContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design-system tests — terminal colours (design-direction-1.0.0.md §6.4).
 *
 * The 16-colour ANSI palette is remapped to the NEXCODE identity: ANSI blue
 * (4/12) and magenta (5/13) become desaturated sage green / green-cyan —
 * no entry may read as blue or purple. The emulator's OSC 10/11 defaults
 * are the terminal tokens, not the old Material grey-violet.
 */
class TerminalAnsiTest {

    @Test fun `palette has exactly 16 entries`() {
        assertEquals(16, TerminalAnsi.COLORS.size)
    }

    @Test fun `colorFor resolves every index and falls back to the default foreground`() {
        TerminalAnsi.COLORS.indices.forEach { index ->
            assertEquals(TerminalAnsi.COLORS[index], TerminalAnsi.colorFor(index))
        }
        assertEquals(NexcodeArgb.TerminalFg, TerminalAnsi.colorFor(-1))
        assertEquals(NexcodeArgb.TerminalFg, TerminalAnsi.colorFor(16))
        assertEquals(NexcodeArgb.TerminalFg, TerminalAnsi.colorFor(255))
    }

    @Test fun `no ANSI entry is saturated blue or purple`() {
        TerminalAnsi.COLORS.forEachIndexed { index, argb ->
            assertFalse(
                "ANSI $index is saturated blue/purple: ${argb.toString(16)}",
                NexcodeContrast.isSaturatedBlueOrPurple(argb)
            )
        }
    }

    @Test fun `ANSI blue and magenta are remapped to green, not blue or purple`() {
        assertEquals(NexcodeArgb.CodeKeyword, TerminalAnsi.COLORS[5]) // magenta -> sage green
        assertEquals(NexcodeArgb.CodeString, TerminalAnsi.COLORS[13]) // bright magenta -> pale sage
        assertEquals(0xFF6E8F86, TerminalAnsi.COLORS[4]) // blue -> dark desaturated green-cyan
        assertEquals(0xFFA8CFC2, TerminalAnsi.COLORS[12]) // bright blue -> pale green-cyan
        assertFalse(NexcodeContrast.isSaturatedBlueOrPurple(TerminalAnsi.COLORS[4]))
        assertFalse(NexcodeContrast.isSaturatedBlueOrPurple(TerminalAnsi.COLORS[12]))
    }

    @Test fun `red stays terracotta and yellow stays ocre`() {
        assertEquals(NexcodeArgb.Error, TerminalAnsi.COLORS[1])
        assertEquals(NexcodeArgb.Warning, TerminalAnsi.COLORS[3])
        assertEquals(NexcodeArgb.TerminalFg, TerminalAnsi.COLORS[7])
        assertEquals(NexcodeArgb.TextPrimary, TerminalAnsi.COLORS[15])
        assertEquals(NexcodeArgb.Brand, TerminalAnsi.COLORS[10]) // bright green = brand emerald
    }

    @Test fun `emulator OSC defaults are the terminal tokens`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        assertEquals(0xC9D1C9, emulator.defaultForegroundRgb)
        assertEquals(0x0C0E11, emulator.defaultBackgroundRgb)
        // The emulator answers OSC 10/11 as 0xRRGGBB (no alpha channel);
        // compare against the RGB part of the tokens.
        assertEquals((NexcodeArgb.TerminalFg and 0xFFFFFF).toInt(), emulator.defaultForegroundRgb)
        assertEquals((NexcodeArgb.TerminalBg and 0xFFFFFF).toInt(), emulator.defaultBackgroundRgb)
    }
}
