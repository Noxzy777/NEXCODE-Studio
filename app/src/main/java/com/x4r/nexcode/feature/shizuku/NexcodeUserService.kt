// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — data/env/HarnessUserService.kt
// Adaptations: package + class renamed (NexcodeUserService); LinuxEnvironmentManager
// constants replaced by local NEXCODE_TMP_* constants; rootList/rootRead/rootWrite
// kept as identity-checked file ops (they run as shell uid only when bound via Shizuku).

package com.x4r.nexcode.feature.shizuku

import android.content.Context
import android.os.Binder
import android.util.Log
import androidx.annotation.Keep
import com.x4r.nexcode.INexcodeService
import com.x4r.nexcode.core.tools.SecretRedactor
import com.x4r.nexcode.core.tools.ShellPolicy
import com.x4r.nexcode.core.tools.pidOfProcess
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The INexcodeService implementation. Shizuku's server loads this class into
 * its own process (running as the shell uid, or root with Sui) and calls its
 * methods directly; the app never runs this code in its own process.
 *
 * Both the implicit no-arg constructor (Shizuku v12) and the Context
 * constructor (v13) are required. [Keep] stops R8 from stripping the class.
 *
 * PRIVILEGE MODEL (M-04, 0.9.9) — there is exactly one:
 * - This service runs as the SHIZUKU SERVER's uid: shell (UID 2000) when
 *   Shizuku was started over ADB, or ROOT (UID 0) when started via Sui/root.
 *   The service never gains privileges on its own; it IS the privilege.
 * - `exec()` / `spawnDetached()` run with that uid. `rootList` / `rootRead` /
 *   `rootWrite` additionally require UID 0 ([RootFileOperations.requireRoot]):
 *   on a plain shell-UID service they fail with "Root is required", and the
 *   UI must reflect that by checking [getUid] — 0 means root file operations
 *   are available, 2000 means shell only. There is no in-between.
 * - `exec()` does NOT bypass the root boundary: it is the same uid as the
 *   service itself. Nothing in this class "becomes root"; root only exists
 *   when the Shizuku server was started that way.
 *
 * CALLER VERIFICATION (C-02, 0.9.9): [INexcodeService.Stub.onTransact]
 * rejects every transaction whose [Binder.getCallingUid] is neither the app's
 * own UID nor this process's UID (the Shizuku server calling destroy()).
 * On top of that, [exec] and [spawnDetached] re-validate cheap invariants
 * server-side (absolute argv, allowed environment keys, working directory
 * inside the workspace, timeout/maxBytes inside the limits) and run the
 * argv through [ShellPolicy] — the client-side preflight is never the only
 * check. Refusals are logged (see [onCallerRejected]).
 *
 * DETACHED JOBS (M-12): a command that finishes normally has its whole
 * process group cleaned up ([cleanOrphanGroup]) — including jobs it detached
 * on purpose with nohup/setsid. That is deliberate: the service must not
 * accumulate orphans it can no longer track. A job that is meant to outlive
 * its parent must be started with [spawnDetached], which is the only
 * supported way to run a detached job.
 */
@Keep
open class NexcodeUserService() : INexcodeService.Stub() {


    /**
     * Exports for the wrapper that runs a command: the deployed prefix paths
     * come from the request environment, because this service runs inside
     * Shizuku's process and cannot tell which build sent the command. The
     * legacy shared directory is only a fallback for clients that predate
     * per-build copies.
     */
    private fun ldPathExport(): String =
        "export LD_LIBRARY_PATH=\"\${LD_LIBRARY_PATH:+\$LD_LIBRARY_PATH:}\${NEXCODE_TMP_LIB:-${"/data/local/tmp/nexcode"}/lib}\""

    private fun binPathExport(): String =
        "export PATH=\"\${NEXCODE_TMP_BIN:-${"/data/local/tmp/nexcode"}/bin}:\$PATH\""

    @Keep
    constructor(context: Context?) : this() {
        serviceContext = context
    }

    @Volatile private var serviceContext: Context? = null

    private val pidToLog = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val pidToDir = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val pidStart = java.util.concurrent.ConcurrentHashMap<Int, String>()
    private val commandLock = Any()
    @Volatile private var acceptingCommands = true

    /**
     * Reflection health (M-11): which of the best-effort reflective probes
     * actually resolved. Readable in-process (tests, diagnostics); the
     * service also logs every failure at init/first use because the app
     * cannot query this object across the binder.
     */
    data class ReflectionHealth(
        val subreaperInstalled: Boolean,
        val waitpidAvailable: Boolean,
        /** [pidOfProcess] resolves the pid (method, then field): always true here. */
        val pidLookupAvailable: Boolean = true,
    )

    @Volatile var reflectionHealth = ReflectionHealth(subreaperInstalled = false, waitpidAvailable = false)
        private set

