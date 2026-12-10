package com.x4r.nexcode.core.env

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.RSAPublicKeySpec

/** Downloads and installs Termux .deb packages into the app-private Pocket Linux prefix. */
class TermuxPackageInstaller(
    private val cacheDirectory: File,
    private val repositoryBase: String = DEFAULT_REPOSITORY,
    private val archiveInstaller: DebArchiveInstaller = DebArchiveInstaller()
) {
    data class Progress(val message: String, val completed: Int, val total: Int)
    data class InstallReport(
        val installed: List<String>,
        val missing: List<String>,
        val bytesWritten: Long,
        /** SHA-256 of the GPG-authenticated Packages index this install trusted. */
        val indexSha256: String = ""
    )

    suspend fun install(
        prefix: File,
        requested: List<String>,
        onProgress: (Progress) -> Unit = {}
    ): InstallReport = withContext(Dispatchers.IO) {
        require(requested.isNotEmpty()) { "Selecione ao menos um pacote." }
        require(repositoryBase.startsWith("https://")) { "O repositório precisa usar HTTPS." }
        val architecture = termuxArchitecture()
        val indexUrl = "$repositoryBase/dists/stable/main/binary-$architecture/Packages"
        onProgress(Progress("Baixando índice de pacotes ($architecture)…", 0, 1))
        val installContext = currentCoroutineContext()
        // H-04 (0.9.9): the Packages index is only trusted after the detached
        // OpenPGP signature of the repository Release file verifies against the
        // Termux Releases key pinned in TermuxReleaseVerifier, and the index
        // bytes hash to the SHA-256 the signed Release lists for them. A
        // compromised mirror or a MITM with a valid TLS certificate can no
        // longer serve a forged index with self-consistent package hashes:
        // both the index and every .deb hash inside it are anchored in the
        // signed Release. Any failure here aborts before any package is
        // downloaded. The check is fail-closed for any repositoryBase: a
        // mirror is only accepted when it serves Termux's own signed Release.
        val releaseBytes = downloadBytes("$repositoryBase/dists/stable/Release", MAX_RELEASE_BYTES, installContext)
        val releaseSignature = downloadBytes("$repositoryBase/dists/stable/Release.gpg", MAX_SIGNATURE_BYTES, installContext)
        require(TermuxReleaseVerifier.verifyRelease(releaseBytes, releaseSignature)) {
            "Assinatura GPG do índice Termux inválida ou ausente. Nenhum pacote foi instalado."
        }
        val expectedIndexSha256 = TermuxReleaseVerifier.indexSha256(
            releaseBytes.toString(Charsets.UTF_8), architecture
        ) ?: throw IllegalStateException(
            "O Release assinado do Termux não traz o SHA-256 do índice de pacotes."
        )
        val indexBytes = downloadBytes(indexUrl, MAX_INDEX_BYTES, installContext)
        val actualIndexSha256 = sha256Hex(indexBytes)
        require(actualIndexSha256.equals(expectedIndexSha256, ignoreCase = true)) {
            "SHA-256 do índice Termux não confere com o Release assinado. Nenhum pacote foi instalado."
        }
        onProgress(Progress("Índice verificado (assinatura GPG + SHA-256 $actualIndexSha256).", 0, 1))
        val index = PackageIndex.parse(indexBytes.toString(Charsets.UTF_8))
        require(index.isNotEmpty()) { "O índice remoto não contém pacotes válidos." }
        val (packages, missing) = PackageIndex.resolve(requested, index)
        require(missing.isEmpty()) { "Dependências não encontradas: ${missing.joinToString()}" }
        val selected = packages.filterNot { it.name in installedPackages(prefix) }
        val estimatedExpanded = selected.fold(0L) { total, pkg ->
            val kib = pkg.installedSize.coerceAtLeast(0L)
            val bytes = if (kib > MAX_INSTALL_EXPANDED_BYTES / 1024L) MAX_INSTALL_EXPANDED_BYTES + 1L else kib * 1024L
            if (total > MAX_INSTALL_EXPANDED_BYTES - bytes) MAX_INSTALL_EXPANDED_BYTES + 1L else total + bytes
        }
        require(estimatedExpanded <= MAX_INSTALL_EXPANDED_BYTES) {
            "A instalação estimada excede o limite de 2 GiB. Reduza os pacotes solicitados."
        }
        require(prefix.parentFile?.usableSpace?.let { it >= estimatedExpanded + MIN_FREE_SPACE_BYTES } != false) {
            "Espaço livre insuficiente para instalar o conjunto selecionado com margem de segurança."
        }
        var written = 0L
        selected.forEachIndexed { indexInList, pkg ->
            currentCoroutineContext().ensureActive()
            require(pkg.name.matches(Regex("[a-z0-9][a-z0-9+.-]*")) &&
                pkg.version.matches(Regex("[A-Za-z0-9.+:~_-]+"))) {
                "Metadados de nome/versão inválidos no índice para um pacote."
            }
            onProgress(Progress("Baixando ${pkg.name} ${pkg.version}…", indexInList, selected.size))
            require(pkg.filename.matches(Regex("[A-Za-z0-9._+~-]+(?:/[A-Za-z0-9._+~-]+)*\\.deb")) &&
                pkg.filename.split('/').none { it == "." || it == ".." }) {
                "Caminho de pacote inválido para ${pkg.name}."
            }
            require(pkg.size in 1..MAX_PACKAGE_BYTES) { "O pacote ${pkg.name} excede o limite individual de 256 MiB ou tem tamanho inválido." }
            require(pkg.sha256.matches(Regex("(?i)[0-9a-f]{64}"))) { "SHA-256 ausente ou inválido para ${pkg.name}." }
            val url = "$repositoryBase/${pkg.filename}"
            val archive = File(cacheDirectory, "${pkg.name}-${pkg.version}.deb")
            cacheDirectory.mkdirs()
            downloadToFile(url, archive, pkg.size.coerceAtMost(MAX_PACKAGE_BYTES), installContext)
            currentCoroutineContext().ensureActive()
            require(archive.length() == pkg.size) { "Tamanho inesperado no pacote ${pkg.name}." }
            require(archiveInstaller.verifySha256(archive, pkg.sha256)) { "SHA-256 não confere para ${pkg.name}; instalação cancelada." }
            val stagingPrefix = File(cacheDirectory, "extract-${pkg.name}")
            stagingPrefix.deleteRecursively()
            try {
                val result = archiveInstaller.extract(archive, stagingPrefix)
                require(written <= MAX_INSTALL_EXPANDED_BYTES - result.bytesWritten) {
                    "A instalação excedeu o limite total de 2 GiB."
                }
                currentCoroutineContext().ensureActive()
                mergeStagedPrefix(stagingPrefix, prefix)
                written += result.bytesWritten
                markInstalled(prefix, pkg)
                onProgress(Progress("Instalado ${pkg.name} (${result.filesWritten} arquivos).", indexInList + 1, selected.size))
            } finally {
                stagingPrefix.deleteRecursively()
                archive.delete()
            }
        }
        InstallReport(selected.map { it.name }, missing, written, indexSha256 = actualIndexSha256)
    }

    fun installedPackages(prefix: File): Set<String> {
        val file = File(prefix, ".nexcode/installed-packages")
        if (!file.isFile) return emptySet()
        return file.readLines().mapNotNull { it.substringBefore('\t').takeIf(String::isNotBlank) }.toSet()
    }

    /** Merge a fully extracted package only after its archive has passed validation. */
    private fun mergeStagedPrefix(staged: File, prefix: File) {
        val sourceRoot = staged.canonicalFile.toPath()
        val targetRoot = prefix.canonicalFile.toPath()
        Files.createDirectories(targetRoot)
        Files.walkFileTree(sourceRoot, object : SimpleFileVisitor<java.nio.file.Path>() {
            override fun preVisitDirectory(dir: java.nio.file.Path, attrs: BasicFileAttributes): FileVisitResult {
                val relative = sourceRoot.relativize(dir)
                val target = targetRoot.resolve(relative).normalize()
                require(target.startsWith(targetRoot)) { "Diretório de pacote escaparia do prefixo." }
                if (dir != sourceRoot) ensureSafeParents(targetRoot, target.parent)
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(target)
                }
                Files.createDirectories(target)
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: java.nio.file.Path, attrs: BasicFileAttributes): FileVisitResult {
                val relative = sourceRoot.relativize(file)
                val target = targetRoot.resolve(relative).normalize()
                require(target.startsWith(targetRoot)) { "Arquivo de pacote escaparia do prefixo." }
                ensureSafeParents(targetRoot, target.parent)
                Files.createDirectories(target.parent)
                Files.deleteIfExists(target)
                if (Files.isSymbolicLink(file)) {
                    val link = Files.readSymbolicLink(file)
                    val resolved = target.parent.resolve(link).normalize()
                    require(resolved.startsWith(targetRoot)) { "Link de pacote escaparia do prefixo." }
                    Files.createSymbolicLink(target, link)
                } else {
                    val temporary = target.resolveSibling(target.fileName.toString() + ".nexcode-tmp")
                    Files.copy(file, temporary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
                    try {
                        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: Exception) {
                        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                }
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun ensureSafeParents(root: java.nio.file.Path, parent: java.nio.file.Path?) {
        if (parent == null) return
        val canonicalParent = parent.toFile().canonicalFile.toPath()
        require(canonicalParent.startsWith(root)) { "Diretório existente escaparia do prefixo: $parent" }
    }

    private fun markInstalled(prefix: File, pkg: PkgMeta) {
        val metadata = File(prefix, ".nexcode/installed-packages")
        metadata.parentFile?.mkdirs()
        val entries = metadata.takeIf(File::isFile)?.readLines().orEmpty()
            .filterNot { it.substringBefore('\t') == pkg.name }.toMutableList()
        entries += "${pkg.name}\t${pkg.version}\t${pkg.sha256}"
        val temporary = File(metadata.parentFile, "installed-packages.tmp")
        temporary.writeText(entries.joinToString("\n", postfix = "\n"))
        if (!temporary.renameTo(metadata)) {
            metadata.writeText(entries.joinToString("\n", postfix = "\n"))
            temporary.delete()
        }
    }

    private fun termuxArchitecture(): String = when {
        Build.SUPPORTED_ABIS.any { it == "arm64-v8a" } -> "aarch64"
        Build.SUPPORTED_ABIS.any { it == "armeabi-v7a" } -> "arm"
        Build.SUPPORTED_ABIS.any { it == "x86_64" } -> "x86_64"
        Build.SUPPORTED_ABIS.any { it == "x86" } -> "i686"
        else -> throw IllegalStateException("Arquitetura Android não suportada pelo repositório Termux.")
    }

    private fun downloadBytes(url: String, maxBytes: Long, context: kotlin.coroutines.CoroutineContext): ByteArray {
        val connection = openHttps(url)
        try {
            require(connection.contentLengthLong in -1..maxBytes) { "Índice remoto excede o limite de tamanho." }
            connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    context.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "Índice remoto excede o limite de tamanho." }
                    output.write(buffer, 0, count)
                }
                return output.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    private fun downloadToFile(url: String, destination: File, maxBytes: Long, context: kotlin.coroutines.CoroutineContext) {
        val connection = openHttps(url)
        val temporary = File(destination.parentFile, destination.name + ".part")
        try {
            require(connection.contentLengthLong in -1..maxBytes) { "Pacote excede o limite de download." }
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        context.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes) { "Pacote excedeu o limite de download." }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            if (destination.exists()) destination.delete()
            check(temporary.renameTo(destination)) { "Não foi possível finalizar o download de ${destination.name}." }
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally { connection.disconnect() }
    }

    private fun openHttps(rawUrl: String): HttpURLConnection {
        val connection = URL(rawUrl).openConnection() as? HttpURLConnection
            ?: throw IllegalArgumentException("URL inválida.")
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = false
        // L-17 (0.9.9): generic User-Agent with no app version.
        connection.setRequestProperty("User-Agent", "NEXCODE-Studio")
        connection.connect()
        require(connection.responseCode in 200..299) { "Download HTTP ${connection.responseCode} em $rawUrl." }
        require(connection.url.protocol == "https") { "Redirecionamento para conexão sem HTTPS recusado." }
        return connection
    }

    companion object {
        const val DEFAULT_REPOSITORY = "https://packages.termux.dev/apt/termux-main"
        private const val MAX_INDEX_BYTES = 32L * 1024 * 1024
        private const val MAX_RELEASE_BYTES = 1L * 1024 * 1024
        private const val MAX_SIGNATURE_BYTES = 64L * 1024
        private const val MAX_PACKAGE_BYTES = 256L * 1024 * 1024
        private const val MAX_INSTALL_EXPANDED_BYTES = 2L * 1024 * 1024 * 1024
        private const val MIN_FREE_SPACE_BYTES = 128L * 1024 * 1024
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

/**
 * H-04 (0.9.9) — verifies the Termux APT repository's detached OpenPGP
 * signature (`dists/stable/Release.gpg`) over the repository `Release` file,
 * using only the JDK (`java.security`) and the Termux Releases public key
 * pinned below. No Bouncy Castle / GnuPG dependency is needed: the only
 * OpenPGP pieces implemented are the ones this signature uses — a version 4
 * binary-document signature packet, RSA with SHA-256 — and every deviation
 * from that shape fails closed.
 *
 * What was verified out-of-band before pinning (2026-12-09): the public key
 * below is the RSA-4096 key of "Termux Releases (Termux automatic builds)
 * <contact@termux.dev>", fingerprint
 * CC72CF8BA7DBFA0182877D045A897D96E57CF20C, key ID 5A897D96E57CF20C, created
 * 2019-03-03. The same key verifies the live Release/Release.gpg with GnuPG
 * ("Good signature from Termux Releases (Termux automatic builds)") and with
 * an independent RSA/SHA-256 check, and the same Release's SHA-256 section
 * matches the Packages file served by the repository. The pinned modulus was
 * taken from that key.
 *
 * Rotation: if Termux ever rotates this signing key or moves to a different
 * signature algorithm, installs fail closed here (a deliberate, loud failure)
 * and this object must be updated with the new pinned key — do NOT "fix" it
 * by skipping verification.
 */
internal object TermuxReleaseVerifier {
    /** Fingerprint of the pinned "Termux Releases" RSA-4096 key. */
    const val PINNED_FINGERPRINT = "CC72CF8BA7DBFA0182877D045A897D96E57CF20C"

    /** RSA-4096 modulus of the pinned key, as lowercase hex (1024 chars). */
    private const val PINNED_MODULUS_HEX =
        "c8187b16d9e83f8c655a7bd4f805305d763182fef069493143ee2213ea6ffd1a" +
        "342f0eec891718ac96edf95155102f2c7b9d455761ecaa001509fab7254b6257" +
        "cd900496bf87b7df2cbe440dd446960046d7a12d8d743a9cc1b597deb46bc7d0" +
        "62b3fbeb6fc41413be1e340e9276221b3bbb7465bcfa7c5888d7d1017f9f3bcc" +
        "86963babfc9589abe51deb2ea3d9a9e81e527ebc6b9a281742a082cf95d2ff9c" +
        "4dfe9a4c94ce0bd565edd03c7bc31306cc0e008837125de14eb07919fe2065d2" +
        "7e9e1b5a4e2c3a34db3d6151a6acc1a5f5694bb001b0e7615a07ebc9f502df0f" +
        "9f2d9c3d1ffd74409f32b675abee2e5c0a0f2345df7b9139a3eee5f423401317" +
        "f00b8ea750d5955be6a8d28583faed93fceac00df4df7658b37b0a0ac819f001" +
        "0d72b31f34bc53e473b737e2c176f1d23587c25894c85643ac7d8a655c7a3c36" +
        "1bdd3202406307745ecc1b7d5f19f2b1e33fc09e5e68a9ed52e1007d23069194" +
        "7430051193d6e87683a610d12fc14a5034c9dd6bc3e6e90f5381e409a307c9b7" +
        "9b862b3825dc3569315664e26d4ba9ed4758721f9e912dc09104851a0e253cce" +
        "1942000ab6decb3129a52aa1b6cbc60b96243347e8cbfc3f15e9d03f390a9200" +
        "fb5f2051e3e6f1bffb51bfd29079e164654794dc91d4ef5efdb8d57ca5883691" +
        "9cea337fd36939f8e2f1ed3096abe63713baf494d8a053e980fd2eec430ae097"

    private const val PINNED_EXPONENT = 65537L
    private const val MODULUS_BYTES = 512 // RSA-4096

    /**
     * Returns true only when [signature] is a valid detached v4 OpenPGP
     * signature over [release] made with the pinned key (RSA/SHA-256).
     * The signature may be ASCII-armored (as served by the repository) or
     * raw binary. Never throws: any malformed input returns false.
     */
    fun verifyRelease(release: ByteArray, signature: ByteArray): Boolean {
        return try {
            val body = parseSignaturePacket(dearmor(signature)) ?: return false
            if (body.size < 8) return false
            if (body[0] != 4.toByte()) return false // version 4 signature
            if (body[1] != 0.toByte()) return false // binary document
            if (body[2] != 1.toByte()) return false // RSA
            if (body[3] != 8.toByte()) return false // SHA-256
            val hashedLen = u16(body, 4)
            if (hashedLen < 0 || body.size < 6 + hashedLen + 2) return false
            val hashed = body.copyOfRange(6, 6 + hashedLen)
            var fingerprintOk = false
            var creationOk = false
            var pos = 0
            while (pos < hashed.size) {
                val (subLen, lenBytes) = readSubpacketLength(hashed, pos) ?: return false
                if (subLen < 1 || pos + lenBytes + subLen > hashed.size) return false
                val type = hashed[pos + lenBytes].toInt() and 0xFF
                val value = hashed.copyOfRange(pos + lenBytes + 1, pos + lenBytes + subLen)
                when (type) {
                    33 -> { // issuer fingerprint: version byte + 20-byte fingerprint
                        if (value.size == 21 && value[0] == 4.toByte() &&
                            value.copyOfRange(1, 21).joinToString("") { "%02X".format(it) } == PINNED_FINGERPRINT
                        ) fingerprintOk = true
                    }
                    2 -> if (value.size == 4) creationOk = true // signature creation time
                }
                pos += lenBytes + subLen
            }
            if (!fingerprintOk || !creationOk) return false
            var off = 6 + hashedLen
            if (body.size < off + 2) return false
            val unhashedLen = u16(body, off)
            off += 2 + unhashedLen
            if (body.size < off + 2 + 2) return false
            val hashLeft = body.copyOfRange(off, off + 2)
            off += 2
            val mpiBits = u16(body, off)
            off += 2
            if (mpiBits <= 0 || mpiBits > MODULUS_BYTES * 8) return false
            val mpiBytes = (mpiBits + 7) / 8
            if (body.size < off + mpiBytes) return false
            val signatureBytes = body.copyOfRange(off, off + mpiBytes)

            // RFC 4880 §5.2.4: hash = SHA-256(data || hashed area || trailer),
            // where the hashed area is version..hashed-subpackets and the
            // trailer is 0x04, 0xFF and the hashed-area length as big-endian u32.
            val hashedAreaLen = 6 + hashedLen
            val trailer = byteArrayOf(
                0x04, 0xFF.toByte(),
                (hashedAreaLen ushr 24).toByte(), (hashedAreaLen ushr 16).toByte(),
                (hashedAreaLen ushr 8).toByte(), hashedAreaLen.toByte()
            )
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(release)
            digest.update(body, 0, hashedAreaLen)
            digest.update(trailer)
            val computed = digest.digest()
            if (computed[0] != hashLeft[0] || computed[1] != hashLeft[1]) return false

            val modulus = BigInteger(1, hexToBytes(PINNED_MODULUS_HEX))
            val publicKey = KeyFactory.getInstance("RSA").generatePublic(
                RSAPublicKeySpec(modulus, BigInteger.valueOf(PINNED_EXPONENT))
            )
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(publicKey)
            verifier.update(release)
            verifier.update(body, 0, hashedAreaLen)
            verifier.update(trailer)
            // The MPI omits leading zero bytes; RSA verification needs exactly
            // one signature block of modulus length.
            val padded = ByteArray(MODULUS_BYTES)
            if (signatureBytes.size > padded.size) return false
            signatureBytes.copyInto(padded, padded.size - signatureBytes.size)
            verifier.verify(padded)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Extracts the SHA-256 the signed Release lists for
     * `main/binary-[architecture]/Packages`, or null when the Release has no
     * SHA256 section or no entry for that path. The caller must already have
     * verified the Release signature; an unsigned Release is not trusted.
     */
    fun indexSha256(releaseText: String, architecture: String): String? {
        val wanted = "main/binary-$architecture/Packages"
        var inSha256 = false
        for (rawLine in releaseText.lines()) {
            val line = rawLine.trimEnd()
            if (!line.startsWith(" ") && !line.startsWith("\t")) {
                inSha256 = line.trim() == "SHA256:"
                continue
            }
            if (!inSha256) continue
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size == 3 && parts[2] == wanted &&
                parts[0].matches(Regex("[0-9a-f]{64}")) && parts[1].toLongOrNull() != null
            ) return parts[0].lowercase()
        }
        return null
    }

    private fun dearmor(bytes: ByteArray): ByteArray {
        val text = bytes.toString(Charsets.ISO_8859_1)
        if (!text.startsWith("-----BEGIN PGP SIGNATURE-----")) return bytes
        val lines = text.lines()
        val blank = lines.indexOfFirst { it.isBlank() }
        if (blank < 0) return bytes
        val base64 = lines.subList(blank + 1, lines.size)
            .filter { it.isNotBlank() && !it.startsWith("=") && !it.startsWith("-----") }
            .joinToString("")
        return runCatching { java.util.Base64.getMimeDecoder().decode(base64) }.getOrNull() ?: bytes
    }

    /** Returns the body of the first packet, or null when it is not a signature packet. */
    private fun parseSignaturePacket(data: ByteArray): ByteArray? {
        if (data.isEmpty()) return null
        val first = data[0].toInt() and 0xFF
        if (first and 0x80 == 0) return null
        return if (first and 0x40 != 0) {
            // New-format header: tag in the low 6 bits.
            if ((first and 0x3F) != 2) return null
            val (len, hlen) = readPacketLength(data, 1) ?: return null
            if (data.size < hlen + len) return null
            data.copyOfRange(hlen, hlen + len)
        } else {
            // Old-format header: tag in bits 5..2, length type in bits 1..0.
            if (((first shr 2) and 0x0F) != 2) return null
            val (len, hlen) = when (first and 0x03) {
                0 -> if (data.size < 2) return null else (data[1].toInt() and 0xFF) to 2
                1 -> if (data.size < 3) return null else u16(data, 1) to 3
                2 -> if (data.size < 5) return null else u32(data, 1).let { if (it < 0) return null else it to 5 }
                else -> return null // indeterminate length: not a detached signature file
            }
            if (data.size < hlen + len) return null
            data.copyOfRange(hlen, hlen + len)
        }
    }

    /** OpenPGP packet body length at [off]: (length, header bytes consumed). Null when unsupported. */
    private fun readPacketLength(data: ByteArray, off: Int): Pair<Int, Int>? {
        if (data.size <= off) return null
        val first = data[off].toInt() and 0xFF
        return when {
            first < 192 -> first to off + 1
            first < 224 -> {
                if (data.size <= off + 1) return null
                (((first - 192) shl 8) + (data[off + 1].toInt() and 0xFF) + 192) to off + 2
            }
            first == 255 -> {
                if (data.size < off + 5) return null
                val len = u32(data, off + 1)
                if (len < 0) null else len to off + 5
            }
            else -> null // partial body lengths: not a detached signature file
        }
    }

    /** Hashed-subpacket length at [off]: (body length, length-field bytes). Null when unsupported. */
    private fun readSubpacketLength(data: ByteArray, off: Int): Pair<Int, Int>? {
        if (data.size <= off) return null
        val first = data[off].toInt() and 0xFF
        return when {
            first < 192 -> first to 1
            first < 255 -> {
                if (data.size <= off + 1) return null
                (((first - 192) shl 8) + (data[off + 1].toInt() and 0xFF) + 192) to 2
            }
            else -> {
                if (data.size < off + 5) return null
                val len = u32(data, off + 1)
                if (len < 0) null else len to 5
            }
        }
    }

    private fun u16(data: ByteArray, off: Int): Int =
        ((data[off].toInt() and 0xFF) shl 8) or (data[off + 1].toInt() and 0xFF)

    private fun u32(data: ByteArray, off: Int): Int =
        ((data[off].toInt() and 0xFF) shl 24) or ((data[off + 1].toInt() and 0xFF) shl 16) or
            ((data[off + 2].toInt() and 0xFF) shl 8) or (data[off + 3].toInt() and 0xFF)

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex inválido." }
        return ByteArray(hex.length / 2) { i ->
            ((hex[i * 2].digitToInt(16) shl 4) + hex[i * 2 + 1].digitToInt(16)).toByte()
        }
    }
}
