package com.x4r.nexcode.feature.terminal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Regression tests for the 0.9.9 terminal hardening (EQUIPE B):
 * M-10 (session limit), M-15 (pipe process-tree kill), L-14 (secret
 * redaction at display), L-24 (exact pipe environment).
 *
 * JVM notes, documented: on the JVM host Pty is unavailable, so every
 * session here runs on the PIPE backend — the tests assert that. The pipe
 * reader thread calls `scope.launch(Dispatchers.Main)`, which throws on the
 * JVM (no Android Main dispatcher); the line is appended to the buffer
 * BEFORE that launch, so single-line output tests still see their line.
 * Tests therefore assert on one output line per session and poll the
 * snapshot directly, never relying on the publish path.
 */
class TerminalHardeningTest {

    private fun manager(cwd: File): TerminalManager =
        TerminalManager(CoroutineScope(Dispatchers.Unconfined), cwd)

    private fun tempDir(): File = Files.createTempDirectory("nexcode-terminal").toFile()

    /** Polls the snapshot until a line matches, or the deadline passes. */
    private fun waitForLine(
        handle: TerminalSessionHandle,
        timeoutMs: Long = 5_000,
        predicate: (String) -> Boolean,
    ): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val found = handle.snapshotLines().firstOrNull(predicate)
            if (found != null) return found
            Thread.sleep(50)
        }
        return handle.snapshotLines().firstOrNull(predicate)
    }

    // ---- M-10: session limit ------------------------------------------------

    @Test fun `ninth simultaneous session is refused`() {
        val cwd = tempDir()
        val m = manager(cwd)
        val handles = mutableListOf<TerminalSessionHandle>()
        try {
            repeat(TerminalManager.MAX_SIMULTANEOUS_SESSIONS) { i ->
                handles += m.openCommandSession(
                    "/bin/sh", emptyList(), mapOf("TERM" to "dumb"), cwd, "limit-$i",
                )
            }
            assertEquals(8, TerminalManager.MAX_SIMULTANEOUS_SESSIONS)
            assertThrows(IllegalArgumentException::class.java) {
                m.openCommandSession("/bin/sh", emptyList(), mapOf("TERM" to "dumb"), cwd, "limit-9")
            }
        } finally {
            handles.forEach { m.closeSession(it.id) }
        }
    }

    // ---- L-24: exact pipe environment ---------------------------------------

    @Test fun `pipe child sees exactly the passed environment`() {
        val cwd = tempDir()
        val m = manager(cwd)
        // A host variable that is NOT in the passed env: the child must not
        // see it. Picked from the test JVM's own environment at runtime, so
        // the check adapts to whatever host runs the suite.
        val hostOnlyKey = System.getenv().keys.firstOrNull { it != "FOO" && it != "TERM" && it != "PATH" }
        val handle = m.openCommandSession(
            "/bin/sh", emptyList(),
            mapOf("FOO" to "bar", "TERM" to "xterm", "PATH" to "/bin:/usr/bin"),
            cwd, "env",
        )
        try {
            assertEquals(TerminalBackend.PIPE, handle.backend)
            val probe = if (hostOnlyKey != null) " HOSTVAR=\$$hostOnlyKey" else ""
            handle.write("echo \"FOO=\$FOO PATH=\$PATH TERM=\$TERM$probe\"\n")
            val line = waitForLine(handle) { it.contains("FOO=") }
            assertNotNull("no output line arrived", line)
            assertTrue("FOO must come from the passed env", line!!.contains("FOO=bar"))
            assertTrue("PATH must be exactly the passed value", line.contains("PATH=/bin:/usr/bin"))
            assertTrue("TERM must be the passed value", line.contains("TERM=xterm"))
            if (hostOnlyKey != null) {
                // HOSTVAR is the last token of the echo: if the host value
                // leaked, the line ends with HOSTVAR=<value> instead of
                // HOSTVAR=. (Checked on the segment, not on the whole line,
                // so a host value that happens to contain "bar" cannot
                // false-positive the assertion.)
                assertTrue(
                    "host env var $hostOnlyKey leaked into the child: $line",
                    line.trimEnd().endsWith("HOSTVAR="),
                )
            }
        } finally {
            m.closeSession(handle.id)
        }
    }

    @Test fun `pipe child defaults TERM to dumb when the caller sets none`() {
        val cwd = tempDir()
        val m = manager(cwd)
        val handle = m.openCommandSession(
            "/bin/sh", emptyList(), mapOf("FOO" to "bar"), cwd, "env-term",
        )
        try {
            assertEquals(TerminalBackend.PIPE, handle.backend)
            handle.write("echo \"TERM=\$TERM\"\n")
            val line = waitForLine(handle) { it.contains("TERM=") }
            assertNotNull("no output line arrived", line)
            assertTrue("expected TERM=dumb, got: $line", line!!.contains("TERM=dumb"))
        } finally {
            m.closeSession(handle.id)
        }
    }

    // ---- L-14: redaction at display -----------------------------------------

    @Test fun `secret in pipe output is redacted in the snapshot`() {
        val cwd = tempDir()
        val m = manager(cwd)
        val secret = "sk-" + "a".repeat(48)
        val handle = m.openCommandSession(
            "/bin/sh", emptyList(), mapOf("TERM" to "dumb"), cwd, "redact",
        )
        try {
            assertEquals(TerminalBackend.PIPE, handle.backend)
            handle.write("echo \"key=$secret\"\n")
            val line = waitForLine(handle) { it.contains("key=") }
            assertNotNull("no output line arrived", line)
            assertTrue("expected key=[redacted], got: $line", line!!.contains("key=[redacted]"))
            assertFalse("raw secret must not appear in the snapshot", handle.snapshotLines().any { it.contains(secret) })
        } finally {
            m.closeSession(handle.id)
        }
    }

    // ---- F-04 (1.0.0): failed pipe writes are reported ----------------------

    @Test fun `write to a dead pipe process is reported in the transcript`() {
        val cwd = tempDir()
        val m = manager(cwd)
        val handle = m.openCommandSession(
            "/bin/sh", listOf("-c", "exit 0"), mapOf("TERM" to "dumb"), cwd, "dead-write",
        )
        try {
            assertEquals(TerminalBackend.PIPE, handle.backend)
            val deadline = System.currentTimeMillis() + 5_000
            while (handle.running && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertFalse("the shell should have exited", handle.running)

            handle.write("echo hi\n")

            val line = waitForLine(handle) { it.contains("escrita falhou") }
            assertNotNull("a failed write must be reported in the transcript, not swallowed", line)
        } finally {
            m.closeSession(handle.id)
        }
    }

    // ---- M-15: pipe process-tree kill ---------------------------------------

    @Test fun `terminate kills the background grandchild, not just the shell`() {
        val cwd = tempDir()
        val m = manager(cwd)
        val handle = m.openCommandSession(
            "/bin/sh", emptyList(), mapOf("TERM" to "dumb"), cwd, "kill-tree",
        )
        try {
            assertEquals(TerminalBackend.PIPE, handle.backend)
            handle.write("sleep 60 &\n")
            handle.write("echo \$! > child.pid\n")
            val pidFile = File(cwd, "child.pid")
            val deadline = System.currentTimeMillis() + 5_000
            while (!pidFile.exists() && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertTrue("the shell never wrote the background pid", pidFile.exists())
            val childPid = pidFile.readText().trim().toInt()
            assertTrue("/proc/$childPid must exist before terminate", File("/proc/$childPid").exists())

            handle.terminate()

            val goneDeadline = System.currentTimeMillis() + 5_000
            while (File("/proc/$childPid").exists() && System.currentTimeMillis() < goneDeadline) {
                Thread.sleep(50)
            }
            assertFalse("background sleep $childPid survived terminate()", File("/proc/$childPid").exists())
            val shellDeadline = System.currentTimeMillis() + 5_000
            while (handle.running && System.currentTimeMillis() < shellDeadline) Thread.sleep(50)
            assertFalse("the shell itself survived terminate()", handle.running)
        } finally {
            m.closeSession(handle.id)
        }
    }
}
