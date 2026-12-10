package com.x4r.nexcode.core.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

class LinuxEnvironmentTest {

    @Test fun `PackageIndex parses fields and deps`() {
        val text = """
            Package: bash
            Version: 5.2.15-2
            Depends: libc, libandroid-support
            Filename: pool/main/b/bash_5.2.15-2_aarch64.deb
            Size: 123456
            SHA256: aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899
            Description: The GNU Bourne Again Shell

            Package: git
            Version: 2.43.0
            Filename: pool/main/g/git_2.43.0_aarch64.deb
            Size: 999
            SHA256: 00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff
            Description: fast, scalable, distributed revision control system
        """.trimIndent()
        val index = PackageIndex.parse(text)
        assertEquals(2, index.size)
        assertEquals(listOf("libc", "libandroid-support"), index["bash"]!!.depends)
        assertEquals("The GNU Bourne Again Shell", index["bash"]!!.description)
    }

    @Test fun `PackageIndex resolve follows transitive deps and reports missing`() {
        val index = mapOf(
            "a" to PkgMeta("a", "1", listOf("b"), "a.deb", 1, "x"),
            "b" to PkgMeta("b", "1", emptyList(), "b.deb", 1, "x")
        )
        val (resolved, missing) = PackageIndex.resolve(listOf("a", "nope"), index)
        assertEquals(listOf("b", "a"), resolved.map { it.name })
        assertEquals(listOf("nope"), missing)
    }

    @Test fun `TermuxLinkRewrite rewrites termux absolute links`() {
        assertEquals("bash", TermuxLinkRewrite.relativeTarget("/data/data/com.termux/files/usr/bin/bash", "bin/bzcmp"))
        assertEquals("../libfoo.so", TermuxLinkRewrite.relativeTarget("/data/data/com.termux/files/usr/lib/libfoo.so", "lib/sub/link"))
        assertNull(TermuxLinkRewrite.relativeTarget("/usr/bin/bash", "bin/x"))
        assertNull(TermuxLinkRewrite.relativeTarget("relative/path", "bin/x"))
    }

    @Test fun `PackageIndex supports CRLF and dependency alternatives`() {
        val text = listOf(
            "Package: app", "Version: 1", "Depends: missing-virtual (>= 2) | libgood (>= 1), c-runtime", "Filename: pool/app.deb", "Size: 1", "SHA256: ${"a".repeat(64)}", "",
            "Package: libgood", "Version: 1", "Filename: pool/libgood.deb", "Size: 1", "SHA256: ${"b".repeat(64)}", "",
            "Package: libc", "Version: 1", "Provides: c-runtime", "Filename: pool/libc.deb", "Size: 1", "SHA256: ${"c".repeat(64)}", ""
        ).joinToString("\r\n")
        val index = PackageIndex.parse(text)
        val (resolved, missing) = PackageIndex.resolve(listOf("app"), index)
        assertEquals(listOf("libgood", "libc", "app"), resolved.map { it.name })
        assertTrue(missing.isEmpty())
    }

    @Test fun `PackageIndex keeps alternatives when both have version constraints`() {
        val text = listOf(
            "Package: app", "Version: 1", "Depends: option-a (>= 2) | option-b (>= 1)", "Filename: app.deb", "Size: 1", "SHA256: ${"a".repeat(64)}", "",
            "Package: option-b", "Version: 1", "Filename: option-b.deb", "Size: 1", "SHA256: ${"b".repeat(64)}", ""
        ).joinToString("\n")
        val index = PackageIndex.parse(text)
        assertEquals(listOf("option-a|option-b"), index["app"]!!.depends)
        val (resolved, missing) = PackageIndex.resolve(listOf("app"), index)
        assertEquals(listOf("option-b", "app"), resolved.map { it.name })
        assertTrue(missing.isEmpty())
    }

    @Test fun `PackageIndex resolver handles dependency cycles`() {
        val index = mapOf(
            "a" to PkgMeta("a", "1", listOf("b"), "a.deb", 1, "a"),
            "b" to PkgMeta("b", "1", listOf("a"), "b.deb", 1, "b")
        )
        val (resolved, missing) = PackageIndex.resolve(listOf("a"), index)
        assertEquals(listOf("b", "a"), resolved.map { it.name })
        assertTrue(missing.isEmpty())
    }

