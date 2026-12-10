// Local Termux package metadata parser, symlink relocation and real on-device prefix status.
// The network installer and constrained .deb extractor live in TermuxPackageInstaller.kt
// and DebArchiveInstaller.kt; this file remains the pure metadata/state layer.

package com.x4r.nexcode.core.env

import java.io.File

data class PkgMeta(
    val name: String,
    val version: String,
    val depends: List<String>,
    val filename: String,
    val size: Long,
    val sha256: String,
    val description: String = "",
    val installedSize: Long = 0L,
    val provides: List<String> = emptyList()
)

/** Parses the Debian Packages index served by the Termux repository. */
object PackageIndex {
    fun parse(text: String): Map<String, PkgMeta> {
        val out = mutableMapOf<String, PkgMeta>()
        text.replace("\r\n", "\n").replace("\r", "\n").split(Regex("\\n[ \t]*\\n+")).forEach packageBlock@ { block ->
            val fields = mutableMapOf<String, String>()
            var current: String? = null
            block.lines().forEach lineBlock@ { line ->
                when {
                    line.isEmpty() -> Unit
                    line.startsWith(" ") -> {
                        val key = current ?: return@lineBlock
                        fields[key] = (fields[key] ?: "") + "\n" + line.trim()
                    }
                    else -> {
                        val i = line.indexOf(':')
                        if (i > 0) {
                            val key = line.substring(0, i)
                            current = key
                            fields[key] = line.substring(i + 1).trim()
                        }
                    }
                }
            }
            val name = fields["Package"] ?: return@packageBlock
            val filename = fields["Filename"] ?: return@packageBlock
            val depends = listOf(fields["Pre-Depends"], fields["Depends"]).filterNotNull().joinToString(",")
                .split(',')
                .map { clause ->
                    clause.replace(Regex("\\s*\\([^)]*\\)"), "")
                        .replace(Regex("\\s*\\[[^]]*]"), "")
                        .split('|')
                        .map { it.trim().substringBefore(':').trim() }
                        .filter(String::isNotBlank)
                        .joinToString("|")
                }
                .filter { it.isNotBlank() }
            val desc = fields["Description"]?.lines()?.firstOrNull()?.trim().orEmpty()
            out[name] = PkgMeta(
                name = name,
                version = fields["Version"] ?: "",
                depends = depends,
                filename = filename,
                size = fields["Size"]?.toLongOrNull() ?: 0L,
                sha256 = fields["SHA256"] ?: "",
                description = desc,
                installedSize = fields["Installed-Size"]?.toLongOrNull() ?: 0L,
                provides = (fields["Provides"] ?: "").split(',').map {
                    it.replace(Regex("\\s*\\([^)]*\\)"), "").trim().substringBefore(':').trim()
                }.filter(String::isNotBlank)
            )
        }
        return out
    }

    /** Resolves [wanted] package names (with transitive deps) against [index]. Unknown names are reported, not guessed. */
    fun resolve(wanted: Collection<String>, index: Map<String, PkgMeta>): Pair<List<PkgMeta>, List<String>> {
        val resolved = LinkedHashMap<String, PkgMeta>()
        val missing = mutableListOf<String>()
        val visited = mutableSetOf<String>()
        fun visit(name: String) {
            val meta = index[name] ?: run { if (name !in missing) missing += name; return }
            if (name in visited) return
            visited += name
            meta.depends.forEach { expression ->
                val alternatives = expression.split('|').filter(String::isNotBlank)
                val selected = alternatives.firstNotNullOfOrNull { alternative ->
                    index[alternative]?.name ?: index.values.firstOrNull { alternative in it.provides }?.name
                }
                if (selected == null) {
                    val unresolved = alternatives.firstOrNull().orEmpty()
                    if (unresolved.isNotBlank() && unresolved !in missing) missing += unresolved
                } else visit(selected)
            }
            resolved[name] = meta
        }
        wanted.forEach(::visit)
        return resolved.values.toList() to missing
    }
}

/**
 * Termux packages ship absolute symlinks into their own build prefix
 * (/data/data/com.termux/files/usr/...); inside this app's prefix those
 * dangle. Rewrites them as paths relative to the link's directory.
 */
object TermuxLinkRewrite {
    private const val TERMUX_USR = "/data/data/com.termux/files/usr/"

    /** @return rewritten relative target, or null when nothing needs rewriting. */
    fun relativeTarget(linkName: String, linkPath: String): String? {
        if (!linkName.startsWith(TERMUX_USR)) return null
        val inside = linkName.removePrefix(TERMUX_USR)
        val parent = java.nio.file.Paths.get(linkPath).parent ?: java.nio.file.Paths.get("")
        return parent.relativize(java.nio.file.Paths.get(inside)).toString()
    }
}

/** Honest state of the app-private Termux-compatible prefix. */
enum class LinuxEnvironmentState {
    NOT_INSTALLED, INSTALLING, INSTALLED, BROKEN, EXTRACTION_BLOCKED
}

data class LinuxEnvironmentStatus(
    val state: LinuxEnvironmentState,
    val prefix: File,
    val installedPackages: List<String> = emptyList(),
    val detail: String
) {
    val bashPresent: Boolean get() = File(prefix, "bin/bash").isFile
    val gitPresent: Boolean get() = File(prefix, "bin/git").isFile
}

/**
 * Legacy synchronous installer contract retained for existing callers.
 * The active 0.6.0 Settings flow uses [TermuxPackageInstaller] on Dispatchers.IO;
 * this synchronous adapter intentionally refuses to fake a completed install.
 */
interface LinuxEnvironmentInstaller {
    fun status(prefix: File): LinuxEnvironmentStatus
    fun install(prefix: File, packages: List<String>): LinuxEnvironmentStatus
}

/** Detects the app-private Termux-compatible prefix on disk. */
class LocalLinuxEnvironment : LinuxEnvironmentInstaller {
    override fun status(prefix: File): LinuxEnvironmentStatus {
        if (!prefix.isDirectory) {
            return LinuxEnvironmentStatus(LinuxEnvironmentState.NOT_INSTALLED, prefix, detail = "Prefix Linux não instalado em ${prefix.path}.")
        }
        val installed = listOf("bash", "git", "python", "python3", "node", "proot", "proot-distro", "openjdk-21")
            .filter { File(prefix, "bin/$it").isFile }
        val hasInstallRecord = File(prefix, ".nexcode/installed-packages").isFile
        return if (installed.isEmpty() && hasInstallRecord) {
            LinuxEnvironmentStatus(LinuxEnvironmentState.BROKEN, prefix, detail = "Há um registro de instalação, mas nenhum executável-base foi encontrado no prefixo.")
        } else if (installed.isEmpty()) {
            LinuxEnvironmentStatus(LinuxEnvironmentState.NOT_INSTALLED, prefix, detail = "Prefix Linux não instalado em ${prefix.path} (nenhum pacote esperado encontrado).")
        } else {
            LinuxEnvironmentStatus(LinuxEnvironmentState.INSTALLED, prefix, installed, "Prefix Termux instalado (${installed.joinToString()}).")
        }
    }

    override fun install(prefix: File, packages: List<String>): LinuxEnvironmentStatus {
        return LinuxEnvironmentStatus(
            LinuxEnvironmentState.EXTRACTION_BLOCKED,
            prefix,
            detail = "Use o instalador assíncrono TermuxPackageInstaller na interface para baixar e verificar os pacotes."
        )
    }
}
