package com.x4r.nexcode.feature.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEmulatorTest {

    @Test fun `plain text appears in the transcript`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        emulator.append("hello world\r\nsecond line\r\n")
        val transcript = emulator.transcriptText()
        assertTrue(transcript.contains("hello world"))
        assertTrue(transcript.contains("second line"))
    }

    @Test fun `newline moves the cursor to the next row`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        emulator.append("a\r\nb")
        assertEquals(1, emulator.cursorRow)
        assertEquals(1, emulator.cursorCol)
    }

    @Test fun `ansi clear screen empties the visible screen`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        emulator.append("hello")
        emulator.append("\u001b[2J")
        assertTrue(emulator.transcriptText().trim().isEmpty())
    }

    @Test fun `cursor positioning escape moves the cursor`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        emulator.append("\u001b[5;10H")
        assertEquals(4, emulator.cursorRow)
        assertEquals(9, emulator.cursorCol)
    }

    @Test fun `backspace erases the previous cell`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        emulator.append("ab\u0008c")
        assertTrue(emulator.transcriptText().contains("ac"))
    }

    @Test fun `resize keeps the text`() {
        val emulator = TerminalEmulator(24, 80, maxHistory = 100)
        emulator.append("hello")
        emulator.resize(10, 40)
        assertTrue(emulator.transcriptText().contains("hello"))
    }
}

class KeyEncoderTest {

    @Test fun `ctrl-c is byte 3`() {
        // assertEquals on ByteArray compares references; arrays need assertArrayEquals.
        assertArrayEquals(byteArrayOf(3), KeyEncoder.char('c'.code, KeyModifiers(ctrl = true)))
    }

    @Test fun `enter is carriage return`() {
        assertEquals("\r", KeyEncoder.keyText(TermKey.ENTER))
    }

    @Test fun `up arrow is the xterm sequence`() {
        assertEquals("\u001b[A", KeyEncoder.keyText(TermKey.UP))
    }

    @Test fun `bracketed paste wraps the text`() {
        val bytes = KeyEncoder.paste("echo hi", bracketed = true)
        assertEquals("\u001b[200~echo hi\u001b[201~", String(bytes, Charsets.UTF_8))
    }
}
