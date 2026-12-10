package com.x4r.nexcode.core.env

import java.io.File

/** Launches a real app-private PRoot-Distro container; PRoot identity emulation is not Android root. */
object PocketLinuxRuntime {
    data class LaunchSpec(
        val executable: String,
        val arguments: List<String>,
        val environment: Map<String, String>,
        val workingDirectory: File,
        val guestRoot: File,
        val guestHome: File
    )

    fun prepare(
        prefix: File,
        distribution: PocketLinuxDistribution,
        workspaceDirectory: File
    ): LaunchSpec {
        val prefixRoot = prefix.canonicalFile
        val python = File(prefixRoot, "bin/python")
        val proot = File(prefixRoot, "bin/proot")
        val prootDistro = File(prefixRoot, "bin/proot-distro")
        require(python.isFile && python.canExecute()) {
            "Python não está instalado no prefixo privado. Instale a base Pocket Linux primeiro."
        }
        require(proot.isFile && proot.canExecute()) {
            "PRoot não está instalado no prefixo privado. Instale a base Pocket Linux primeiro."
        }
        require(prootDistro.isFile) {
            "proot-distro não está instalado. Instale a base Pocket Linux primeiro."
        }

        val rootfs = distribution.rootfs(prefixRoot)
        distribution.validateRootfs(rootfs, prefixRoot)
        val workspace = workspaceDirectory.canonicalFile
        require(workspace.isDirectory || workspace.mkdirs()) {
            "Não foi possível criar o diretório privado /workspace."
        }
        val termuxHome = File(prefixRoot, "home/nexcode").apply {
            require(isDirectory || mkdirs()) { "Não foi possível criar o HOME privado do ambiente Linux." }
        }
        File(prefixRoot, "tmp").apply {
            require(isDirectory || mkdirs()) { "Não foi possível criar o diretório temporário do ambiente Linux." }
        }
        val guestCommand = distribution.guestShell(rootfs, prefixRoot)

        // Invoke the Python entry point explicitly because the upstream Termux launcher shebang
        // normally points at the official com.termux prefix, not this app-private prefix.
        val args = mutableListOf(
            prootDistro.absolutePath,
            "login",
            "--isolated",
            "--bind", "${workspace.absolutePath}:/workspace",
            "--work-dir", "/workspace",
            distribution.containerName,
            "--"
        )
        args += guestCommand

        return LaunchSpec(
            executable = python.absolutePath,
            arguments = args,
            environment = prootDistroEnvironment(prefixRoot, termuxHome, proot),
            workingDirectory = workspace,
            guestRoot = rootfs.canonicalFile,
            guestHome = File(rootfs, "root")
        )
    }

    fun prootDistroEnvironment(prefix: File, termuxHome: File, proot: File): Map<String, String> {
        val prefixPath = prefix.canonicalPath
        val homePath = termuxHome.canonicalPath
        return mapOf(
            "HOME" to homePath,
            "PREFIX" to prefixPath,
            "TERMUX_PREFIX" to prefixPath,
            "TERMUX__PREFIX" to prefixPath,
            "TERMUX__HOME" to homePath,
            // L-17 (0.9.9): no app version is passed into the guest
            // environment. TERMUX_VERSION / TERMUX_APP__APP_VERSION_NAME are
            // deliberately absent: proot-distro 5.x defaults TERMUX_VERSION
            // to "unknown" when neither is set, so nothing here depends on
            // them and the guest can no longer read the exact app version.
            "TERMUX_APP__PACKAGE_NAME" to "com.x4r.nexcode",
            "PD_PROOT_BIN" to proot.canonicalPath,
            "PATH" to "$prefixPath/bin:/system/bin:/system/xbin",
            "LD_LIBRARY_PATH" to "$prefixPath/lib:$prefixPath/libexec",
            "TMPDIR" to "$prefixPath/tmp",
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8"
        )
    }
}
