// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — data/env/AndroidBuildToolchain.kt

package com.x4r.nexcode.core.env

import java.io.File
import java.util.zip.ZipFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Relocates native Termux build tools into an SDK overlay and validates the Android build prerequisites. */
internal object AndroidBuildToolchain {
    private data class Launcher(val pkg: String, val jar: String, val main: String)
    private val launchers = mapOf(
        "d8" to Launcher("d8", "d8.jar", "com.android.tools.r8.D8"),
        "r8" to Launcher("d8", "d8.jar", "com.android.tools.r8.R8"),
        "apksigner" to Launcher("apksigner", "apksigner.jar", "-jar"),
    )
    private val jdkName = Regex("java-(\\d+)-openjdk")
    private val nativeBuildTools = listOf("aapt2", "aidl", "zipalign", "d8", "apksigner")

    data class BuildToolsSetup(val directory: File, val missing: List<String>) {
        val ready: Boolean get() = missing.isEmpty()
    }

    fun javaHome(prefix: File): File? = File(prefix, "lib/jvm").listFiles().orEmpty()
        .filter { jdkName.matches(it.name) && File(it, "bin/java").isFile }
        .maxByOrNull { child -> jdkName.matchEntire(child.name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1 }

    // The deployed tree cannot be inspected by the app UID. Derive its paths
    // from the same app-side tree that will be staged for that execution tier.
    fun javaHome(prefix: File, executionPrefix: String): String? {
        val home = javaHome(prefix) ?: return null
        // Android aliases /data/user/0 to /data/data. libjli compares this
        // string with its loaded library path before deciding to re-exec.
        return if (executionPrefix == prefix.absolutePath) home.canonicalPath
            else "$executionPrefix/${home.relativeTo(prefix).invariantSeparatorsPath}"
    }

    fun libraryPath(javaHome: String?, executionPrefix: String): String =
        // libjli re-execs /proc/self/exe if lib/server is not first. In the
        // app tier /proc/self/exe is Android's linker, which then treats a Java
        // argument such as -version as the executable and fails.
        javaHome?.let { "$it/lib/server:$it/lib:$it/lib/jli:$executionPrefix/lib" } ?: "$executionPrefix/lib"

    /** Creates an SDK Build-Tools overlay from native Termux binaries and verified Java tool JARs. */
    fun configureBuildTools(prefix: File, sdkRoot: File, version: String = "37.0.0"): BuildToolsSetup {
        require(version.matches(Regex("\\d+\\.\\d+\\.\\d+"))) { "Invalid Build Tools version." }
        val sourcePaths = mapOf(
            "aapt2" to File(prefix, "bin/aapt2"),
            "aidl" to File(prefix, "bin/aidl"),
            "zipalign" to File(prefix, "bin/zipalign"),
            "d8" to File(prefix, "bin/d8"),
            "apksigner" to File(prefix, "bin/apksigner")
        )
        val jarPaths = mapOf(
            "d8.jar" to File(prefix, "share/java/d8.jar"),
            "apksigner.jar" to File(prefix, "share/java/apksigner.jar")
        )
        val missing = buildList {
            sourcePaths.forEach { (name, file) -> if (!file.isFile || !file.canExecute()) add(name) }
            if (!validJar(jarPaths.getValue("d8.jar"), listOf("com/android/tools/r8/D8.class"))) add("d8.jar")
            if (!validJar(jarPaths.getValue("apksigner.jar"), listOf("com/android/apksigner/ApkSignerTool.class"))) add("apksigner.jar")
            if (javaHome(prefix) == null) add("openjdk-21")
        }
        val destination = File(sdkRoot, "build-tools/$version")
        if (missing.isNotEmpty()) return BuildToolsSetup(destination, missing)

        val stage = File(destination.parentFile, ".$version.nexcode-staging")
        val backup = File(destination.parentFile, ".$version.nexcode-previous")
        stage.deleteRecursively()
        backup.deleteRecursively()
        check(stage.mkdirs()) { "Could not prepare Android Build Tools staging directory." }
        try {
            sourcePaths.forEach { (name, source) -> installLinkOrCopy(source, File(stage, name)) }
            val lib = File(stage, "lib").apply { check(isDirectory || mkdirs()) }
            jarPaths.forEach { (name, source) -> installLinkOrCopy(source, File(lib, name)) }
            File(stage, "source.properties").writeText(
                "Pkg.Desc=Android SDK Build-Tools (NEXCODE native Termux overlay)\n" +
                    "Pkg.UserSrc=false\nPkg.Revision=$version\nPkg.Path=build-tools;$version\n"
            )
            if (destination.exists()) check(destination.renameTo(backup)) { "Could not preserve the previous Android Build Tools overlay." }
            try {
                check(stage.renameTo(destination)) { "Could not install the Android Build Tools overlay." }
                backup.deleteRecursively()
            } catch (error: Exception) {
                if (backup.exists() && !destination.exists()) backup.renameTo(destination)
                throw error
            }
        } catch (error: Exception) {
            stage.deleteRecursively()
            if (backup.exists() && !destination.exists()) backup.renameTo(destination)
            throw error
        }
        val stillMissing = nativeBuildTools.filter { name ->
            val file = File(destination, name)
            !file.isFile || !file.canExecute()
        } + listOf("d8.jar", "apksigner.jar").filter { name ->
            !File(destination, "lib/$name").isFile
        }
        return BuildToolsSetup(destination, stillMissing)
    }

    fun buildEngineMissing(prefix: File, sdkRoot: File, version: String = "37.0.0"): List<String> {
        val missing = mutableListOf<String>()
        if (javaHome(prefix) == null) missing += "JDK 21"
        missing += brokenPackages(prefix, listOf("d8", "apksigner", "openjdk-21"))
        listOf("aapt2", "aidl", "zipalign").forEach { name ->
            val binary = File(prefix, "bin/$name")
            if (!binary.isFile || !binary.canExecute()) missing += name
        }
        val buildTools = File(sdkRoot, "build-tools/$version")
        nativeBuildTools.forEach { name ->
            val binary = File(buildTools, name)
            if (!binary.isFile || !binary.canExecute()) missing += "build-tools/$version/$name"
        }
        listOf("d8.jar", "apksigner.jar").forEach { name ->
            if (!File(buildTools, "lib/$name").isFile) missing += "build-tools/$version/lib/$name"
        }
        if (!AndroidSdkInstaller(sdkRoot, File(sdkRoot, ".sdk-check")).installed(36)) {
            missing += "platforms/android-36 (complete platform package)"
        }
        return missing.distinct()
    }

    private fun installLinkOrCopy(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        if (destination.exists() || Files.isSymbolicLink(destination.toPath())) destination.delete()
        try {
            Files.createSymbolicLink(destination.toPath(), source.canonicalFile.toPath())
        } catch (_: Exception) {
            Files.copy(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            if (source.canExecute()) destination.setExecutable(true, false)
        }
    }

    fun rewriteLauncher(name: String, text: String): String? {
        val spec = launchers[name] ?: return null
        val termuxJar = "/data/data/com.termux/files/usr/share/java/${spec.jar}"
        if (!text.startsWith("#!") || !text.contains(spec.main) || !text.contains(termuxJar)) return null
        // The launcher is shared by the app and shell UID copies. A fixed
        // deployed path would just move the failure to the app execution tier.
        val path = Regex("[\"']?${Regex.escape(termuxJar)}[\"']?")
        val rewritten = path.replace(text) { "\"\${PREFIX:?Linux environment prefix is not set}/share/java/${spec.jar}\"" }
        return "#!/system/bin/sh\n" + rewritten.substringAfter('\n')
    }

    fun repairLaunchers(prefix: File, installed: Collection<String>): Int {
        return launchers.filterValues { it.pkg in installed }.keys.count { name ->
            val file = File(prefix, "bin/$name")
            if (!file.isFile) return@count false
            val repaired = rewriteLauncher(name, file.readText()) ?: return@count false
            file.writeText(repaired)
            true
        }
    }

    fun brokenPackages(prefix: File, installed: Collection<String>): List<String> = installed.filter { name ->
        when {
            name == "d8" -> listOf("bin/d8", "bin/r8").any { !File(prefix, it).isFile } ||
                !validJar(File(prefix, "share/java/d8.jar"), listOf("com/android/tools/r8/D8.class", "com/android/tools/r8/R8.class"))
            name == "apksigner" -> !File(prefix, "bin/apksigner").isFile ||
                !validJar(File(prefix, "share/java/apksigner.jar"), listOf("com/android/apksigner/ApkSignerTool.class"))
            name.matches(Regex("openjdk-\\d+")) -> {
                val home = File(prefix, "lib/jvm/java-${name.removePrefix("openjdk-")}-openjdk")
                listOf("bin/java", "bin/javac", "lib/modules").any { !File(home, it).isFile }
            }
            name in listOf("aapt2", "aidl", "zipalign") -> !File(prefix, "bin/$name").let { it.isFile && it.canExecute() }
            else -> false
        }
    }

    private fun validJar(jar: File, classes: List<String>): Boolean = runCatching {
        ZipFile(jar).use { zip ->
            classes.all { zip.getEntry(it) != null }
        }
    }.getOrDefault(false)

    fun status(prefix: File, installed: Collection<String>, executionPrefix: String): String {
        val home = javaHome(prefix, executionPrefix)
        val dex = when {
            "d8" !in installed -> "D8 não instalado (instale d8)"
            "d8" in brokenPackages(prefix, listOf("d8")) -> "Arquivos D8 ausentes/inválidos"
            else -> "D8 disponível"
        }
        val nativeMissing = listOf("aapt2", "aidl", "zipalign").filter { !File(prefix, "bin/$it").let { f -> f.isFile && f.canExecute() } }
        val signer = if ("apksigner" in installed && "apksigner" !in brokenPackages(prefix, listOf("apksigner"))) "apksigner disponível" else "apksigner ausente/inválido"
        return "${home?.let { "Java home: $it" } ?: "JDK não instalado (instale openjdk-21)"}; $dex; $signer; " +
            if (nativeMissing.isEmpty()) "aapt2/aidl/zipalign disponíveis." else "Ferramentas nativas ausentes: ${nativeMissing.joinToString()} ."
    }
}