    init {
        // PR_SET_CHILD_SUBREAPER (36) so orphaned descendants reparent to this service instead of PID 1.
        // M-11: a silent runCatching used to swallow the failure; log it now.
        val subreaper = runCatching {
            val method = android.system.Os::class.java.getMethod(
                "prctl",
                Int::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
                Long::class.javaPrimitiveType,
            )
            method.invoke(null, 36, 1L, 0L, 0L, 0L)
            true
        }.onFailure {
            Log.w(TAG, "PR_SET_CHILD_SUBREAPER via reflection failed; orphaned descendants will reparent to PID 1 instead of this service.", it)
        }.getOrDefault(false)
        reflectionHealth = reflectionHealth.copy(subreaperInstalled = subreaper)

        // Background daemon thread to continuously reap any defunct/zombie children
        Thread {
            while (true) {
                try {
                    Thread.sleep(1000)
                    reapZombies()
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply {
            isDaemon = true
            name = "ZombieReaper"
            start()
        }
    }

    // ---- C-02: caller verification ----------------------------------------

    /**
     * The UIDs allowed to transact with this service: the app itself (both
     * package ids — release and debug) plus this process's own UID, which is
     * how the Shizuku server calls destroy(). Resolved lazily through the
     * PackageManager; null while unresolvable, which fails CLOSED.
     */
    @Volatile private var expectedCallerUids: Set<Int>? = null
    @Volatile private var expectedCallerUidsResolved = false

    override fun isCallerAllowed(): Boolean {
        val callingUid = Binder.getCallingUid()
        if (callingUid == android.os.Process.myUid()) return true
        val expected = expectedCallerUids() ?: return false
        return callingUid in expected
    }

    override fun onCallerRejected(code: Int, callingUid: Int) {
        Log.w(TAG, "Rejected INexcodeService transaction $code from uid $callingUid (expected one of ${expectedCallerUids() ?: "unresolved"}).")
    }

    /**
     * Resolves the app's UID(s) via PackageManager. Overridable for tests.
     * The service runs in the Shizuku server process, so the Context (when
     * Shizuku v13 supplied one) is only used to REACH the PackageManager —
     * the lookup is by the app's package NAME and is correct from any context.
     */
    protected open fun expectedCallerUids(): Set<Int>? {
        if (expectedCallerUidsResolved) return expectedCallerUids
        synchronized(commandLock) {
            if (expectedCallerUidsResolved) return expectedCallerUids
            val pm = serviceContext?.packageManager
            val uids = APP_PACKAGE_IDS.mapNotNull { pkg ->
                runCatching {
                    val info = pm?.getPackageInfo(pkg, 0)
                    info?.applicationInfo?.uid
                }.onFailure {
                    Log.w(TAG, "Could not resolve uid for package $pkg.", it)
                }.getOrNull()
            }.toSet()
            if (uids.isEmpty()) {
                Log.w(TAG, "Could not resolve the NEXCODE app UID(s); all binder transactions will be rejected until a Context is available.")
            }
            expectedCallerUids = uids.ifEmpty { null }
            expectedCallerUidsResolved = true
            return expectedCallerUids
        }
    }

    /**
     * The workspace root for server-side validation: the app's files dir,
     * derived from the PackageManager (dataDir + "/files"). Null while
     * unresolvable, which fails CLOSED for exec/spawnDetached.
     */
    protected open fun appFilesDir(): File? {
        val pm = serviceContext?.packageManager ?: return null
        val dataDir = APP_PACKAGE_IDS.firstNotNullOfOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0)?.applicationInfo?.dataDir }.getOrNull()
        } ?: return null
        return runCatching { File(dataDir, "files").canonicalFile }.getOrNull()
    }