    @Test fun `PocketLinuxRuntime refuses missing distro rootfs instead of creating an empty guest`() {
        val prefix = Files.createTempDirectory("nexcode-proot-prefix").toFile()
        val appFiles = Files.createTempDirectory("nexcode-app-files").toFile()
        File(prefix, "bin/proot").apply { parentFile!!.mkdirs(); writeText("stub"); setExecutable(true) }
        File(prefix, "bin/python").apply { writeText("stub"); setExecutable(true) }
        File(prefix, "bin/proot-distro").apply { writeText("stub"); setExecutable(true) }
        val error = runCatching {
            PocketLinuxRuntime.prepare(prefix, PocketLinuxDistribution.DEBIAN_TRIXIE, appFiles)
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException || error is IllegalArgumentException)
        assertTrue(!File(prefix, "var/lib/proot-distro/containers/nexcode-debian/rootfs").exists())
        prefix.deleteRecursively()
        appFiles.deleteRecursively()
    }

    @Test fun `PocketLinuxRuntime uses app private proot distro and isolated workspace bind`() {
        val prefix = Files.createTempDirectory("nexcode-proot-prefix").toFile()
        val appFiles = Files.createTempDirectory("workspace with spaces").toFile()
        val rootfs = File(prefix, "var/lib/proot-distro/containers/nexcode-debian/rootfs")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/os-release").writeText("ID=debian\nVERSION_ID=12\n")
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/bash").apply { writeText("stub"); setExecutable(true) }
        File(rootfs, "bin/sh").apply { writeText("stub"); setExecutable(true) }
        File(rootfs.parentFile, "manifest.json").writeText("{\"image_ref\":\"debian:trixie\",\"arch\":\"aarch64\"}")
        File(prefix, "bin/proot").apply { parentFile!!.mkdirs(); writeText("stub"); setExecutable(true) }
        File(prefix, "bin/python").apply { writeText("stub"); setExecutable(true) }
        File(prefix, "bin/proot-distro").apply { writeText("stub"); setExecutable(true) }

        val spec = PocketLinuxRuntime.prepare(prefix, PocketLinuxDistribution.DEBIAN_TRIXIE, appFiles)
        assertEquals(File(prefix, "bin/python").absolutePath, spec.executable)
        assertEquals(File(prefix, "bin/proot-distro").absolutePath, spec.arguments[0])
        assertTrue(spec.arguments.contains("--isolated"))
        assertTrue(spec.arguments.contains("${appFiles.canonicalPath}:/workspace"))
        assertTrue(spec.arguments.contains("nexcode-debian"))
        assertEquals(prefix.canonicalPath, spec.environment["TERMUX__PREFIX"])
        assertEquals("/workspace", spec.arguments[spec.arguments.indexOf("--work-dir") + 1])
        assertEquals(rootfs.canonicalPath, spec.guestRoot.canonicalPath)
        prefix.deleteRecursively()
        appFiles.deleteRecursively()
    }

    @Test fun `PocketLinuxDistroInstaller validates the rootfs before reporting success`() {
        runBlocking {
            val prefix = Files.createTempDirectory("nexcode-distro-installer").toFile()
            val bin = File(prefix, "bin").apply { mkdirs() }
            File(bin, "proot").apply { writeText("stub"); setExecutable(true) }
            File(bin, "proot-distro").apply { writeText("stub"); setExecutable(true) }
            val python = File(bin, "python")
            val argsLog = File(prefix, "installer-args.txt")
            python.writeText("""#!/bin/sh
printf '%s\n' "${'$'}@" > "${'$'}TERMUX__PREFIX/installer-args.txt"
printf 'Simulated OCI download complete\n'
ROOT="${'$'}TERMUX__PREFIX/var/lib/proot-distro/containers/nexcode-debian/rootfs"
/bin/mkdir -p "${'$'}ROOT/etc" "${'$'}ROOT/bin"
printf 'ID=debian\nVERSION_ID=13\n' > "${'$'}ROOT/etc/os-release"
printf '#!/bin/sh\nexit 0\n' > "${'$'}ROOT/bin/sh"
/bin/chmod 755 "${'$'}ROOT/bin/sh"
printf '{"image_ref":"debian:trixie","arch":"aarch64"}\n' > "${'$'}TERMUX__PREFIX/var/lib/proot-distro/containers/nexcode-debian/manifest.json"
exit 0
""")
            python.setExecutable(true)
            val output = mutableListOf<String>()
            // BASELINE (0.9.9): the free-space probe is injected (1 GiB) so
            // this test runs on a small tmpfs; the 512 MiB production
            // requirement itself is unchanged (see the refusal test below).
            val installer = PocketLinuxDistroInstaller(
                prefix,
                supportedAbis = { listOf("arm64-v8a") },
                freeSpaceBytes = { 1024L * 1024L * 1024L }
            )
            val first = installer.install(PocketLinuxDistribution.DEBIAN_TRIXIE) { output += it }
            assertFalse(first.alreadyInstalled)
            assertTrue(first.rootfs.isDirectory)
            assertTrue(output.any { it.contains("Simulated OCI download complete") })
            // M-03: the install ran with the digest-pinned reference and
            // reports which digest was installed.
            assertEquals(PocketLinuxDistribution.DEBIAN_TRIXIE.pinnedDigest, first.imageDigest)
            val installArgs = argsLog.readLines()
            assertTrue(installArgs.first().endsWith("/bin/proot-distro"))
            assertTrue(installArgs.containsAll(listOf("install", "--name", "nexcode-debian", "--architecture", "aarch64", PocketLinuxDistribution.DEBIAN_TRIXIE.installReference())))
            val second = installer.install(PocketLinuxDistribution.DEBIAN_TRIXIE)
            assertTrue(second.alreadyInstalled)
            assertEquals(PocketLinuxDistribution.DEBIAN_TRIXIE.pinnedDigest, second.imageDigest)
            prefix.deleteRecursively()
        }
    }

