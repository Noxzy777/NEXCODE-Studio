// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — data/env/AndroidSdk.kt
// Adaptations for NEXCODE: OkHttp was replaced by java.net.HttpURLConnection
// (NEXCODE has no OkHttp dependency); the listing parse + SHA-1 verification
// + atomic android.jar extraction logic is unchanged.

package com.x4r.nexcode.core.env

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipInputStream

/** One downloadable archive from Google's SDK repository. */
data class SdkArchive(
    val file: String,
    val bytes: Long,
    val sha1: String,
    /** SHA-256 from the listing when Google publishes one; null otherwise. */
    val sha256: String? = null
)

object AndroidSdkRepository {
    const val BASE_URL = "https://dl.google.com/android/repository/"
    const val LISTING = "repository2-3.xml"
    val SUPPORTED_API = 26..36
    const val DEFAULT_API = 36

    private val archiveName = Regex("[A-Za-z0-9._-]+\\.zip")

    /**
     * Finds the platform archive for [api] in the repository listing. The listing is
     * untrusted input: only a plain zip name is accepted, so it can never point the
     * download at another host or path.
     *
     * L-04 (0.9.9): the listing's SHA-256 checksum is preferred when Google
     * publishes one; SHA-1 is kept only as a fallback. Verified 2026-12-09
     * against the live repository2-3.xml: it publishes ONLY `sha1` checksums
     * (916 occurrences, zero `sha256`), so in practice the SHA-1 fallback is
     * what runs today — and the archive is then only authenticated by that
     * SHA-1 plus TLS to dl.google.com. That TLS dependence is accepted and
     * documented here (it is what the audit recorded), not hidden: if Google
     * starts publishing SHA-256, this code picks it up with no change.
     */
    fun platformArchive(listing: String, api: Int): SdkArchive? {
        val block = Regex("<remotePackage path=\"platforms;android-$api\">(.*?)</remotePackage>", RegexOption.DOT_MATCHES_ALL)
            .find(listing)?.groupValues?.get(1) ?: return null
        val complete = Regex("<complete>(.*?)</complete>", RegexOption.DOT_MATCHES_ALL).find(block)?.groupValues?.get(1) ?: return null
        val size = Regex("<size>(\\d+)</size>").find(complete)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val sha1 = Regex("<checksum type=\"sha1\">([0-9a-fA-F]{40})</checksum>").find(complete)?.groupValues?.get(1) ?: return null
        val sha256 = Regex("<checksum type=\"sha256\">([0-9a-fA-F]{64})</checksum>").find(complete)?.groupValues?.get(1)?.lowercase()
        val file = Regex("<url>([^<]+)</url>").find(complete)?.groupValues?.get(1)?.trim() ?: return null
        if (!archiveName.matches(file) || size <= 0) return null
        return SdkArchive(file, size, sha1.lowercase(), sha256)
    }

    /** The checksum algorithm actually used to verify a downloaded archive: SHA-256 when published, else SHA-1. */
    internal fun checksumAlgorithm(archive: SdkArchive): String = if (archive.sha256 != null) "SHA-256" else "SHA-1"

    /** The expected checksum hex for [archive] under [checksumAlgorithm]. */
    internal fun expectedChecksum(archive: SdkArchive): String = archive.sha256 ?: archive.sha1

    fun androidJar(sdkRoot: File, api: Int) = File(sdkRoot, "platforms/android-$api/android.jar")
}

/**
 * Installs a complete Android SDK platform package after verifying the archive
 * against Google's repository SHA-1 metadata. Build-tools executables are supplied
 * separately by native Termux packages; the Google Linux-host executables are not run.
 */