    override fun spawnDetached(
        cmd: Array<String>,
        env: Array<String>?,
        dir: String?,
        logPath: String,
    ): Int = synchronized(commandLock) {
        if (!acceptingCommands) return@synchronized -1
        if (pidToLog.size >= MAX_DETACHED_JOBS) {
            Log.w(TAG, "spawnDetached rejected: $MAX_DETACHED_JOBS detached jobs already tracked.")
            return@synchronized -1
        }
        // C-02: server-side invariants + policy, same as exec().
        val denial = validateServerSide(cmd, env, dir, logPath = logPath)
        if (denial != null) {
            // 0.9.9 (coordenador, mobsfscan): denial reasons can embed
            // user-controlled values (env var contents, paths); redact
            // before logcat. The caller still receives the full denial.
            Log.w(TAG, "spawnDetached rejected: ${SecretRedactor.redact(denial)}")
            return@synchronized -1
        }
        val workingDirectory = runCatching { File(requireNotNull(dir)).canonicalFile }.getOrNull() ?: run {
            Log.w(TAG, "spawnDetached rejected: working directory could not be canonicalized.")
            return@synchronized -1
        }
        val log = resolveDetachedLog(logPath) ?: run {
            Log.w(TAG, "spawnDetached rejected: logPath outside the service log root: ${SecretRedactor.redact(logPath)}")
            return@synchronized -1
        }
        try {
            val wrappedCmd = if (File("/system/bin/setsid").exists()) {
                val shBin = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "sh"
                arrayOf(
                    "/system/bin/setsid",
                    shBin,
                    "-c",
                    ldPathExport() + "; exec \"\$@\"",
                    "sh",
                    *cmd,
                )
            } else {
                cmd
            }
            val pb = ProcessBuilder(*wrappedCmd)
            pb.directory(workingDirectory)
            if (env != null) {
                val e = pb.environment()
                for (entry in env) {
                    val i = entry.indexOf('=')
                    if (i > 0) e[entry.substring(0, i)] = entry.substring(i + 1)
                }
            }
            // H-05: parent directories are created ONLY inside the service log
            // root (resolveDetachedLog already canonicalized + prefix-checked
            // them); the file is re-checked after creation so a symlink swap
            // between the check and the create cannot redirect the append.
            log.parentFile?.mkdirs()
            // 0.9.9 (coordenador, segunda auditoria R-5): re-check the
            // canonical parent right after mkdirs — a symlink swap in that
            // window could make mkdirs create directories outside the root
            // (the file itself is caught by the post-creation check below,
            // but the directories would persist).
            val parentCanon = runCatching { log.parentFile?.canonicalFile }.getOrNull()
            val rootCanonPre = runCatching { detachedLogRoot().canonicalFile }.getOrNull()
            if (parentCanon == null || rootCanonPre == null ||
                !isWithin(parentCanon.path, rootCanonPre.path)
            ) {
                Log.w(TAG, "spawnDetached rejected: log parent escaped the service log root: ${SecretRedactor.redact(logPath)}")
                return@synchronized -1
            }
            log.createNewFile()
            val canonLog = runCatching { log.canonicalFile }.getOrNull()
            val rootCanon = runCatching { detachedLogRoot().canonicalFile }.getOrNull()
            if (canonLog == null || rootCanon == null || !isWithin(canonLog.path, rootCanon.path)) {
                runCatching { log.delete() }
                Log.w(TAG, "spawnDetached rejected: log file escaped the service log root after creation: ${SecretRedactor.redact(logPath)}")
                return@synchronized -1
            }
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            pb.redirectErrorStream(true)
            val p = pb.start()
            // M-11: if the pid cannot be determined, kill the process that
            // was just started instead of returning -1 with it alive and
            // untracked. (pidOf() is a backstop for a failed pid lookup.)
            val pid = pidOf(p)
            if (pid == null || pid <= 0) {
                runCatching { p.destroyForcibly() }
                runCatching { p.waitFor(500, TimeUnit.MILLISECONDS) }
                Log.w(TAG, "spawnDetached: pid lookup failed; killed the newly started process instead of leaking it.")
                return@synchronized -1
            }
            pidToLog[pid] = canonLog.path
            processStart(pid)?.let { pidStart[pid] = it }
            pidToDir[pid] = workingDirectory.path
            pid
        } catch (e: Exception) {
            Log.w(TAG, "spawnDetached failed.", e)
            -1
        }
    }

    /**
     * H-05: the private service log root. Detached-job logs live under the
     * shell-tier scratch tree (ShellPolicy.TMP_ROOT), in a directory owned by
     * this service — never under an arbitrary caller-supplied path, and never
     * under the app's files dir (the shell UID generally cannot write there).
     * /data/local/tmp is shared with other shell-UID users (see L-18), so the
     * root is "private to this service" in the sense that only this service
     * writes there by design, not in the sense of filesystem isolation.
     */
    private fun detachedLogRoot(): File = File(ShellPolicy.TMP_ROOT, "service-logs")

    /**
     * Resolves [logPath] against the service log root with canonicalization
     * and a prefix check. Returns the canonical file, or null when the path
     * escapes the root (.., symlinks, absolute paths elsewhere, NUL).
     */
    private fun resolveDetachedLog(logPath: String): File? {
        if (logPath.isBlank() || '\u0000' in logPath) return null
        val root = runCatching { detachedLogRoot().canonicalFile }.getOrNull() ?: return null
        val file = if (File(logPath).isAbsolute) File(logPath) else File(root, logPath)
        val canon = runCatching { file.canonicalFile }.getOrNull() ?: return null
        if (!isWithin(canon.path, root.path)) return null
        return canon
    }

    private fun isWithin(path: String, root: String): Boolean = path == root || path.startsWith("$root/")