    @Test fun `PocketLinuxDistroInstaller refuses a nonzero upstream installer exit`() {
        runBlocking {
            val prefix = Files.createTempDirectory("nexcode-distro-failed-install").toFile()
            val bin = File(prefix, "bin").apply { mkdirs() }
            File(bin, "proot").apply { writeText("stub"); setExecutable(true) }
            File(bin, "proot-distro").apply { writeText("stub"); setExecutable(true) }
            File(bin, "python").apply {
                writeText("#!/bin/sh\nprintf 'registry unavailable\n'\nexit 23\n")
                setExecutable(true)
            }
            val error = runCatching {
                PocketLinuxDistroInstaller(
                    prefix,
                    supportedAbis = { listOf("arm64-v8a") },
                    freeSpaceBytes = { 1024L * 1024L * 1024L }
                ).install(PocketLinuxDistribution.DEBIAN_TRIXIE)
            }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertTrue(error?.message.orEmpty().contains("código 23"))
            assertFalse(PocketLinuxDistribution.DEBIAN_TRIXIE.rootfs(prefix).exists())
            prefix.deleteRecursively()
        }
    }

    @Test fun `PocketLinuxDistribution rejects rootfs without matching OCI manifest`() {
        val container = Files.createTempDirectory("missing-oci-manifest").toFile()
        val rootfs = File(container, "rootfs")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/os-release").writeText("ID=debian\nVERSION_ID=13\n")
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/sh").apply { writeText("stub"); setExecutable(true) }
        assertTrue(runCatching { PocketLinuxDistribution.DEBIAN_TRIXIE.validateRootfs(rootfs) }.isFailure)
        container.deleteRecursively()
    }

    @Test fun `PocketLinuxDistribution rejects symlinked parent inside private prefix`() {
        val prefix = Files.createTempDirectory("pocket-linux-prefix").toFile()
        val containerPath = File(prefix, "var/lib/proot-distro/containers/nexcode-debian")
        val redirected = File(prefix, "redirected-container")
        File(redirected, "rootfs/etc").mkdirs()
        File(redirected, "rootfs/etc/os-release").writeText("ID=debian\n")
        File(redirected, "rootfs/bin").mkdirs()
        File(redirected, "rootfs/bin/sh").apply { writeText("stub"); setExecutable(true) }
        File(redirected, "manifest.json").writeText("{\"image_ref\":\"debian:trixie\",\"arch\":\"aarch64\"}")
        check(containerPath.parentFile.mkdirs())
        Files.createSymbolicLink(containerPath.toPath(), redirected.toPath())

        assertTrue(runCatching {
            PocketLinuxDistribution.DEBIAN_TRIXIE.validateRootfs(
                PocketLinuxDistribution.DEBIAN_TRIXIE.rootfs(prefix), prefix
            )
        }.isFailure)
        prefix.deleteRecursively()
    }

