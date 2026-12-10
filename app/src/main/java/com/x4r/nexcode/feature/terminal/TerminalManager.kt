package com.x4r.nexcode.feature.terminal

import android.system.OsConstants
import android.util.Log
import com.x4r.nexcode.core.tools.SecretRedactor
import com.x4r.nexcode.core.tools.pidOfProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Terminal session manager (Fase C).
 *
 * Two backends, chosen honestly at session open:
 * - PTY ([Pty.available]): a real pseudo-terminal — interactive programs
 *   (vim, top, htop) work, Ctrl+C sends SIGINT, resize sends SIGWINCH.
 * - Pipe fallback ([ProcessBuilder] + /system/bin/sh): a real shell with
 *   piped stdin/stdout, no TTY. Interactive full-screen programs do not
 *   work there; the UI labels the session "pipe (sem PTY)" so the user
 *   knows why.
 *
 * Nothing here fakes execution: if neither backend can start, openSession
 * reports the failure instead of showing a dead prompt.
 */
data class TerminalSessionUi(
    val id: String,
    val title: String,
    val backend: TerminalBackend,
    val running: Boolean,
    val exitCode: Int?,
    val lines: List<String>
)

enum class TerminalBackend { PTY, PIPE }

interface TerminalSessionHandle {
    val id: String
    val title: String
    val backend: TerminalBackend
    val running: Boolean
    val exitCode: Int?
    fun snapshotLines(): List<String>
    fun write(text: String)
    fun writeKey(key: TermKey, mods: KeyModifiers = KeyModifiers.NONE)
    fun resize(rows: Int, cols: Int)
    fun terminate()
}

