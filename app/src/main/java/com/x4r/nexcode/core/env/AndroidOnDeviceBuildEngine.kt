package com.x4r.nexcode.core.env

import com.x4r.nexcode.core.tools.pidOfProcess
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Executes a project's Gradle wrapper in an app-private staged workspace.
 * This engine does not install the Linux/JDK/SDK prerequisites: it checks for them and reports
 * an actionable failure instead of simulating a successful build.
 *
 * H-09 (0.9.9): this engine is NOT a sandbox. Compiling a project executes
 * that project's `gradlew` and Gradle scripts with the app UID, with network
 * access and access to the app's whole private storage. Compiling an
 * untrusted project executes its code. Mitigations here are containment of
 * the runaway case only: a configurable build timeout ([buildTimeoutMs],
 * default 60 minutes) and a [cancel] that kills the whole build process
 * group, not just the launcher shell. Do not present a build as contained.
 */
class AndroidOnDeviceBuildEngine(
    private val linuxPrefix: File,
    private val androidSdkRoot: File,
    private val outputDirectory: File,
    /**
     * H-09 (0.9.9): wall-clock limit for a build. When it expires the whole
     * build process group is killed and [build] fails instead of running
     * forever. On-device Gradle builds are slow; 60 minutes is a guard
     * against a hung or hostile build, not a performance target.
     */
    private val buildTimeoutMs: Long = DEFAULT_BUILD_TIMEOUT_MS
) {
    @Volatile private var activeProcess: Process? = null
    @Volatile private var activeSessionLeader = false
    @Volatile private var cancellationRequested = false
    @Volatile private var timedOut = false

    fun cancel() {
        cancellationRequested = true
        activeProcess?.let { process ->
            // M-15: kill the whole build process group (Gradle workers,
            // aapt2, forked children), not just the launcher shell.
            killProcessTree(process, activeSessionLeader)
        }
    }

    fun build(projectDirectory: File, onLog: (String) -> Unit = {}): File {
        cancellationRequested = false
        timedOut = false
        require(buildTimeoutMs > 0) { "O tempo limite do build precisa ser positivo." }
        require(projectDirectory.isDirectory) { "A cópia temporária do projeto não existe." }
        val wrapper = File(projectDirectory, "gradlew")
        require(wrapper.isFile) { "Este workspace não contém gradlew. O Build Engine exige um projeto com Gradle Wrapper." }
        require(File(projectDirectory, "settings.gradle").isFile || File(projectDirectory, "settings.gradle.kts").isFile) {
            "settings.gradle ou settings.gradle.kts não foi encontrado na raiz do projeto."
        }

        val javaHome = AndroidBuildToolchain.javaHome(linuxPrefix)
            ?: throw IllegalStateException("JDK não encontrado no prefix Linux do NEXCODE. Instale openjdk-21 antes de compilar.")
        val javaBinary = File(javaHome, "bin/java")
        require(javaBinary.isFile) { "Java não está completo em ${javaHome.path}." }
        val buildToolsSetup = AndroidBuildToolchain.configureBuildTools(linuxPrefix, androidSdkRoot)
        val missingTools = AndroidBuildToolchain.buildEngineMissing(linuxPrefix, androidSdkRoot)
        require(missingTools.isEmpty()) {
            "Toolchain Android incompleta. Faltam: ${missingTools.joinToString()}. Instale a base Termux e a plataforma Android 36 antes do Build."
        }
        require(buildToolsSetup.ready) {
            "Não foi possível preparar o overlay nativo do Android Build Tools: ${buildToolsSetup.missing.joinToString()}."
        }

        outputDirectory.mkdirs()
        val gradleHome = File(outputDirectory, "gradle-home").apply { mkdirs() }
        val tempDirectory = File(outputDirectory, "tmp").apply { mkdirs() }
        val useSetsid = File("/system/bin/setsid").exists()
        val command = buildCommand(wrapper, buildToolsSetup.directory, useSetsid)
        onLog("Build Engine: staging pronto; iniciando Gradle Wrapper.")
        onLog("JDK: ${javaHome.path}")
        onLog("Android SDK: ${androidSdkRoot.path}")
        onLog("Android Build Tools overlay: ${buildToolsSetup.directory.path} (native Termux tools)")
        onLog("Build Engine: tempo limite de ${buildTimeoutMs / 60_000} minutos; cancelar mata todo o grupo de processos do build.")

        val builder = ProcessBuilder(command)
            .directory(projectDirectory)
            .redirectErrorStream(true)
        val environment = builder.environment()
        environment["HOME"] = outputDirectory.absolutePath
        environment["TMPDIR"] = tempDirectory.absolutePath
        environment["JAVA_HOME"] = javaHome.absolutePath
        environment["ANDROID_HOME"] = androidSdkRoot.absolutePath
        environment["ANDROID_SDK_ROOT"] = androidSdkRoot.absolutePath
        environment["PREFIX"] = linuxPrefix.absolutePath
        environment["TERMUX_PREFIX"] = linuxPrefix.absolutePath
        environment["TERMUX__PREFIX"] = linuxPrefix.absolutePath
        environment["GRADLE_USER_HOME"] = gradleHome.absolutePath
        environment["PATH"] = "${linuxPrefix.absolutePath}/bin:/system/bin:/system/xbin"
        environment["LD_LIBRARY_PATH"] = AndroidBuildToolchain.libraryPath(javaHome.absolutePath, linuxPrefix.absolutePath)
        environment["JAVA_OPTS"] = "-Xmx1536m -Dfile.encoding=UTF-8 -XX:ActiveProcessorCount=4"
        environment["GRADLE_OPTS"] = "-Dorg.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8 -Dorg.gradle.workers.max=2"

        val process = builder.start()
        activeProcess = process
        activeSessionLeader = useSetsid
        // Race: cancel() may have run between start() and the assignment
        // above (activeProcess was still null, so nothing was killed).
        // Re-check here so a cancel issued in that window still kills
        // the build instead of leaving it orphaned.
        if (cancellationRequested) {
            killProcessTree(process, useSetsid)
            throw CancellationException("Build cancelado pelo usuário.")
        }
        val watchdog = startTimeoutWatchdog(process, useSetsid, buildTimeoutMs) { timedOut = true }
        try {
            process.inputStream.bufferedReader().use { reader ->
                while (true) {
                    if (cancellationRequested) throw CancellationException("Build cancelado pelo usuário.")
                    if (timedOut) throw IllegalStateException(
                        "Build excedeu o tempo limite de ${buildTimeoutMs / 60_000} minutos e foi interrompido."
                    )
                    val line = reader.readLine() ?: break
                    onLog(line)
                }
            }
            val exitCode = process.waitFor()
            if (cancellationRequested) throw CancellationException("Build cancelado pelo usuário.")
            if (timedOut) throw IllegalStateException(
                "Build excedeu o tempo limite de ${buildTimeoutMs / 60_000} minutos e foi interrompido."
            )
            if (exitCode != 0) throw IllegalStateException("Gradle encerrou com código $exitCode. Consulte Output para ver os erros acima.")

            val apk = File(projectDirectory, "app/build/outputs/apk/debug").listFiles()
                .orEmpty()
                .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }
                ?: throw IllegalStateException("Gradle terminou sem erro, mas nenhum APK debug foi encontrado.")
            val destination = File(outputDirectory, "nexcode-${System.currentTimeMillis()}-debug.apk")
            apk.copyTo(destination, overwrite = true)
            onLog("APK gerado: ${destination.name} (${destination.length()} bytes).")
            return destination
        } finally {
            watchdog.interrupt()
            activeProcess = null
            activeSessionLeader = false
        }
    }

    companion object {
        /** H-09: default wall-clock limit for a build (60 minutes). */
        const val DEFAULT_BUILD_TIMEOUT_MS = 60L * 60 * 1000

        private const val KILL_WAIT_MS = 200L

        internal fun buildCommand(
            wrapper: File,
            buildToolsDirectory: File,
            useSetsid: Boolean = File("/system/bin/setsid").exists()
        ): List<String> {
            val gradle = listOf(
                "/system/bin/sh", wrapper.absolutePath,
                "--no-daemon", "--max-workers=2",
                "-Pandroid.aapt2FromMavenOverride=${File(buildToolsDirectory, "aapt2").absolutePath}",
                "assembleDebug"
            )
            if (!useSetsid) return gradle
            // M-15: run the build as a session leader so cancel()/timeout can
            // signal the whole process group (-pid) instead of only the
            // launcher shell. Same wrapping the Shizuku service uses for its
            // commands; without setsid, -pid would name a group that does
            // not exist and the group kill would silently do nothing.
            return listOf("/system/bin/setsid", "/system/bin/sh", "-c", "exec \"\$@\"", "sh") + gradle
        }

        /**
         * H-09: watchdog that kills the build when [timeoutMs] elapses. The
         * thread only sleeps; it is interrupted as soon as the build ends,
         * so it never outlives the build it guards.
         */
        internal fun startTimeoutWatchdog(
            process: Process,
            sessionLeader: Boolean,
            timeoutMs: Long,
            onTimeout: () -> Unit
        ): Thread {
            return Thread {
                try {
                    Thread.sleep(timeoutMs)
                    if (process.isAlive) {
                        onTimeout()
                        killProcessTree(process, sessionLeader)
                    }
                } catch (_: InterruptedException) {
                    // Build finished (or was cancelled) before the deadline.
                }
            }.apply { isDaemon = true; name = "nexcode-build-watchdog"; start() }
        }

        /**
         * M-15: kills a build process and its whole tree. When the process
         * was started as a session leader (setsid), the process group is
         * signalled first (SIGKILL to -pid), then the leader itself; children
         * that escaped the group are reaped by parent PID as a best effort.
         * Never signals PID 0/1 and never throws: every step is best-effort
         * and a failed signal must not mask the build result.
         */
        internal fun killProcessTree(process: Process, sessionLeader: Boolean) {
            // [pidOfProcess]: the compile-time android.jar has no Process.pid().
            val pid = pidOfProcess(process) ?: return
            if (pid <= 0) return
            val pidInt = pid
            if (sessionLeader) {
                runCatching { android.system.Os.kill(-pidInt, android.system.OsConstants.SIGKILL) }
                runCatching {
                    Runtime.getRuntime().exec(arrayOf(killBinary(), "-9", "-$pidInt"))
                        .waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS)
                }
                runCatching {
                    Runtime.getRuntime().exec(arrayOf(pkillBinary(), "-9", "-s", pidInt.toString()))
                        .waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS)
                }
            }
            runCatching {
                Runtime.getRuntime().exec(arrayOf(pkillBinary(), "-9", "-P", pidInt.toString()))
                    .waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS)
            }
            runCatching { android.system.Os.kill(pidInt, android.system.OsConstants.SIGKILL) }
            runCatching { process.destroyForcibly() }
        }

        private fun killBinary(): String =
            if (File("/system/bin/kill").exists()) "/system/bin/kill" else "kill"

        private fun pkillBinary(): String =
            if (File("/system/bin/pkill").exists()) "/system/bin/pkill" else "pkill"
    }
}
