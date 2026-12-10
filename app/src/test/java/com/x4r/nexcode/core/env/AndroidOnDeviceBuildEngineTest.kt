package com.x4r.nexcode.core.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class AndroidOnDeviceBuildEngineTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun refusesToBuildWhenGradleWrapperIsMissing() {
        val project = temporaryFolder.newFolder("project")
        val engine = AndroidOnDeviceBuildEngine(
            linuxPrefix = temporaryFolder.newFolder("linux"),
            androidSdkRoot = temporaryFolder.newFolder("sdk"),
            outputDirectory = temporaryFolder.newFolder("output")
        )
        assertThrows(IllegalArgumentException::class.java) { engine.build(project) }
    }

    @Test
    fun reportsMissingJdkBeforeStartingProcess() {
        val project = temporaryFolder.newFolder("project-with-wrapper")
        temporaryFolder.newFile("project-with-wrapper/gradlew")
        temporaryFolder.newFile("project-with-wrapper/settings.gradle.kts")
        val engine = AndroidOnDeviceBuildEngine(
            linuxPrefix = temporaryFolder.newFolder("linux-without-jdk"),
            androidSdkRoot = temporaryFolder.newFolder("sdk-without-platform"),
            outputDirectory = temporaryFolder.newFolder("output-no-jdk")
        )
        assertThrows(IllegalStateException::class.java) { engine.build(project) }
    }

    @Test
    fun defaultBuildTimeoutIsSixtyMinutes() {
        assertEquals(60L * 60 * 1000, AndroidOnDeviceBuildEngine.DEFAULT_BUILD_TIMEOUT_MS)
        // A custom timeout is accepted at construction; the watchdog that
        // enforces it is tested directly below (a full build needs the
        // on-device toolchain).
        AndroidOnDeviceBuildEngine(
            linuxPrefix = temporaryFolder.newFolder("linux-timeout"),
            androidSdkRoot = temporaryFolder.newFolder("sdk-timeout"),
            outputDirectory = temporaryFolder.newFolder("output-timeout"),
            buildTimeoutMs = 5L * 60 * 1000
        )
    }

    @Test
    fun buildCommandWrapsTheBuildInSetsidWhenAvailable() {
        val wrapper = File("/tmp/nexcode project/gradlew")
        val buildTools = File("/tmp/nexcode sdk/build-tools/37.0.0")
        val command = AndroidOnDeviceBuildEngine.buildCommand(wrapper, buildTools, useSetsid = true)
        assertEquals("/system/bin/setsid", command.first())
        assertTrue(command.contains("/system/bin/sh"))
        assertTrue(command.contains("exec \"\$@\""))
        assertTrue(command.contains(wrapper.absolutePath))
        assertTrue(command.contains("-Pandroid.aapt2FromMavenOverride=${File(buildTools, "aapt2").absolutePath}"))
        assertEquals("assembleDebug", command.last())
    }

    @Test
    fun buildCommandWithoutSetsidKeepsThePlainCommand() {
        val wrapper = File("/tmp/nexcode project/gradlew")
        val buildTools = File("/tmp/nexcode sdk/build-tools/37.0.0")
        val command = AndroidOnDeviceBuildEngine.buildCommand(wrapper, buildTools, useSetsid = false)
        assertEquals("/system/bin/sh", command.first())
        assertEquals("assembleDebug", command.last())
    }

    @Test
    fun killProcessTreeKillsTheWholeSessionGroup() {
        // Host-only test of the M-15 group kill: needs setsid(1).
        assumeTrue(File("/usr/bin/setsid").exists())
        val heartbeat = File(temporaryFolder.root, "heartbeat.txt")
        val process = ProcessBuilder(
            "/usr/bin/setsid", "/bin/sh", "-c",
            "while true; do echo tick >> \"${heartbeat.absolutePath}\"; sleep 0.1; done"
        ).start()
        try {
            Thread.sleep(600)
            assertTrue(process.isAlive)
            assertTrue(heartbeat.isFile && heartbeat.length() > 0)
            AndroidOnDeviceBuildEngine.killProcessTree(process, sessionLeader = true)
            val deadline = System.currentTimeMillis() + 3000
            while (process.isAlive && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertFalse("build process survived the group kill", process.isAlive)
            val sizeAfterKill = heartbeat.length()
            Thread.sleep(600)
            assertEquals("a child kept writing after the group kill", sizeAfterKill, heartbeat.length())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    @Test
    fun timeoutWatchdogKillsAHungBuild() {
        assumeTrue(File("/usr/bin/setsid").exists())
        val process = ProcessBuilder("/usr/bin/setsid", "/bin/sh", "-c", "sleep 30").start()
        val fired = AtomicBoolean(false)
        val watchdog = AndroidOnDeviceBuildEngine.startTimeoutWatchdog(process, true, 300L) {
            fired.set(true)
        }
        try {
            val deadline = System.currentTimeMillis() + 5000
            while (process.isAlive && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertTrue("watchdog did not fire", fired.get())
            assertFalse("hung process survived the watchdog", process.isAlive)
        } finally {
            watchdog.interrupt()
            if (process.isAlive) process.destroyForcibly()
        }
    }

    @Test
    fun timeoutWatchdogDoesNotFireForAFinishedBuild() {
        assumeTrue(File("/usr/bin/setsid").exists())
        val process = ProcessBuilder("/usr/bin/setsid", "/bin/sh", "-c", "exit 0").start()
        assertTrue(process.waitFor(5, TimeUnit.SECONDS))
        val fired = AtomicBoolean(false)
        val watchdog = AndroidOnDeviceBuildEngine.startTimeoutWatchdog(process, true, 10_000L) {
            fired.set(true)
        }
        try {
            watchdog.interrupt()
            watchdog.join(1000)
            assertFalse("watchdog fired for a finished build", fired.get())
        } finally {
            watchdog.interrupt()
            if (process.isAlive) process.destroyForcibly()
        }
    }
}