class TerminalManager(
    private val scope: CoroutineScope,
    private val defaultCwd: File
) {
    private val counter = AtomicInteger(0)
    private val sessions = CopyOnWriteArrayList<TerminalSessionHandle>()
    private val _sessionsFlow = MutableStateFlow<List<TerminalSessionUi>>(emptyList())
    val sessionsFlow: StateFlow<List<TerminalSessionUi>> = _sessionsFlow.asStateFlow()

    val ptyAvailable: Boolean get() = Pty.available

    fun openSession(cwd: File = defaultCwd): TerminalSessionHandle = openCommandSession(
        command = "/system/bin/sh",
        args = emptyList(),
        environment = mapOf("TERM" to "xterm-256color", "HOME" to defaultCwd.absolutePath, "PATH" to "/system/bin:/system/xbin"),
        cwd = cwd,
        title = "sh"
    )

    /** Starts a real process in the same PTY/pipe lifecycle used by the normal terminal. */
    fun openCommandSession(
        command: String,
        args: List<String>,
        environment: Map<String, String>,
        cwd: File,
        title: String
    ): TerminalSessionHandle {
        require(command.isNotBlank() && File(command).isAbsolute) { "O executável precisa ser um caminho absoluto." }
        require(cwd.isDirectory) { "Diretório de trabalho inexistente." }
        // M-10: bound simultaneous sessions (each holds a PTY/pipe, threads
        // and a process tree). The caller surfaces the failure as a notice.
        require(sessions.size < MAX_SIMULTANEOUS_SESSIONS) {
            "Terminal: limite de $MAX_SIMULTANEOUS_SESSIONS sessões simultâneas atingido."
        }
        val handle = if (Pty.available) openPtySession(command, args, environment, cwd, title)
            else openPipeSession(command, args, environment, cwd, title)
        sessions += handle
        publish()
        return handle
    }

    fun closeSession(id: String): TerminalSessionHandle? {
        val session = sessions.firstOrNull { it.id == id } ?: return null
        session.terminate()
        sessions.remove(session)
        publish()
        return session
    }

    fun writeTo(id: String, text: String) {
        sessions.firstOrNull { it.id == id }?.write(text)
        publish()
    }

    fun sendKeyTo(id: String, key: TermKey, mods: KeyModifiers = KeyModifiers.NONE) {
        sessions.firstOrNull { it.id == id }?.writeKey(key, mods)
        publish()
    }

    fun resizeSession(id: String, rows: Int, cols: Int) {
        sessions.firstOrNull { it.id == id }?.resize(rows, cols)
        publish()
    }

    fun refresh() = publish()

    private fun publish() {
        _sessionsFlow.value = sessions.map {
            TerminalSessionUi(it.id, it.title, it.backend, it.running, it.exitCode, it.snapshotLines())
        }
    }

    private fun openPtySession(command: String, args: List<String>, env: Map<String, String>, cwd: File, title: String): TerminalSessionHandle {
        val id = "pty-${counter.incrementAndGet()}"
        val pty = Pty.start(command, listOf(command) + args, env, cwd, 24, 80)
        val session = TerminalSession(id, title, pty, 24, 80) { publish() }
        session.addListener { scope.launch(Dispatchers.Main) { publish() } }
        return object : TerminalSessionHandle {
            override val id = id
            override val title = "$title · PTY"
            override val backend = TerminalBackend.PTY
            override val running get() = session.running
            override val exitCode get() = session.exitCode.value
            override fun snapshotLines(): List<String> =
                redactLines(session.transcript().split("\n").takeLast(MAX_SNAPSHOT_LINES))
            override fun write(text: String) = session.writeText(text)
            override fun writeKey(key: TermKey, mods: KeyModifiers) {
                session.write(KeyEncoder.key(key, mods, session.emulator.applicationCursorKeys))
            }
            override fun resize(rows: Int, cols: Int) = session.resize(rows, cols, 0, 0)
            override fun terminate() = session.terminate()
        }
    }

    private fun openPipeSession(command: String, args: List<String>, env: Map<String, String>, cwd: File, title: String): TerminalSessionHandle {
        val id = "pipe-${counter.incrementAndGet()}"
        val buffer = PipeBuffer()
        // L-24: exact environment, not the app process env plus a patch: the
        // child sees only the keys the caller passed (the session env map is
        // explicit, e.g. PocketLinuxRuntime.prootDistroEnvironment) and a
        // TERM default of "dumb" when the caller did not set one. Secrets in
        // the app process env (or in the process env of any other app that
        // spawned NEXCODE) must not leak into a shell child.
        val process = ProcessBuilder(listOf(command) + args)
            .directory(cwd)
            .redirectErrorStream(true)
            .apply {
                environment().clear()
                environment().putAll(env)
                if (!environment().containsKey("TERM")) environment()["TERM"] = "dumb"
            }
            .start()
        buffer.appendLine("NEXCODE · $title (pipe, sem PTY — programas interativos de tela cheia não funcionam).")
        buffer.appendLine("Processo iniciado: $command")
        // M-15: remember the pid so terminate() can kill the whole process
        // group and its descendants, like Pty.signal() does for PTY.
        // [pidOfProcess]: the compile-time android.jar has no Process.pid().
        val processPid = pidOfProcess(process)
        val readerThread = Thread({
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        buffer.appendLine(line)
                        scope.launch(Dispatchers.Main) { publish() }
                    }
                }
            } catch (error: Exception) {
                // F-04 (1.0.0): the reader dying used to be silent. Log the
                // failure class only — never stream content — and let the
                // finally below announce the termination to the UI.
                Log.d(TAG, "Pipe $id: leitura do stream terminou com erro (${error::class.java.simpleName}).")
            } finally {
                // F-04 (1.0.0): waitFor() itself can throw when this thread
                // is interrupted by terminate(); it must never swallow the
                // termination notice the UI depends on to stop showing the
                // session as alive.
                val exit = runCatching { process.waitFor() }.getOrNull()
                buffer.appendLine("[processo encerrado: ${exit ?: "?"}]")
                scope.launch(Dispatchers.Main) { publish() }
            }
        }, "nexcode-pipe-read-$id").apply { isDaemon = true; start() }
        return object : TerminalSessionHandle {
            override val id = id
            override val title = "$title · pipe"
            override val backend = TerminalBackend.PIPE
            override val running get() = process.isAlive
            override val exitCode get() = if (process.isAlive) null else runCatching { process.exitValue() }.getOrNull()
            override fun snapshotLines(): List<String> = redactLines(buffer.lines())
            override fun write(text: String) {
                try {
                    process.outputStream.write(text.toByteArray(Charsets.UTF_8))
                    process.outputStream.flush()
                } catch (error: Exception) {
                    // F-04 (1.0.0): a failed write used to vanish and the
                    // session looked alive while the process was dead. Log
                    // the failure class only and tell the user in the
                    // transcript, so typed text never disappears silently.
                    Log.w(TAG, "Pipe $id: escrita falhou (${error::class.java.simpleName}); o processo pode ter encerrado.")
                    buffer.appendLine("[escrita falhou: processo encerrado ou pipe quebrado]")
                    // The buffer line above is the durable signal; the
                    // publish is best-effort (on the JVM test host there is
                    // no Main dispatcher and the launch itself throws).
                    runCatching { scope.launch(Dispatchers.Main) { publish() } }
                }
            }
            override fun writeKey(key: TermKey, mods: KeyModifiers) {
                when (key) {
                    TermKey.ENTER -> write("\n")
                    TermKey.BACKSPACE -> write("\u007f")
                    else -> Unit
                }
            }
            override fun resize(rows: Int, cols: Int) = Unit
            override fun terminate() {
                // M-15: kill the process group, not just the leader. Pipe
                // children are not session leaders (no setsid in this
                // backend), so kill(-pid) is a no-op for them; the /proc
                // descendant sweep kills grandchildren a group kill would
                // miss. A `kill -9` exec is the fallback the JVM unit test
                // can observe (Os.kill is a no-op under return-default-values).
                if (processPid != null) killProcessTree(processPid)
                runCatching { process.destroy() }
                readerThread.interrupt()
            }
        }
    }

    private class PipeBuffer {
        private val lock = Any()
        private val lines = ArrayList<String>()
        fun appendLine(line: String) {
            synchronized(lock) {
                lines += line
                if (lines.size > MAX_SNAPSHOT_LINES) lines.subList(0, lines.size - MAX_SNAPSHOT_LINES).clear()
            }
        }

        fun lines(): List<String> = synchronized(lock) { lines.toList() }
    }

    /**
     * L-14: redacts secrets at display time, in both backends. Redaction
     * happens here — not where the transcript is stored — because the stored
     * bytes also carry ANSI escapes and the emulator may re-render them. A
     * 512-entry LRU cache keeps the repeated snapshot calls cheap (the UI
     * re-renders often); a line that is not in the cache is redacted once and
     * cached. Residual: the raw transcript stays in memory unredacted.
     */
    private fun redactLines(lines: List<String>): List<String> = lines.map { line ->
        synchronized(redactionCache) {
            redactionCache.getOrPut(line) { SecretRedactor.redact(line) }
        }
    }

    companion object {
        private const val TAG = "TerminalManager"
        const val MAX_SNAPSHOT_LINES = 500

        /** M-10: bound on simultaneous terminal sessions (PTY or pipe). */
        const val MAX_SIMULTANEOUS_SESSIONS = 8

        /** L-14: cache of redacted display lines, capped at 512 entries. */
        private val redactionCache: MutableMap<String, String> =
            object : LinkedHashMap<String, String>(512, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                    size > 512
            }

        /**
         * M-15: kills a whole process tree rooted at [rootPid]. Attempts the
         * group signal first (Os.kill(-pid)) — a no-op when the process is not
         * a group leader — then a /proc descendant sweep (ppid closure), then
         * a `kill -9` exec as fallback (there is no ProcessHandle in the
         * compile-time android.jar; the exec also works on the JVM unit-test
         * host, where Os.kill is a no-op under return-default-values).
         * Never signals PID 0/1 or a broadcast pid.
         */
        internal fun killProcessTree(rootPid: Int) {
            if (rootPid <= 1) return
            runCatching { android.system.Os.kill(-rootPid, android.system.OsConstants.SIGKILL) }
            runCatching { android.system.Os.kill(rootPid, android.system.OsConstants.SIGKILL) }
            val descendants = collectDescendants(rootPid)
            for (pid in descendants) {
                runCatching { android.system.Os.kill(pid, android.system.OsConstants.SIGKILL) }
            }
            // Exec fallback: `kill` exists both as /system/bin/kill (toybox)
            // on device and as /usr/bin/kill on the JVM test host.
            for (pid in listOf(rootPid) + descendants) {
                runCatching {
                    Runtime.getRuntime().exec(arrayOf("kill", "-9", pid.toString()))
                        .waitFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
            }
        }

        /** All pids whose ancestor chain (via /proc/<pid>/stat ppid) contains [rootPid]. */
        internal fun collectDescendants(rootPid: Int): Set<Int> {
            val parents = HashMap<Int, Int>()
            val proc = File("/proc")
            val pidDirs = proc.listFiles { f -> f.isDirectory && f.name.all { it.isDigit() } } ?: return emptySet()
            for (dir in pidDirs) {
                val pid = dir.name.toIntOrNull() ?: continue
                val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: continue
                val lastParen = stat.lastIndexOf(')')
                if (lastParen <= 0 || lastParen + 2 >= stat.length) continue
                val tokens = stat.substring(lastParen + 2).trimStart().split(' ')
                // tokens after ") ": state, ppid, pgrp, ...
                val ppid = tokens.getOrNull(1)?.toIntOrNull() ?: continue
                parents[pid] = ppid
            }
            val result = HashSet<Int>()
            var frontier = setOf(rootPid)
            while (frontier.isNotEmpty()) {
                val next = HashSet<Int>()
                for ((pid, ppid) in parents) {
                    if (ppid in frontier && pid !in result) {
                        result += pid
                        next += pid
                    }
                }
                frontier = next
            }
            return result
        }
    }
}