    /**
     * C-02 server-side revalidation for exec/spawnDetached. Returns an error
     * string when the request is refused, null when it may proceed. Cheap
     * invariants only: the client-side ShellPolicy preflight is the first
     * check, this is the second — a direct binder caller never gets to skip
     * it. The identity probe is exempt (it carries no payload).
     */
    private fun validateServerSide(
        cmd: Array<String>,
        env: Array<String>?,
        dir: String?,
        logPath: String? = null,
    ): String? {
        if (cmd.isEmpty()) return "Empty command."
        if (cmd.any { '\u0000' in it }) return "Command arguments must not contain NUL."
        if (!File(cmd[0]).isAbsolute) return "Executable must be an absolute path: ${cmd[0]}"
        if (env != null) {
            for (entry in env) {
                if ('\u0000' in entry) return "Environment entries must not contain NUL."
                val sep = entry.indexOf('=')
                if (sep <= 0) return "Malformed environment entry."
                val key = entry.substring(0, sep)
                if (key !in SAFE_ENVIRONMENT_KEYS) return "Environment variable not allowed: $key"
            }
        }
        val root = appFilesDir() ?: return "Service cannot resolve the app workspace root."
        if (dir.isNullOrBlank()) return "Working directory is required for privileged commands."
        if ('\u0000' in dir) return "Working directory must not contain NUL."
        val requestedDir = File(dir)
        if (!requestedDir.isAbsolute) return "Working directory must be an absolute path."
        val canonDir = runCatching { requestedDir.canonicalPath }.getOrNull()
            ?: return "Working directory cannot be canonicalized safely: $dir"
        if (isInDeniedInfra(canonDir, root)) {
            return "Working directory is inside a denied infrastructure directory: $dir"
        }
        if (!isAllowedServerDir(canonDir, root)) {
            return "Working directory is outside the workspace and approved scratch roots: $dir"
        }
        if (logPath != null && resolveDetachedLog(logPath) == null) {
            return "Log path is outside the service log root: $logPath"
        }
        if (!cmd.contentEquals(IDENTITY_PROBE)) {
            val joined = cmd.joinToString(" ")
            // 0.9.9 (coordenador, segunda auditoria R-4): the server-side
            // revalidation applies the same H-07 infrastructure denylist as
            // the interactive terminal — a direct binder caller must not
            // reach filesDir/checkpoints/, filesDir/linux/, etc. via exec
            // arguments (the cwd itself is already guarded by
            // isInDeniedInfra above).
            val denied = ShellPolicy.denyReason(
                joined, root,
                cwd = File(canonDir),
                deniedRoots = ShellPolicy.infraDeniedRoots(root),
            )
            if (denied != null) return denied
        }
        return null
    }

    /** A privileged cwd must sit inside files/ or an approved scratch root. */
    private fun isAllowedServerDir(canonDir: String, appFiles: File): Boolean {
        if (isWithin(canonDir, appFiles.path)) return true
        if (isWithin(canonDir, ShellPolicy.TMP_ROOT)) return true
        if (ShellPolicy.SCRATCH_ROOTS.any { isWithin(canonDir, it) }) return true
        return false
    }

    /** H-07, server side: a privileged cwd must never be an infra directory. */
    private fun isInDeniedInfra(canonDir: String, filesDir: File): Boolean {
        return ShellPolicy.infraDeniedRoots(filesDir).any { root ->
            val canon = runCatching { root.canonicalPath }.getOrNull() ?: root.path
            canonDir == canon || canonDir.startsWith("$canon/")
        }
    }

    override fun isProcessAlive(pid: Int): Boolean =
        runCatching { android.system.Os.kill(pid, 0); true }.getOrDefault(false)