    @Test fun `PocketLinuxDistribution rejects wrong guest identity and maps Android ABIs`() {
        assertEquals("aarch64", PocketLinuxDistribution.architectureFor(listOf("arm64-v8a")))
        assertEquals("x86_64", PocketLinuxDistribution.architectureFor(listOf("x86_64")))
        val container = Files.createTempDirectory("wrong-distro-container").toFile()
        val rootfs = File(container, "rootfs").apply { mkdirs() }
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/os-release").writeText("ID=ubuntu\n")
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/sh").apply { writeText("stub"); setExecutable(true) }
        File(container, "manifest.json").writeText("{\"image_ref\":\"debian:trixie\",\"arch\":\"aarch64\"}")
        assertTrue(runCatching { PocketLinuxDistribution.DEBIAN_TRIXIE.validateRootfs(rootfs) }.isFailure)
        container.deleteRecursively()
        assertTrue(File(System.getProperty("java.io.tmpdir")).isDirectory)
    }

    @Test fun `Deb archive extractor rejects non ar input`() {
        val file = Files.createTempFile("not-deb", ".deb").toFile()
        file.writeText("not a deb")
        val prefix = Files.createTempDirectory("nexcode-deb-prefix").toFile()
        val error = runCatching { DebArchiveInstaller().extract(file, prefix) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException || error is java.io.IOException)
        file.delete()
        prefix.deleteRecursively()
    }

    @Test fun `Android SDK platform is not ready when only android jar exists`() {
        val sdkRoot = Files.createTempDirectory("nexcode-sdk-partial").toFile()
        val platform = File(sdkRoot, "platforms/android-36").apply { mkdirs() }
        File(platform, "android.jar").writeBytes(ByteArray(1_100_000))
        val installer = AndroidSdkInstaller(sdkRoot, Files.createTempDirectory("nexcode-sdk-work").toFile())
        assertFalse(installer.installed(36))
        sdkRoot.deleteRecursively()
    }

