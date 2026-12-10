package com.x4r.nexcode.core.env

import java.io.File

/** Supported OCI Linux distributions provisioned by the upstream Termux PRoot-Distro tool. */
enum class PocketLinuxDistribution(
    val id: String,
    val displayName: String,
    val imageReference: String,
    val containerName: String,
    val expectedOsReleaseId: String,
    /**
     * M-03 (0.9.9): digest of the multi-arch OCI image index this release is
     * pinned to (fetched 2026-12-09 from Docker Hub's registry API). The
     * install passes `imageReference@pinnedDigest` to proot-distro, so the
     * tool fetches every document by digest and verifies the index, the
     * architecture manifest, the image config and every layer against it —
     * a tag alone would let a compromised registry (or a MITM with a valid
     * TLS certificate) substitute a different image under the same tag.
     *
     * The pin freezes the image at the 2026-12-09 build: the guest still
     * needs `apt upgrade` after install (proot-distro's own security note),
     * and the pin must be refreshed deliberately when a newer image is
     * wanted — re-run the registry lookup (`GET /v2/library/<name>/manifests/<tag>`
     * with `Accept: application/vnd.oci.image.index.v1+json`, read the
     * `docker-content-digest` response header) and update the constant
     * below. Never "refresh" the pin by dropping it: an unpinned tag is the
     * vulnerability this field closes.
     */
    val pinnedDigest: String? = null
) {
    DEBIAN_TRIXIE(
        id = "debian",
        displayName = "Debian 13 (Trixie)",
        imageReference = "debian:trixie",
        containerName = "nexcode-debian",
        expectedOsReleaseId = "debian",
        pinnedDigest = "sha256:3cda3ca472ce45507a5109c6a3907093e24d9ae67d55954c9a07a45665dafba2"
    ),
    UBUNTU_26_04(
        id = "ubuntu",
        displayName = "Ubuntu 26.04 LTS",
        imageReference = "ubuntu:26.04",
        containerName = "nexcode-ubuntu",
        expectedOsReleaseId = "ubuntu",
        pinnedDigest = "sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd"
    );

    /** The reference passed to `proot-distro install`: tag pinned by digest when a pin exists. */
    fun installReference(): String =
        if (pinnedDigest != null) "$imageReference@$pinnedDigest" else imageReference

    fun rootfs(prefix: File): File = File(
        prefix.canonicalFile,
        "var/lib/proot-distro/containers/$containerName/rootfs"
    )

    /** Refuses symlink redirection anywhere between the app-private prefix and the rootfs. */
    fun validateRootfs(rootfs: File, trustedPrefix: File? = null) {
        if (trustedPrefix != null) {
            val prefixRoot = trustedPrefix.canonicalFile
            val expected = File(prefixRoot, "var/lib/proot-distro/containers/$containerName/rootfs")
            require(rootfs.absoluteFile.toPath().normalize() == expected.absoluteFile.toPath().normalize()) {
                "O rootfs não está no caminho privado esperado para $displayName."
            }
            var current = prefixRoot
            listOf("var", "lib", "proot-distro", "containers", containerName, "rootfs").forEach { segment ->
                current = File(current, segment)
                require(!java.nio.file.Files.isSymbolicLink(current.toPath())) {
                    "O caminho do rootfs contém um link simbólico: $segment."
                }
            }
        }
        require(!java.nio.file.Files.isSymbolicLink(rootfs.toPath())) {
            "O rootfs da distribuição não pode ser um link simbólico."
        }
        val canonicalRootfs = rootfs.canonicalFile
        val containerDirectory = rootfs.parentFile?.canonicalFile
            ?: throw IllegalStateException("Diretório do rootfs inválido.")
        require(canonicalRootfs.path == File(containerDirectory, "rootfs").path) {
            "O rootfs da distribuição aponta para fora do diretório privado esperado."
        }
        require(canonicalRootfs.isDirectory) {
            "$displayName ainda não está instalado. O rootfs da distribuição não existe."
        }
        val manifestFile = File(containerDirectory, "manifest.json")
        require(!java.nio.file.Files.isSymbolicLink(manifestFile.toPath())) {
            "O manifesto OCI não pode ser um link simbólico."
        }
        require(manifestFile.isFile) {
            "$displayName não possui o manifesto OCI de instalação do PRoot-Distro."
        }
        val manifestText = manifestFile.readText()
        val recordedImage = Regex("\"image_ref\"\\s*:\\s*\"([^\"]+)\"")
            .find(manifestText)?.groupValues?.get(1)
        // The manifest records exactly the reference the install was given:
        // the plain tag for installs made before digest pinning (0.9.9), or
        // the digest-pinned reference for installs made after it. Anything
        // else — a different tag, a different digest — is refused.
        require(recordedImage == imageReference || recordedImage == installReference()) {
            "O manifesto do container não corresponde à imagem $imageReference."
        }

        val releaseFile = File(canonicalRootfs, "etc/os-release")
        require(releaseFile.isFile) {
            "$displayName não foi inicializado: /etc/os-release está ausente."
        }
        val release = parseOsRelease(releaseFile.readText())
        require(release["ID"] == expectedOsReleaseId) {
            "A distribuição instalada não corresponde a $displayName (ID=${release["ID"] ?: "desconhecido"})."
        }
        val shell = listOf("bin/bash", "bin/sh", "usr/bin/bash", "usr/bin/sh")
            .map { File(canonicalRootfs, it) }
            .firstOrNull { it.isFile && it.canExecute() }
        require(shell != null) {
            "$displayName não possui um shell executável em /bin ou /usr/bin."
        }
    }

    fun guestShell(rootfs: File, trustedPrefix: File? = null): List<String> {
        validateRootfs(rootfs, trustedPrefix)
        val candidates = listOf("/bin/bash", "/bin/sh", "/usr/bin/bash", "/usr/bin/sh")
        val selected = candidates.first { guestPath ->
            File(rootfs, guestPath.removePrefix("/")).let { it.isFile && it.canExecute() }
        }
        return if (selected.endsWith("bash")) listOf(selected, "--login") else listOf(selected, "-l")
    }

    companion object {
        fun fromId(id: String): PocketLinuxDistribution? = entries.firstOrNull { it.id == id }

        fun architectureFor(abis: List<String>): String = when {
            abis.any { it == "arm64-v8a" } -> "aarch64"
            abis.any { it == "armeabi-v7a" } -> "arm"
            abis.any { it == "x86_64" } -> "x86_64"
            abis.any { it == "x86" } -> "i686"
            else -> throw IllegalStateException("Arquitetura Android não suportada pelo PRoot-Distro.")
        }

        private fun parseOsRelease(text: String): Map<String, String> = text.lineSequence()
            .mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@mapNotNull null
                val separator = trimmed.indexOf('=')
                if (separator <= 0) return@mapNotNull null
                val key = trimmed.substring(0, separator)
                val value = trimmed.substring(separator + 1).trim().removeSurrounding("\"").removeSurrounding("'")
                key to value
            }
            .toMap()
    }
}