class AndroidSdkInstaller(
    private val sdkRoot: File,
    private val workDir: File,
    private val baseUrl: String = AndroidSdkRepository.BASE_URL
) {
    fun installed(api: Int): Boolean {
        val platform = File(sdkRoot, "platforms/android-$api")
        val jar = AndroidSdkRepository.androidJar(sdkRoot, api)
        val properties = File(platform, "source.properties")
        val frameworkAidl = File(platform, "framework.aidl")
        return jar.isFile && jar.length() > MIN_JAR_BYTES && frameworkAidl.isFile && properties.isFile &&
            properties.readText().lineSequence().any { it.trim() == "AndroidVersion.ApiLevel=$api" }
    }

    /** Returns the installed android.jar. [onProgress] gets downloaded and total bytes. */
    fun installPlatform(api: Int, onProgress: (Long, Long?) -> Unit = { _, _ -> }): File {
        require(api in AndroidSdkRepository.SUPPORTED_API) { "Android platform $api is not supported. Use ${AndroidSdkRepository.SUPPORTED_API}." }
        val jar = AndroidSdkRepository.androidJar(sdkRoot, api)
        if (installed(api)) return jar

        val listing = fetchText(baseUrl + AndroidSdkRepository.LISTING)
        val archive = AndroidSdkRepository.platformArchive(listing, api)
            ?: throw IllegalStateException("Google's SDK repository has no Android platform $api.")

        require(archive.bytes in 1..MAX_PLATFORM_ARCHIVE_BYTES) { "Android platform archive exceeds the configured size limit." }
        workDir.mkdirs()
        val zip = File(workDir, archive.file)
        try {
            download(baseUrl + archive.file, zip, archive, onProgress)
            extractPlatformArchive(zip, api)
        } finally {
            zip.delete()
        }
        check(installed(api)) { "Complete Android platform $api was not extracted from ${archive.file}." }
        return jar
    }

    private fun fetchText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
        }
        try {
            val responseCode = connection.responseCode
            check(connection.url.protocol == "https") { "SDK listing redirected to a non-HTTPS URL." }
            check(responseCode in 200..299) { "HTTP $responseCode fetching the SDK listing." }
            check(connection.contentLengthLong in -1..MAX_LISTING_BYTES) { "SDK listing exceeds the configured size limit." }
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= MAX_LISTING_BYTES) { "SDK listing exceeds the configured size limit." }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
        } finally { connection.disconnect() }
    }

    private fun download(url: String, dest: File, archive: SdkArchive, onProgress: (Long, Long?) -> Unit) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
        }
        val temp = File(dest.parentFile, dest.name + ".part")
        try {
            val responseCode = connection.responseCode
            check(connection.url.protocol == "https") { "SDK archive redirected to a non-HTTPS URL." }
            check(responseCode in 200..299) { "HTTP $responseCode downloading ${archive.file}." }
            val contentLength = connection.contentLengthLong
            check(contentLength == -1L || contentLength == archive.bytes) { "Unexpected Content-Length for ${archive.file}." }
            val total = archive.bytes
            val digest = MessageDigest.getInstance(AndroidSdkRepository.checksumAlgorithm(archive))
            var read = 0L
            var lastReport = 0L
            onProgress(0, total)
            temp.outputStream().use { out ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        check(read <= archive.bytes && read <= MAX_PLATFORM_ARCHIVE_BYTES) { "${archive.file} is larger than the repository lists." }
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        val now = System.nanoTime()
                        if (now - lastReport >= 100_000_000L) { onProgress(read, total); lastReport = now }
                    }
                }
                out.flush()
            }
            onProgress(read, total)
            check(read == archive.bytes) { "Incomplete download for ${archive.file}: $read / ${archive.bytes} bytes." }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual.equals(AndroidSdkRepository.expectedChecksum(archive), ignoreCase = true)) { "Checksum mismatch for ${archive.file}. Nothing was installed." }
            if (dest.exists()) dest.delete()
            check(temp.renameTo(dest)) { "Could not finalize ${archive.file}." }
        } catch (error: Exception) {
            temp.delete()
            throw error
        } finally { connection.disconnect() }
    }

    /** Extracts the complete `android-<api>/` tree, rejecting traversal and incomplete archives. */
    internal fun extractPlatformArchive(zip: File, api: Int) {
        require(api in AndroidSdkRepository.SUPPORTED_API) { "Unsupported Android API $api." }
        val platforms = File(sdkRoot, "platforms").apply { check(isDirectory || mkdirs()) }
        val destination = File(platforms, "android-$api")
        val staging = File(platforms, ".android-$api.nexcode-staging")
        val backup = File(platforms, ".android-$api.nexcode-previous")
        staging.deleteRecursively()
        backup.deleteRecursively()
        check(staging.mkdirs()) { "Could not create staging directory for Android platform $api." }

        var entries = 0
        var expandedBytes = 0L
        try {
            ZipInputStream(zip.inputStream().buffered()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    entries++
                    check(entries <= MAX_PLATFORM_ENTRIES) { "Android platform archive contains too many entries." }
                    val rawName = entry.name
                    check(!rawName.startsWith('/') && !rawName.contains('\\') && '\u0000' !in rawName) {
                        "Unsafe path in Android platform archive: $rawName"
                    }
                    val parts = rawName.split('/').filter(String::isNotEmpty)
                    check(parts.none { it == "." || it == ".." }) { "Path traversal in Android platform archive: $rawName" }
                    if (parts.isEmpty() || parts.first() != "android-$api") continue
                    val relative = parts.drop(1).joinToString("/")
                    if (relative.isEmpty()) continue

                    val target = File(staging, relative).canonicalFile
                    val stagingRoot = staging.canonicalFile
                    check(target.path.startsWith(stagingRoot.path + File.separator)) {
                        "Android platform archive entry escapes its staging directory: $rawName"
                    }
                    // L-15 (0.9.9): the canonical check above only validates the
                    // final destination. Every intermediate component is also
                    // verified with NOFOLLOW semantics before anything is
                    // created or written below it, so a symlink in a parent
                    // component cannot redirect the entry elsewhere.
                    val targetParent = target.parentFile?.toPath() ?: stagingRoot.toPath()
                    verifyNoSymlinkParents(stagingRoot.toPath(), targetParent)
                    if (entry.isDirectory || rawName.endsWith('/')) {
                        check(target.isDirectory || target.mkdirs()) { "Could not create SDK directory $relative." }
                        verifyNoSymlinkParents(stagingRoot.toPath(), target.toPath())
                    } else {
                        check(target.parentFile?.isDirectory == true || target.parentFile?.mkdirs() == true) {
                            "Could not create SDK directory for $relative."
                        }
                        verifyNoSymlinkParents(stagingRoot.toPath(), target.parentFile!!.toPath())
                        java.io.FileOutputStream(target).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                expandedBytes += count
                                check(expandedBytes <= MAX_EXPANDED_PLATFORM_BYTES) {
                                    "Expanded Android platform archive exceeds the configured size limit."
                                }
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                    }
                    input.closeEntry()
                }
            }

            val stagedJar = File(staging, "android.jar")
            val stagedFrameworkAidl = File(staging, "framework.aidl")
            val stagedProperties = File(staging, "source.properties")
            check(stagedJar.isFile && stagedJar.length() > MIN_JAR_BYTES) {
                "The platform archive has no valid android.jar."
            }
            check(stagedFrameworkAidl.isFile) { "The platform archive has no framework.aidl." }
            check(stagedProperties.isFile && stagedProperties.readText().lineSequence().any {
                it.trim() == "AndroidVersion.ApiLevel=$api"
            }) { "The platform archive has no matching source.properties for API $api." }

            if (destination.exists()) {
                check(destination.renameTo(backup)) { "Could not preserve the previous Android platform $api." }
            }
            try {
                check(staging.renameTo(destination)) { "Could not install Android platform $api atomically." }
                backup.deleteRecursively()
            } catch (error: Exception) {
                if (backup.exists() && !destination.exists()) backup.renameTo(destination)
                throw error
            }
        } catch (error: Exception) {
            staging.deleteRecursively()
            if (backup.exists() && !destination.exists()) backup.renameTo(destination)
            throw error
        }
    }

    /**
     * L-15 (0.9.9): every component of [target] below [root] must be a real
     * directory, never a symlink. [Files.isSymbolicLink] never follows the
     * link, so this is a NOFOLLOW check: a symlink in any parent component
     * fails the extraction instead of redirecting the write.
     */
    internal fun verifyNoSymlinkParents(root: Path, target: Path) {
        require(target.startsWith(root)) { "Caminho fora do diretório de staging: $target" }
        var current = root
        for (part in root.relativize(target)) {
            current = current.resolve(part)
            require(!Files.isSymbolicLink(current)) {
                "Componente de caminho é um link simbólico: $current"
            }
        }
    }

    private companion object {
        const val MIN_JAR_BYTES = 1_000_000L
        const val MAX_LISTING_BYTES = 16L * 1024 * 1024
        const val MAX_PLATFORM_ARCHIVE_BYTES = 512L * 1024 * 1024
        const val MAX_PLATFORM_ENTRIES = 120_000
        const val MAX_EXPANDED_PLATFORM_BYTES = 2L * 1024 * 1024 * 1024
    }
}
