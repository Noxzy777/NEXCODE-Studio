package com.x4r.nexcode.feature.apkinspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkArchiveReaderTest {
    @Test
    fun readsManifestDexAndV1SignatureEntriesInMultidexOrder() {
        val apk = createZip(
            "AndroidManifest.xml" to "manifest".toByteArray(),
            "classes10.dex" to byteArrayOf(10),
            "classes.dex" to byteArrayOf(1),
            "classes2.dex" to byteArrayOf(2),
            "resources.arsc" to byteArrayOf(3),
            "META-INF/CERT.RSA" to byteArrayOf(4),
            "META-INF/MANIFEST.MF" to byteArrayOf(5)
        )
        try {
            val facts = ApkArchiveReader.read(apk)
            assertEquals(listOf("classes.dex", "classes2.dex", "classes10.dex"), facts.dexFiles)
            assertEquals("manifest".toByteArray().size.toLong(), facts.manifestBytes)
            assertEquals(listOf("META-INF/CERT.RSA", "META-INF/MANIFEST.MF"), facts.legacyV1SignatureFiles)
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsZipWithoutAndroidManifest() {
        val apk = createZip("classes.dex" to byteArrayOf(1))
        try {
            assertThrows(IllegalArgumentException::class.java) { ApkArchiveReader.read(apk) }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsArchivesThatExceedTheEntryBudget() {
        val apk = createZip(
            "AndroidManifest.xml" to "m".toByteArray(),
            "classes.dex" to byteArrayOf(1),
            "assets/third.bin" to byteArrayOf(3)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                ApkArchiveReader.readBounded(apk, ApkArchiveLimits(maxEntries = 2))
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsOverlongEntryNames() {
        val apk = createZip(
            "AndroidManifest.xml" to "m".toByteArray(),
            "assets/this-name-is-too-long.bin" to byteArrayOf(1)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                ApkArchiveReader.readBounded(apk, ApkArchiveLimits(maxEntryNameChars = 16))
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsAggregateEntryNameMetadataAboveConfiguredBudget() {
        val apk = createZip(
            "AndroidManifest.xml" to "m".toByteArray(),
            "assets/one.bin" to byteArrayOf(1),
            "assets/two.bin" to byteArrayOf(2)
        )
        try {
            assertThrows(IllegalArgumentException::class.java) {
                ApkArchiveReader.readBounded(apk, ApkArchiveLimits(maxTotalEntryNameChars = 24))
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsManifestAboveConfiguredSizeBudget() {
        val apk = createZip("AndroidManifest.xml" to "manifest".toByteArray())
        try {
            assertThrows(IllegalArgumentException::class.java) {
                ApkArchiveReader.readBounded(apk, ApkArchiveLimits(maxManifestBytes = 4))
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun rejectsEmptyManifest() {
        val apk = createZip("AndroidManifest.xml" to byteArrayOf())
        try {
            assertThrows(IllegalArgumentException::class.java) { ApkArchiveReader.read(apk) }
        } finally {
            apk.delete()
        }
    }

    private fun createZip(vararg entries: Pair<String, ByteArray>): File {
        val file = File.createTempFile("nexcode-apk-test", ".apk")
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }
}