    @Test fun `Android SDK platform extractor preserves verified platform metadata`() {
        val sdkRoot = Files.createTempDirectory("nexcode-sdk-extract").toFile()
        val work = Files.createTempDirectory("nexcode-sdk-work").toFile()
        val archive = File(work, "platform.zip")
        java.util.zip.ZipOutputStream(archive.outputStream()).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("android-36/android.jar", ByteArray(1_100_000) { 1 })
            entry("android-36/framework.aidl", "// platform aidl".toByteArray())
            entry("android-36/source.properties", "AndroidVersion.ApiLevel=36\nPkg.Revision=1\n".toByteArray())
        }
        val installer = AndroidSdkInstaller(sdkRoot, work)
        installer.extractPlatformArchive(archive, 36)
        assertTrue(AndroidSdkRepository.androidJar(sdkRoot, 36).isFile)
        assertTrue(File(sdkRoot, "platforms/android-36/framework.aidl").isFile)
        assertTrue(File(sdkRoot, "platforms/android-36/source.properties").readText().contains("AndroidVersion.ApiLevel=36"))
        sdkRoot.deleteRecursively()
        work.deleteRecursively()
    }

    @Test fun `Android SDK platform extractor rejects zip traversal`() {
        val sdkRoot = Files.createTempDirectory("nexcode-sdk-traversal").toFile()
        val work = Files.createTempDirectory("nexcode-sdk-work").toFile()
        val archive = File(work, "bad.zip")
        java.util.zip.ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("android-36/../../escape.txt"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
        }
        val installer = AndroidSdkInstaller(sdkRoot, work)
        assertTrue(runCatching { installer.extractPlatformArchive(archive, 36) }.isFailure)
        assertFalse(File(sdkRoot, "escape.txt").exists())
        sdkRoot.deleteRecursively()
        work.deleteRecursively()
    }

    @Test fun `AndroidSdkRepository parses a platform archive`() {
        val listing = """
            <repository><remotePackage path="platforms;android-35">
            <archives><archive><complete>
            <size>12345678</size>
            <checksum type="sha1">0123456789abcdef0123456789abcdef01234567</checksum>
            <url>android-35_r01.zip</url>
            </complete></archive></archives>
            </remotePackage></repository>
        """.trimIndent()
        val archive = AndroidSdkRepository.platformArchive(listing, 35)!!
        assertEquals("android-35_r01.zip", archive.file)
        assertEquals(12345678L, archive.bytes)
        assertEquals("0123456789abcdef0123456789abcdef01234567", archive.sha1)
    }

    @Test fun `AndroidSdkRepository rejects other api levels and non-zip urls`() {
        val listing = "<remotePackage path=\"platforms;android-34\"><archives><archive><complete><size>1</size><checksum type=\"sha1\">${"a".repeat(40)}</checksum><url>android-34_r01.zip</url></complete></archive></archives></remotePackage>"
        assertNull(AndroidSdkRepository.platformArchive(listing, 35))
    }

    @Test fun `AndroidBuildToolchain reports missing native tools before build`() {
        val prefix = Files.createTempDirectory("nexcode-tools-missing").toFile()
        val sdk = Files.createTempDirectory("nexcode-tools-sdk").toFile()
        val setup = AndroidBuildToolchain.configureBuildTools(prefix, sdk)
        assertFalse(setup.ready)
        assertTrue(setup.missing.containsAll(listOf("aapt2", "aidl", "zipalign", "d8", "apksigner", "d8.jar", "apksigner.jar", "openjdk-21")))
        prefix.deleteRecursively()
        sdk.deleteRecursively()
    }

    @Test fun `AndroidBuildToolchain creates native SDK overlay after prerequisites exist`() {
        val prefix = Files.createTempDirectory("nexcode-tools-prefix").toFile()
        val sdk = Files.createTempDirectory("nexcode-tools-sdk").toFile()
        listOf("aapt2", "aidl", "zipalign", "d8", "apksigner").forEach { name ->
            File(prefix, "bin/$name").apply { parentFile!!.mkdirs(); writeText("#!/system/bin/sh\nexit 0\n"); setExecutable(true) }
        }
        val jdk = File(prefix, "lib/jvm/java-21-openjdk").apply { mkdirs() }
        listOf("bin/java", "bin/javac", "lib/modules").forEach { File(jdk, it).apply { parentFile!!.mkdirs(); writeText("stub") } }
        fun jar(path: File, classes: List<String>) {
            path.parentFile!!.mkdirs()
            java.util.zip.ZipOutputStream(path.outputStream()).use { zip ->
                classes.forEach { name ->
                    zip.putNextEntry(java.util.zip.ZipEntry(name))
                    zip.write(byteArrayOf(1))
                    zip.closeEntry()
                }
            }
        }
        jar(File(prefix, "share/java/d8.jar"), listOf("com/android/tools/r8/D8.class", "com/android/tools/r8/R8.class"))
        jar(File(prefix, "share/java/apksigner.jar"), listOf("com/android/apksigner/ApkSignerTool.class"))
        val setup = AndroidBuildToolchain.configureBuildTools(prefix, sdk)
        assertTrue(setup.missing.toString(), setup.ready)
        assertTrue(File(setup.directory, "aapt2").canExecute())
        assertTrue(File(setup.directory, "zipalign").canExecute())
        assertTrue(File(setup.directory, "lib/d8.jar").isFile)
        assertTrue(File(setup.directory, "source.properties").readText().contains("Pkg.Revision=37.0.0"))
        prefix.deleteRecursively()
        sdk.deleteRecursively()
    }

    @Test fun `Android Build Engine passes the native aapt2 override to Gradle`() {
        val wrapper = File("/tmp/nexcode project/gradlew")
        val buildTools = File("/tmp/nexcode sdk/build-tools/37.0.0")
        val command = AndroidOnDeviceBuildEngine.buildCommand(wrapper, buildTools, useSetsid = false)
        assertEquals("/system/bin/sh", command.first())
        assertTrue(command.contains("-Pandroid.aapt2FromMavenOverride=${File(buildTools, "aapt2").absolutePath}"))
        assertEquals("assembleDebug", command.last())
    }

    @Test fun `AndroidBuildToolchain finds the newest JDK`() {
        val prefix = Files.createTempDirectory("nexcode-prefix").toFile()
        val jvm = File(prefix, "lib/jvm").apply { mkdirs() }
        File(jvm, "java-17-openjdk/bin").mkdirs()
        File(jvm, "java-17-openjdk/bin/java").createNewFile()
        File(jvm, "java-21-openjdk/bin").mkdirs()
        File(jvm, "java-21-openjdk/bin/java").createNewFile()
        val home = AndroidBuildToolchain.javaHome(prefix)
        assertTrue(home!!.name.contains("21"))
        prefix.deleteRecursively()
    }

    @Test fun `LocalLinuxEnvironment reports real prefix state`() {
        val env = LocalLinuxEnvironment()
        val missing = Files.createTempDirectory("nexcode-noprefix").toFile()
        val status = env.status(missing)
        assertEquals(LinuxEnvironmentState.NOT_INSTALLED, status.state)
        assertTrue(env.install(missing, listOf("bash")).state == LinuxEnvironmentState.EXTRACTION_BLOCKED)
        missing.deleteRecursively()
    }

    @Test fun `PocketLinuxDistroInstaller refuses install when free space is below 512 MiB`() {
        runBlocking {
            val prefix = Files.createTempDirectory("nexcode-distro-low-space").toFile()
            val bin = File(prefix, "bin").apply { mkdirs() }
            File(bin, "proot").apply { writeText("stub"); setExecutable(true) }
            File(bin, "proot-distro").apply { writeText("stub"); setExecutable(true) }
            File(bin, "python").apply { writeText("#!/bin/sh\nexit 0\n"); setExecutable(true) }
            // BASELINE (0.9.9): the production requirement is NOT relaxed —
            // injecting 100 MiB must still refuse the install.
            val error = runCatching {
                PocketLinuxDistroInstaller(
                    prefix,
                    supportedAbis = { listOf("arm64-v8a") },
                    freeSpaceBytes = { 100L * 1024L * 1024L }
                ).install(PocketLinuxDistribution.DEBIAN_TRIXIE)
            }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertTrue(error?.message.orEmpty().contains("512 MiB"))
            prefix.deleteRecursively()
        }
    }

    @Test fun `PocketLinuxDistribution pins OCI images by digest`() {
        val debian = PocketLinuxDistribution.DEBIAN_TRIXIE
        assertEquals("debian:trixie", debian.imageReference)
        assertEquals(
            "sha256:3cda3ca472ce45507a5109c6a3907093e24d9ae67d55954c9a07a45665dafba2",
            debian.pinnedDigest
        )
        assertEquals(
            "debian:trixie@sha256:3cda3ca472ce45507a5109c6a3907093e24d9ae67d55954c9a07a45665dafba2",
            debian.installReference()
        )
        val ubuntu = PocketLinuxDistribution.UBUNTU_26_04
        assertEquals("ubuntu:26.04", ubuntu.imageReference)
        assertEquals(
            "ubuntu:26.04@sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd",
            ubuntu.installReference()
        )
    }

    private fun distroContainerWithManifest(imageRef: String): Pair<File, File> {
        val container = Files.createTempDirectory("oci-manifest-container").toFile()
        val rootfs = File(container, "rootfs")
        File(rootfs, "etc").mkdirs()
        File(rootfs, "etc/os-release").writeText("ID=debian\nVERSION_ID=13\n")
        File(rootfs, "bin").mkdirs()
        File(rootfs, "bin/sh").apply { writeText("stub"); setExecutable(true) }
        File(container, "manifest.json").writeText("{\"image_ref\":\"$imageRef\",\"arch\":\"aarch64\"}")
        return container to rootfs
    }

    @Test fun `PocketLinuxDistribution accepts a manifest recording the digest-pinned reference`() {
        val (container, rootfs) = distroContainerWithManifest(
            PocketLinuxDistribution.DEBIAN_TRIXIE.installReference()
        )
        PocketLinuxDistribution.DEBIAN_TRIXIE.validateRootfs(rootfs)
        container.deleteRecursively()
    }

    @Test fun `PocketLinuxDistribution rejects a manifest recording a different digest`() {
        val (container, rootfs) = distroContainerWithManifest(
            "debian:trixie@sha256:${"0".repeat(64)}"
        )
        assertTrue(runCatching {
            PocketLinuxDistribution.DEBIAN_TRIXIE.validateRootfs(rootfs)
        }.isFailure)
        container.deleteRecursively()
    }

    @Test fun `PocketLinuxRuntime does not leak the app version into the guest environment`() {
        val prefix = Files.createTempDirectory("nexcode-runtime-env").toFile()
        val home = File(prefix, "home/nexcode").apply { mkdirs() }
        val proot = File(prefix, "bin/proot").apply { parentFile!!.mkdirs(); writeText("stub") }
        val env = PocketLinuxRuntime.prootDistroEnvironment(prefix, home, proot)
        assertFalse(env.containsKey("TERMUX_VERSION"))
        assertFalse(env.containsKey("TERMUX_APP__APP_VERSION_NAME"))
        assertEquals("com.x4r.nexcode", env["TERMUX_APP__PACKAGE_NAME"])
        assertEquals(prefix.canonicalPath, env["TERMUX__PREFIX"])
        prefix.deleteRecursively()
    }
}