    override fun killProcess(pid: Int): Boolean =
        runCatching {
            // Never signal an unrelated/reused PID, even when running as root.
            val expected = pidStart[pid]
            if (android.os.Process.myUid() == 0 && expected == null) return@runCatching false
            if (expected != null && processStart(pid)?.let { it != expected } == true) return@runCatching false
            val logPath = pidToLog.remove(pid)
            val dir = pidToDir.remove(pid)
            pidStart.remove(pid)

            // 1. Kill process group
            runCatching { android.system.Os.kill(-pid, android.system.OsConstants.SIGKILL) }
            // 2. Kill all child processes by parent pid
            runCatching {
                val pkill = Runtime.getRuntime().exec(arrayOf("/system/bin/pkill", "-9", "-P", pid.toString()))
                pkill.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)
            }
            // 3. Recursively kill all descendant processes and processes holding log fds
            killProcessesAssociatedWith(pid, logPath, dir)
            // 4. Kill the target pid
            runCatching { android.system.Os.kill(pid, android.system.OsConstants.SIGKILL) }
            reapZombies()
            true
        }.getOrDefault(false)

    fun stopDetachedCommands(): Int = pidToLog.keys.toList().count { killProcess(it) }

    override fun killTrackedProcess(pid: Int, logPath: String): Boolean = runCatching {
        val start = processStart(pid) ?: return@runCatching false
        val canonical = File(logPath).canonicalPath
        val descriptors = File("/proc/$pid/fd").listFiles().orEmpty()
        if (descriptors.none { runCatching { android.system.Os.readlink(it.path) == canonical }.getOrDefault(false) }) return@runCatching false
        // Capture identity before adopting the recovered job; killProcess checks it again.
        pidStart[pid] = start
        pidToLog[pid] = canonical
        killProcess(pid)
    }.getOrDefault(false)

    private fun processStart(pid: Int): String? = runCatching {
        File("/proc/$pid/stat").readText().substringAfterLast(") ").split(' ')[19]
    }.getOrNull()

    private fun killProcessesAssociatedWith(rootPid: Int, logPath: String?, dir: String?) {
        val proc = File("/proc")
        val pidDirs = proc.listFiles { f -> f.isDirectory && f.name.all { it.isDigit() } } ?: return
        val matchedPids = mutableSetOf<Int>()

        for (pDir in pidDirs) {
            val p = pDir.name.toIntOrNull() ?: continue
            if (p <= 1 || p == rootPid) continue

            // 1. Check parent PID from /proc/<p>/stat
            val statFile = File(pDir, "stat")
            val statContent = runCatching { statFile.readText() }.getOrNull()
            if (statContent != null) {
                val lastParen = statContent.lastIndexOf(')')
                if (lastParen > 0 && lastParen + 2 < statContent.length) {
                    val rest = statContent.substring(lastParen + 2).trimStart()
                    val tokens = rest.split(' ')
                    if (tokens.size >= 2) {
                        val ppid = tokens[1].toIntOrNull()
                        if (ppid == rootPid) {
                            matchedPids += p
                        }
                    }
                }
            }

            // 2. Check open file descriptors in /proc/<p>/fd
            if (!logPath.isNullOrBlank()) {
                val fdDir = File(pDir, "fd")
                val fds = runCatching { fdDir.listFiles() }.getOrNull()
                if (fds != null) {
                    for (fd in fds) {
                        val link = runCatching { android.system.Os.readlink(fd.absolutePath) }.getOrNull()
                        if (link == logPath || link == "$logPath (deleted)") {
                            matchedPids += p
                            break
                        }
                    }
                }
            }
        }

        // Kill all discovered processes (and their process groups if they called setsid)
        for (targetPid in matchedPids) {
            runCatching { killDescendants(targetPid) }
            runCatching { android.system.Os.kill(-targetPid, android.system.OsConstants.SIGKILL) }
            runCatching { android.system.Os.kill(targetPid, android.system.OsConstants.SIGKILL) }
        }
    }

    private fun killDescendants(rootPid: Int) {
        val proc = File("/proc")
        val pidDirs = proc.listFiles { f -> f.isDirectory && f.name.all { it.isDigit() } } ?: return
        val allProcs = mutableListOf<Triple<Int, Int, Pair<Int, Int>>>()
        for (dir in pidDirs) {
            val p = dir.name.toIntOrNull() ?: continue
            if (p <= 1 || p == rootPid) continue
            val statFile = File(dir, "stat")
            val statContent = runCatching { statFile.readText() }.getOrNull() ?: continue
            val lastParen = statContent.lastIndexOf(')')
            if (lastParen > 0 && lastParen + 2 < statContent.length) {
                val rest = statContent.substring(lastParen + 2).trimStart()
                val tokens = rest.split(' ')
                if (tokens.size >= 4) {
                    val ppid = tokens[1].toIntOrNull() ?: -1
                    val pgrp = tokens[2].toIntOrNull() ?: -1
                    val session = tokens[3].toIntOrNull() ?: -1
                    allProcs.add(Triple(p, ppid, Pair(pgrp, session)))
                }
            }
        }
        val toKill = mutableSetOf<Int>()
        val targetRoots = mutableSetOf(rootPid)
        var changed = true
        while (changed) {
            changed = false
            for ((p, ppid, pgSid) in allProcs) {
                val (pgrp, session) = pgSid
                if (p !in toKill && (ppid in targetRoots || pgrp in targetRoots || session in targetRoots)) {
                    toKill.add(p)
                    targetRoots.add(p)
                    changed = true
                }
            }
        }
        for (child in toKill) {
            // Explicit numeric validation: refuse to ever signal PID 0/1 or a
            // negative value, even though `toKill` is already built solely
            // from confirmed descendants of rootPid.
            if (child <= 1) continue
            val killBin = if (File("/system/bin/kill").exists()) "/system/bin/kill" else "kill"
            runCatching {
                val k1 = Runtime.getRuntime().exec(arrayOf(killBin, "-9", "-$child"))
                k1.waitFor(200, TimeUnit.MILLISECONDS)
            }
            runCatching {
                val k2 = Runtime.getRuntime().exec(arrayOf(killBin, "-9", child.toString()))
                k2.waitFor(200, TimeUnit.MILLISECONDS)
            }
            runCatching { android.system.Os.kill(-child, android.system.OsConstants.SIGKILL) }
            runCatching { android.system.Os.kill(child, android.system.OsConstants.SIGKILL) }
        }
    }

    private val waitpidMethod by lazy {
        runCatching {
            android.system.Os::class.java.methods.firstOrNull { it.name == "waitpid" }
        }.onFailure {
            Log.w(TAG, "Os.waitpid lookup via reflection failed.", it)
        }.getOrNull().also {
            reflectionHealth = reflectionHealth.copy(waitpidAvailable = it != null)
            if (it == null) {
                Log.w(TAG, "Os.waitpid is not available via reflection on this device; detached children will linger as zombies until the service process exits.")
            }
        }
    }

    private fun reapZombies() {
        val method = waitpidMethod ?: return
        val paramTypes = method.parameterTypes
        val dummyStatus = if (paramTypes.size >= 2 && paramTypes[1] != Int::class.javaPrimitiveType) {
            runCatching { paramTypes[1].getDeclaredConstructor().newInstance() }.getOrNull()
        } else null

        val wnohang = 1 // WNOHANG constant
        while (true) {
            val res = runCatching {
                if (paramTypes.size == 3) {
                    (method.invoke(null, -1, dummyStatus, wnohang) as? Number)?.toInt() ?: 0
                } else if (paramTypes.size == 2) {
                    (method.invoke(null, -1, wnohang) as? Number)?.toInt() ?: 0
                } else 0
            }.getOrDefault(0)
            if (res <= 0) break
        }
    }

    /** PID via [pidOfProcess]: the compile-time android.jar has no Process.pid(). */
    private fun pidOf(p: Process): Int? = pidOfProcess(p)

    /**
     * L-22: destroy() no longer kills the hosting process. The Shizuku server
     * owns this service's lifecycle; a binder holder must never be able to
     * System.exit() the whole server process (which hosts other services
     * too). Graceful shutdown only: stop accepting and stop what runs.
     * exit() keeps the explicit process exit, now restricted to a verified
     * caller by C-02.
     */
    override fun destroy() {
        Log.i(TAG, "destroy(): stopping command acceptance and active commands; the process lifecycle belongs to the Shizuku server.")
        runCatching { cancelActive() }
    }

    override fun exit() {
        // Explicit restart request from a verified caller (C-02): the Shizuku
        // server restarts this service on the next bind.
        Log.i(TAG, "exit(): exiting the service process at a verified caller's request.")
        System.exit(0)
    }

    private val activeCommands = java.util.concurrent.ConcurrentHashMap.newKeySet<Thread>()
    // Protected by commandLock, including signalling: never interrupt a reused Binder worker.
    private val registeredCommands = mutableMapOf<String, Thread?>()

    override fun registerCommand(): String = synchronized(commandLock) {
        check(acceptingCommands) { "Privileged access is paused." }
        check(registeredCommands.size < MAX_PENDING_REGISTRATIONS) { "Too many pending command reservations." }
        java.util.UUID.randomUUID().toString().also { registeredCommands[it] = null }
    }

    override fun cancelCommand(id: String) { synchronized(commandLock) {
        registeredCommands.remove(id)?.interrupt()
    } }

    override fun execRegistered(id: String, cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
        synchronized(commandLock) {
            if (!registeredCommands.containsKey(id)) return "exit=-130\ntimeout=0\n$STDERR_SEPARATOR\nCancelled by user."
            registeredCommands[id] = Thread.currentThread()
        }
        return try { exec(cmd, env, dir, maxBytes, timeoutMs) }
        finally { synchronized(commandLock) {
            registeredCommands.remove(id)
            Thread.interrupted()
        } }
    }

    override fun getUid(): Int = android.os.Process.myUid()
    override fun rootList(path: String, offset: Int): String = synchronized(commandLock) {
        check(acceptingCommands) { "Privileged access is paused." }; RootFileOperations.list(path, offset)
    }
    override fun rootRead(path: String): String = synchronized(commandLock) {
        check(acceptingCommands) { "Privileged access is paused." }; RootFileOperations.read(path)
    }
    override fun rootWrite(path: String, expectedHash: String, text: String): String = synchronized(commandLock) {
        check(acceptingCommands) { "Privileged access is paused." }; RootFileOperations.write(path, expectedHash, text)
    }
    override fun activeCommandCount(): Int = activeCommands.size
    override fun cancelActive(): Int {
        val running = synchronized(commandLock) { acceptingCommands = false; activeCommands.toList() }
        running.forEach { it.interrupt() }
        stopDetachedCommands()
        return running.size
    }
    override fun resumeCommands() { synchronized(commandLock) { acceptingCommands = true } }

    override fun exec(cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
        val thread = Thread.currentThread()
        // Readiness probes remain available while execution is paused.
        val isProbe = cmd.contentEquals(IDENTITY_PROBE)
        synchronized(commandLock) {
            if (!acceptingCommands && !isProbe) return "exit=-130\ntimeout=0\n$STDERR_SEPARATOR\nPrivileged access is paused."
            // M-13: bound simultaneous commands; further calls are rejected
            // explicitly instead of queuing behind the binder threads.
            if (!isProbe && activeCommands.size >= MAX_CONCURRENT_COMMANDS) {
                Log.w(TAG, "exec rejected: $MAX_CONCURRENT_COMMANDS privileged commands already running.")
                return "exit=-1\ntimeout=0\n$STDERR_SEPARATOR\nToo many concurrent privileged commands ($MAX_CONCURRENT_COMMANDS max)."
            }
            activeCommands.add(thread)
        }
        return try {
            // C-02: server-side invariants + policy (the probe is exempt).
            if (!isProbe) {
                validateServerSide(cmd, env, dir)?.let { denial ->
                    // 0.9.9 (coordenador, mobsfscan): see spawnDetached above —
                    // the denial can embed user-controlled values.
                    Log.w(TAG, "exec rejected: ${SecretRedactor.redact(denial)}")
                    return "exit=-1\ntimeout=0\n$STDERR_SEPARATOR\n$denial"
                }
            }
            // The identity probe is the only operation allowed without an
            // explicit cwd. Normal commands execute in the canonical path
            // that was validated above, never the Shizuku service's inherited cwd.
            val executionDir = if (isProbe) dir else runCatching {
                File(requireNotNull(dir)).canonicalPath
            }.getOrNull() ?: return "exit=-1\ntimeout=0\n$STDERR_SEPARATOR\nWorking directory could not be canonicalized."
            // M-13: timeoutMs is clamped to [1, MAX_TIMEOUT_MS]; maxBytes is
            // clamped inside executeTracked to [1024, 512000].
            executeTracked(cmd, env, executionDir, maxBytes, timeoutMs.coerceIn(1, MAX_TIMEOUT_MS))
        } catch (_: InterruptedException) {
            "exit=-130\ntimeout=0\n$STDERR_SEPARATOR\nCancelled by user."
        } finally {
            activeCommands.remove(thread)
            Thread.interrupted()
        }
    }

    private fun executeTracked(
        cmd: Array<String>,
        env: Array<String>?,
        dir: String?,
        maxBytes: Int,
        timeoutMs: Int,
    ): String {
        val process = try {
            val wrappedCmd = if (File("/system/bin/setsid").exists()) {
                val shBin = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "sh"
                arrayOf(
                    "/system/bin/setsid",
                    shBin,
                    "-c",
                    ldPathExport() + "; " + binPathExport() + "; exec \"\$@\"",
                    "sh",
                    *cmd,
                )
            } else {
                cmd
            }
            val pb = ProcessBuilder(*wrappedCmd)
            pb.directory(dir?.let { File(it) })
            if (env != null) {
                val e = pb.environment()
                for (entry in env) {
                    val i = entry.indexOf('=')
                    if (i > 0) e[entry.substring(0, i)] = entry.substring(i + 1)
                }
            }
            pb.start()
        } catch (e: Exception) {
            return "exit=-1\ntimeout=0\nfailed to launch: ${e.message}"
        }

        val limit = maxBytes.coerceIn(1024, 512_000)
        val stdout = StringBuffer()
        val stderr = StringBuffer()
        val out = Thread { gobble(process.inputStream, stdout, limit) }
        val err = Thread { gobble(process.errorStream, stderr, limit) }
        listOf(out, err).forEach { it.isDaemon = true; it.start() }

        // M-12: record the identity (pid + start time) while the process is
        // known alive, so the group kills below can verify it before
        // signaling. A pid recorded after the process exits could already
        // belong to someone else.
        val processPid = pidOf(process)
        val processStartTime = processPid?.let { processStart(it) }

        val startedAt = System.currentTimeMillis()
        var timedOut = false
        var exit = -1
        try {
            while (true) {
                if (process.waitFor(50, TimeUnit.MILLISECONDS)) {
                    exit = process.exitValue()
                    break
                }
                if (System.currentTimeMillis() - startedAt > timeoutMs) {
                    timedOut = true
                    break
                }
            }
        } catch (e: InterruptedException) {
            // The compatibility transport can cancel one request without stopping
            // the service or other commands. Reuse the existing group cleanup.
            processPid?.let { killGroup(it, processStartTime) }
            process.destroyForcibly()
            runCatching { process.waitFor(200, TimeUnit.MILLISECONDS) }
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
            runCatching { process.outputStream.close() }
            reapZombies()
            throw e
        }

        if (processPid != null && processPid > 0) {
            if (timedOut) {
                killGroup(processPid, processStartTime)
                process.destroyForcibly()
                process.waitFor(200, TimeUnit.MILLISECONDS)
            } else {
                // Command finished normally: clean up any detached/orphan grandchildren in this process group.
                // M-12: this deliberately kills jobs the command detached on
                // purpose (nohup/setsid) — the service must not accumulate
                // orphans it can no longer track. spawnDetached() is the only
                // supported way to run a job that outlives its parent.
                cleanOrphanGroup(processPid, processStartTime)
            }
        }
        reapZombies()

        out.join(300)
        err.join(300)
        reapZombies()

        return buildString {
            append("exit=").append(exit).append('\n')
            append("timeout=").append(if (timedOut) 1 else 0).append('\n')
            append(stdout)
            if (stdout.isNotEmpty() && !stdout.endsWith("\n")) append('\n')
            append(STDERR_SEPARATOR).append('\n')
            append(stderr)
        }
    }

    private fun gobble(stream: java.io.InputStream, into: StringBuffer, max: Int) {
        try {
            val buf = CharArray(4096)
            stream.bufferedReader().use { reader ->
                while (true) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    synchronized(into) {
                        if (into.length < max) {
                            val toAppend = minOf(n, max - into.length)
                            into.append(buf, 0, toAppend)
                        }
                    }
                }
            }
        } catch (error: Exception) {
            // F-04 (1.0.0): a broken stream used to fail silently and the
            // caller could not tell a truncated capture from a complete one.
            // Log the failure class only — never stream content, which may
            // carry command output. The partial capture is preserved as-is.
            Log.d(TAG, "gobble: leitura do stream terminou com erro (${error::class.java.simpleName}); saída parcial preservada.")
        }
    }

    /**
     * M-12: the same start-time identity check killProcess() already does,
     * before signaling a whole group. [expectedStart] is field 21 of
     * /proc/<pid>/stat, recorded while the process was known alive. When the
     * leader already exited (no /proc entry), the group is only signaled when
     * it still has members — a reused pid would have its own /proc entry with
     * a different start time, or no group at all.
     */
    private fun verifyGroupIdentity(pid: Int, expectedStart: String?): Boolean {
        val current = processStart(pid)
        if (current != null) {
            if (expectedStart == null) {
                Log.w(TAG, "Refusing group kill for pid $pid: start time was never recorded, cannot verify identity.")
                return false
            }
            if (current != expectedStart) {
                Log.w(TAG, "Refusing group kill for pid $pid: start time changed ($current != $expectedStart), pid was reused.")
                return false
            }
            return true
        }
        // Leader is gone: only proceed when the group still has live members.
        return groupHasMembers(pid)
    }

    /** True when at least one /proc process still has [pid] as its process group. */
    private fun groupHasMembers(pid: Int): Boolean {
        val proc = File("/proc")
        val pidDirs = proc.listFiles { f -> f.isDirectory && f.name.all { it.isDigit() } } ?: return false
        for (dir in pidDirs) {
            val stat = runCatching { File(dir, "stat").readText() }.getOrNull() ?: continue
            val lastParen = stat.lastIndexOf(')')
            if (lastParen <= 0 || lastParen + 2 >= stat.length) continue
            val tokens = stat.substring(lastParen + 2).trimStart().split(' ')
            // tokens after ") ": state, ppid, pgrp, session, ...
            if (tokens.size >= 3 && tokens[2].toIntOrNull() == pid) return true
        }
        return false
    }

    private fun killGroup(pid: Int, expectedStart: String? = null) {
        if (!verifyGroupIdentity(pid, expectedStart)) return
        runCatching { android.system.Os.kill(-pid, android.system.OsConstants.SIGKILL) }
        val killBin = if (File("/system/bin/kill").exists()) "/system/bin/kill" else "kill"
        runCatching {
            val k = Runtime.getRuntime().exec(arrayOf(killBin, "-9", "-$pid"))
            k.waitFor(100, TimeUnit.MILLISECONDS)
        }
        val pkillBin = if (File("/system/bin/pkill").exists()) "/system/bin/pkill" else "pkill"
        runCatching {
            val pkillS = Runtime.getRuntime().exec(arrayOf(pkillBin, "-9", "-s", pid.toString()))
            pkillS.waitFor(100, TimeUnit.MILLISECONDS)
        }
        runCatching {
            val pkillP = Runtime.getRuntime().exec(arrayOf(pkillBin, "-9", "-P", pid.toString()))
            pkillP.waitFor(100, TimeUnit.MILLISECONDS)
        }
        runCatching { android.system.Os.kill(pid, android.system.OsConstants.SIGKILL) }
        runCatching {
            val k = Runtime.getRuntime().exec(arrayOf(killBin, "-9", pid.toString()))
            k.waitFor(100, TimeUnit.MILLISECONDS)
        }
    }

    private fun cleanOrphanGroup(pid: Int, expectedStart: String? = null) {
        if (!verifyGroupIdentity(pid, expectedStart)) return
        runCatching { android.system.Os.kill(-pid, android.system.OsConstants.SIGKILL) }
        val killBin = if (File("/system/bin/kill").exists()) "/system/bin/kill" else "kill"
        runCatching {
            val k = Runtime.getRuntime().exec(arrayOf(killBin, "-9", "-$pid"))
            k.waitFor(100, TimeUnit.MILLISECONDS)
        }
        val pkillBin = if (File("/system/bin/pkill").exists()) "/system/bin/pkill" else "pkill"
        runCatching {
            val pkillS = Runtime.getRuntime().exec(arrayOf(pkillBin, "-9", "-s", pid.toString()))
            pkillS.waitFor(100, TimeUnit.MILLISECONDS)
        }
    }

    companion object {
        /** Marks where captured stdout ends and stderr begins in exec() results. */
        const val STDERR_SEPARATOR = "<<<HARNESS_STDERR>>>"

        private const val TAG = "NexcodeUserService"

        /** The app's package ids (release and debug): the only UIDs allowed to transact (C-02). */
        private val APP_PACKAGE_IDS = listOf("com.x4r.nexcode", "com.x4r.nexcode.debug")

        /** Identity probe: the liveness check the app runs while execution is paused. */
        private val IDENTITY_PROBE = arrayOf("/system/bin/sh", "-c", "id -u")

        /** M-13: hard ceiling for a single exec (10 minutes). */
        const val MAX_TIMEOUT_MS = 600_000

        /** M-13: how many execs may run at once; further calls are rejected explicitly. */
        const val MAX_CONCURRENT_COMMANDS = 8

        /** Cap on tracked detached jobs; further spawns are rejected. */
        const val MAX_DETACHED_JOBS = 32

        /** Cap on pending command reservations. */
        const val MAX_PENDING_REGISTRATIONS = 32

        /** Environment keys a privileged child may receive (same allowlist as the app-side runPrivileged). */
        val SAFE_ENVIRONMENT_KEYS = setOf("LANG", "LC_ALL", "LC_CTYPE", "TERM", "COLORTERM")
    }
}
