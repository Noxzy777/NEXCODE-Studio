package com.x4r.nexcode.core.env

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/** Installs an OCI distribution with the upstream Termux PRoot-Distro command-line tool. */
class PocketLinuxDistroInstaller(
    private val prefix: File,
    private val supportedAbis: () -> List<String> = { android.os.Build.SUPPORTED_ABIS.toList() },
    /**
     * BASELINE (0.9.9): free-space probe, injectable so tests can run on a
     * small tmpfs without weakening the production requirement. The default
     * is the real [File.usableSpace]; the 512 MiB minimum itself is unchanged
     * and still enforced — a test that injects a small value must fail.
     */
    private val freeSpaceBytes: (File) -> Long = { it.usableSpace }
) {
    data class InstallResult(
        val distribution: PocketLinuxDistribution,
        val rootfs: File,
        val alreadyInstalled: Boolean,
        val outputTail: List<String>,
        /** The OCI digest this install is pinned to (M-03), "" when unpinned. */
        val imageDigest: String = ""
    )

    suspend fun install(
        distribution: PocketLinuxDistribution,
        onOutput: (String) -> Unit = {}
    ): InstallResult = withContext(Dispatchers.IO) {
        val root = prefix.canonicalFile
        val python = File(root, "bin/python")
        val proot = File(root, "bin/proot")
        val cli = File(root, "bin/proot-distro")
        require(python.isFile && python.canExecute()) { "Python não está instalado no prefixo. Instale a base Termux do Pocket Linux." }
        require(proot.isFile && proot.canExecute()) { "PRoot não está instalado no prefixo. Instale a base Termux do Pocket Linux." }
        require(cli.isFile) { "proot-distro não está instalado. Instale a base Termux do Pocket Linux." }

        val rootfs = distribution.rootfs(root)
        if (rootfs.isDirectory) {
            distribution.validateRootfs(rootfs, root)
            return@withContext InstallResult(distribution, rootfs, true, emptyList(), distribution.pinnedDigest.orEmpty())
        }

        val available = freeSpaceBytes(root)
        if (available > 0L) require(available >= MIN_FREE_SPACE_BYTES) {
            "Espaço livre insuficiente para ${distribution.displayName}: são necessários pelo menos 512 MiB no armazenamento privado."
        }
        val architecture = PocketLinuxDistribution.architectureFor(supportedAbis())
        val home = File(root, "home/nexcode").apply { check(isDirectory || mkdirs()) }
        val temp = File(root, "tmp").apply { check(isDirectory || mkdirs()) }
        val logs = File(temp, "nexcode-proot-distro-${distribution.id}.log")
        logs.delete()

        val command = listOf(
            python.absolutePath,
            cli.absolutePath,
            "install",
            "--name", distribution.containerName,
            "--architecture", architecture,
            // M-03 (0.9.9): digest-pinned reference, so proot-distro fetches
            // the index/manifest/config/layers by digest and verifies every
            // document against it instead of trusting a moving tag over TLS.
            distribution.installReference()
        )
        // M-03 (0.9.9): local record of which digest was installed. The app
        // has no log sink; the install output stream is the record, and the
        // same digest is returned in InstallResult.imageDigest.
        onOutput("Imagem OCI fixada por digest: ${distribution.installReference()}")
        val builder = ProcessBuilder(command)
            .directory(root)
            .redirectErrorStream(true)
            .redirectOutput(logs)
        builder.environment().putAll(PocketLinuxRuntime.prootDistroEnvironment(root, home, proot))
        val process = builder.start()
        val context = currentCoroutineContext()
        val collected = mutableListOf<String>()

        try {
            RandomAccessFile(logs, "r").use { reader ->
                while (process.isAlive || reader.filePointer < logs.length()) {
                    context.ensureActive()
                    val line = reader.readLine()
                    if (line != null) {
                        val decoded = String(line.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                        collected += decoded
                        onOutput(decoded)
                        if (collected.size > MAX_LOG_LINES) collected.removeAt(0)
                    } else if (process.isAlive) {
                        process.waitFor(POLL_INTERVAL_MS, TimeUnit.MILLISECONDS)
                    }
                }
            }
            val exitCode = process.waitFor()
            check(exitCode == 0) {
                "proot-distro encerrou com código $exitCode. ${collected.takeLast(12).joinToString(" | ")}" 
            }
            distribution.validateRootfs(rootfs, root)
            InstallResult(distribution, rootfs.canonicalFile, false, collected.toList(), distribution.pinnedDigest.orEmpty())
        } catch (cancelled: CancellationException) {
            process.destroy()
            if (!process.waitFor(CANCEL_GRACE_MS, TimeUnit.MILLISECONDS)) process.destroyForcibly()
            throw cancelled
        } catch (error: Exception) {
            if (process.isAlive) {
                process.destroy()
                if (!process.waitFor(CANCEL_GRACE_MS, TimeUnit.MILLISECONDS)) process.destroyForcibly()
            }
            if (error is IllegalStateException && error.message?.contains("proot-distro encerrou") == true) throw error
            // 0.9.9 (coordenador, segunda auditoria R-6): the nested message
            // is dropped — it can carry absolute paths; the caller surfaces
            // a redacted errorDetail instead. The proot output tail stays
            // (it is redacted + path-stripped downstream by errorDetailFor).
            throw IllegalStateException(
                "Falha ao instalar ${distribution.displayName}. " +
                    collected.takeLast(12).joinToString(" | "),
                error
            )
        } finally {
            logs.delete()
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 200L
        private const val CANCEL_GRACE_MS = 1_500L
        private const val MAX_LOG_LINES = 200
        private const val MIN_FREE_SPACE_BYTES = 512L * 1024L * 1024L
    }
}
