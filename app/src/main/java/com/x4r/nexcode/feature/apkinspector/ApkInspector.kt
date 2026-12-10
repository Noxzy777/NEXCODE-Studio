package com.x4r.nexcode.feature.apkinspector

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Read-only facts extracted from an APK. No archive entry is modified or executed. */
data class ApkInspectionResult(
    val fileName: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val dexFiles: List<String>,
    val manifestBytes: Long,
    val legacyV1SignatureFiles: List<String>,
    val signerCertificateSha256: List<String>
)

/**
 * APK inspection backed by PackageManager and ZipFile. The selected URI is copied to a
 * temporary app-private file because PackageManager's archive API accepts a filesystem path.
 * The temporary file is deleted on every exit path.
 */
object ApkInspector {
    fun inspect(context: Context, uri: Uri): ApkInspectionResult {
        val resolver = context.contentResolver
        val temp = File.createTempFile("nexcode-apk-", ".apk", context.cacheDir)
        try {
            val input = resolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Não foi possível abrir o APK selecionado.")
            input.use { source ->
                temp.outputStream().use { target ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var copied = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= MAX_APK_BYTES) {
                            "O APK ultrapassa o limite de ${MAX_APK_BYTES / (1024 * 1024)} MB do Inspector."
                        }
                        target.write(buffer, 0, count)
                    }
                }
            }
            require(temp.length() > 0L) { "O arquivo selecionado está vazio." }

            val archiveFacts = ApkArchiveReader.read(temp)
            val packageInfo = loadPackageInfo(context.packageManager, temp)
                ?: throw IllegalArgumentException("O arquivo não parece ser um APK Android válido.")
            val appInfo = packageInfo.applicationInfo
            val signers = signerCertificates(packageInfo)

            @Suppress("DEPRECATION")
            return ApkInspectionResult(
                fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "app.apk",
                fileSizeBytes = temp.length(),
                sha256 = sha256(temp),
                packageName = packageInfo.packageName,
                versionName = packageInfo.versionName ?: "(sem versão)",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageInfo.longVersionCode
                } else {
                    packageInfo.versionCode.toLong()
                },
                minSdk = appInfo?.minSdkVersion,
                targetSdk = appInfo?.targetSdkVersion,
                permissions = packageInfo.requestedPermissions?.toList().orEmpty().sorted(),
                activities = packageInfo.activities?.mapNotNull { it.name }?.sorted().orEmpty(),
                services = packageInfo.services?.mapNotNull { it.name }?.sorted().orEmpty(),
                receivers = packageInfo.receivers?.mapNotNull { it.name }?.sorted().orEmpty(),
                providers = packageInfo.providers?.mapNotNull { it.name }?.sorted().orEmpty(),
                dexFiles = archiveFacts.dexFiles,
                manifestBytes = archiveFacts.manifestBytes,
                legacyV1SignatureFiles = archiveFacts.legacyV1SignatureFiles,
                signerCertificateSha256 = signers
            )
        } finally {
            temp.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun loadPackageInfo(packageManager: PackageManager, apk: File): PackageInfo? {
        var flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
        flags = flags or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun signerCertificates(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { signature -> digest(signature.toByteArray()) }.sorted()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    private fun sha256(file: File): String = FileInputStream(file).use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().toHex()
    }

    private fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private const val MAX_APK_BYTES = 512L * 1024L * 1024L
}
