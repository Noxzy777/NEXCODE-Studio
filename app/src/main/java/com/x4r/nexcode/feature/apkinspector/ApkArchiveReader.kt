package com.x4r.nexcode.feature.apkinspector

import java.io.File
import java.util.zip.ZipFile

/** ZIP-level APK facts that can be inspected without Android framework APIs. */
data class ApkArchiveFacts(
    val dexFiles: List<String>,
    val manifestBytes: Long,
    val legacyV1SignatureFiles: List<String>
)

/** Internal limits make archive parsing predictable even for malformed APK files. */
internal data class ApkArchiveLimits(
    val maxEntries: Int = ApkArchiveReader.MAX_ARCHIVE_ENTRIES,
    val maxEntryNameChars: Int = ApkArchiveReader.MAX_ENTRY_NAME_CHARS,
    val maxTotalEntryNameChars: Long = ApkArchiveReader.MAX_TOTAL_ENTRY_NAME_CHARS,
    val maxManifestBytes: Long = ApkArchiveReader.MAX_MANIFEST_BYTES
)

object ApkArchiveReader {
    private val dexEntry = Regex("classes(\\d*)\\.dex")

    /** Maximum central-directory entries accepted from an APK. */
    internal const val MAX_ARCHIVE_ENTRIES = 100_000

    /** Prevents a single pathological ZIP path from dominating memory. */
    internal const val MAX_ENTRY_NAME_CHARS = 1_024

    /** Total retained ZIP entry-name data is bounded independently of file size. */
    internal const val MAX_TOTAL_ENTRY_NAME_CHARS = 8L * 1024L * 1024L

    /** Android manifests are normally far smaller; reject pathological metadata before PackageManager. */
    internal const val MAX_MANIFEST_BYTES = 16L * 1024L * 1024L

    fun read(apk: File): ApkArchiveFacts = readBounded(apk, ApkArchiveLimits())

    internal fun readBounded(apk: File, limits: ApkArchiveLimits): ApkArchiveFacts {
        require(apk.isFile && apk.length() > 0L) { "APK inexistente ou vazio." }
        require(limits.maxEntries > 0) { "O limite de entradas do APK deve ser positivo." }
        require(limits.maxEntryNameChars > 0) { "O limite de tamanho do caminho deve ser positivo." }
        require(limits.maxTotalEntryNameChars > 0L) { "O limite total de caminhos deve ser positivo." }
        require(limits.maxManifestBytes > 0L) { "O limite do manifesto deve ser positivo." }

        return ZipFile(apk).use { zip ->
            val seenNames = HashSet<String>()
            val dexFiles = ArrayList<String>()
            val signatureFiles = ArrayList<String>()
            var totalNameChars = 0L
            var entryCount = 0
            var manifestBytes: Long? = null
            val entries = zip.entries()

            // Enumerate once and stop as soon as any metadata budget is exceeded.
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entryCount += 1
                require(entryCount <= limits.maxEntries) {
                    "O APK contém mais de ${limits.maxEntries} entradas ZIP."
                }

                val name = entry.name
                require(name.isNotBlank()) { "O APK contém um caminho ZIP vazio." }
                require(name.length <= limits.maxEntryNameChars) {
                    "O APK contém um caminho ZIP maior que ${limits.maxEntryNameChars} caracteres."
                }
                totalNameChars += name.length.toLong()
                require(totalNameChars <= limits.maxTotalEntryNameChars) {
                    "Os caminhos ZIP do APK excedem o limite de metadados."
                }
                require(seenNames.add(name)) { "O APK contém uma entrada ZIP duplicada: $name" }

                if (name == ANDROID_MANIFEST) {
                    require(entry.size in 1L..limits.maxManifestBytes) {
                        "O AndroidManifest.xml está vazio, tem tamanho desconhecido ou excede o limite permitido."
                    }
                    manifestBytes = entry.size
                }
                if (dexEntry.matches(name)) dexFiles += name
                if (name.startsWith("META-INF/", ignoreCase = true) &&
                    (name.endsWith(".RSA", true) || name.endsWith(".DSA", true) ||
                        name.endsWith(".EC", true) || name.equals("META-INF/MANIFEST.MF", true))
                ) {
                    signatureFiles += name
                }
            }

            val manifestSize = manifestBytes
                ?: throw IllegalArgumentException("AndroidManifest.xml não foi encontrado no APK.")

            ApkArchiveFacts(
                dexFiles = dexFiles.sortedWith(
                    compareBy<String> { dexOrdinal(it) }.thenBy { it }
                ),
                manifestBytes = manifestSize,
                legacyV1SignatureFiles = signatureFiles.sorted()
            )
        }
    }

    private fun dexOrdinal(name: String): Long {
        val suffix = dexEntry.matchEntire(name)?.groupValues?.get(1).orEmpty()
        if (suffix.isEmpty()) return 1L
        return suffix.toLongOrNull() ?: Long.MAX_VALUE
    }

    private const val ANDROID_MANIFEST = "AndroidManifest.xml"
}
