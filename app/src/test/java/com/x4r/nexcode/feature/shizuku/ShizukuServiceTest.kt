package com.x4r.nexcode.feature.shizuku

import android.os.IBinder
import android.os.Parcel
import com.x4r.nexcode.INexcodeService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Regression tests for the 0.9.9 Shizuku hardening (EQUIPE B):
 * L-24 (frozen transaction codes + refresh() state decision + caller gate),
 * C-02 (server-side revalidation in exec/spawnDetached), H-05 (detached log
 * root), M-13 (timeout clamp).
 *
 * JVM limits, documented: a real Parcel round-trip (Proxy marshalling ->
 * Stub unmarshalling) cannot run here — Parcel.obtain() returns null under
 * unitTests.isReturnDefaultValues, and there is no Robolectric. The
 * dispatchTransaction tests below deliberately use Parcel.obtain() (null at runtime)
 * and only exercise the two paths that never read the parcel: the caller
 * gate rejection and the interface query. The full wire round-trip still
 * needs a device/instrumented test.
 *
 * The service tests call NexcodeUserService directly (no binder): that is
 * exactly the server-side validation layer C-02 adds. The harmless commands
 * used (/bin/echo) run on the test host; spawnDetached is only tested on its
 * rejection paths because a successful spawn needs /data/local/tmp, which
 * the JVM host does not have.
 */
class ShizukuServiceTest {

    // ---- L-24: frozen transaction codes -----------------------------------

    @Test fun `transaction codes are frozen and distinct`() {
        val codes = listOf(
            INexcodeService.Stub.TRANSACTION_destroy to 16777114,
            INexcodeService.Stub.TRANSACTION_exit to 1,
            INexcodeService.Stub.TRANSACTION_exec to 2,
            INexcodeService.Stub.TRANSACTION_spawnDetached to 3,
            INexcodeService.Stub.TRANSACTION_isProcessAlive to 4,
            INexcodeService.Stub.TRANSACTION_killProcess to 5,
            INexcodeService.Stub.TRANSACTION_cancelActive to 6,
            INexcodeService.Stub.TRANSACTION_activeCommandCount to 7,
            INexcodeService.Stub.TRANSACTION_getUid to 8,
            INexcodeService.Stub.TRANSACTION_rootList to 9,
            INexcodeService.Stub.TRANSACTION_rootRead to 10,
            INexcodeService.Stub.TRANSACTION_rootWrite to 11,
            INexcodeService.Stub.TRANSACTION_resumeCommands to 12,
            INexcodeService.Stub.TRANSACTION_killTrackedProcess to 13,
            INexcodeService.Stub.TRANSACTION_registerCommand to 14,
            INexcodeService.Stub.TRANSACTION_execRegistered to 15,
            INexcodeService.Stub.TRANSACTION_cancelCommand to 16,
        )
        for ((actual, expected) in codes) {
            assertEquals("transaction code changed", expected, actual)
        }
        // No two transactions share a code: a renumber would silently reroute calls.
        assertEquals(codes.size, codes.map { it.first }.distinct().size)
        assertEquals("com.x4r.nexcode.INexcodeService", INexcodeService.Stub.DESCRIPTOR)
    }

    // ---- L-24: caller gate in Stub.onTransact ------------------------------

    /** Minimal stub: every method is a no-op except exec, which records calls. */
    private class GateStub(private val allowed: Boolean? = null) : INexcodeService.Stub() {
        var rejectedCode: Int? = null
        var execCalled = false

        override fun isCallerAllowed(): Boolean = allowed ?: super.isCallerAllowed()
        override fun onCallerRejected(code: Int, callingUid: Int) {
            rejectedCode = code
        }

        override fun destroy() {}
        override fun exit() {}
        override fun exec(cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
            execCalled = true
            return ""
        }

        override fun spawnDetached(cmd: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int = -1
        override fun isProcessAlive(pid: Int): Boolean = false
        override fun killProcess(pid: Int): Boolean = false
        override fun cancelActive(): Int = 0
        override fun activeCommandCount(): Int = 0
        override fun getUid(): Int = 0
        override fun rootList(path: String, offset: Int): String = ""
        override fun rootRead(path: String): String = ""
        override fun rootWrite(path: String, expectedHash: String, text: String): String = ""
        override fun resumeCommands() {}
        override fun killTrackedProcess(pid: Int, logPath: String): Boolean = false
        override fun registerCommand(): String = ""
        override fun execRegistered(id: String, cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String = ""
        override fun cancelCommand(id: String) {}
    }

    @Test fun `rejected caller never reaches the implementation`() {
        val stub = GateStub(allowed = false)
        // Parcel.obtain() is null on the JVM; the gate returns before any
        // parcel is read, so this is safe here (see the class KDoc).
        val handled = stub.dispatchTransaction(INexcodeService.Stub.TRANSACTION_exec, Parcel.obtain(), null, 0)
        assertTrue("a refused transaction must still be consumed (return true)", handled)
        assertEquals(INexcodeService.Stub.TRANSACTION_exec, stub.rejectedCode)
        assertFalse("the exec implementation must not run for a refused caller", stub.execCalled)
    }

    @Test fun `stub rejects callers by default`() {
        val stub = GateStub()
        val handled = stub.dispatchTransaction(INexcodeService.Stub.TRANSACTION_exec, Parcel.obtain(), null, 0)
        assertTrue(handled)
        assertEquals(INexcodeService.Stub.TRANSACTION_exec, stub.rejectedCode)
        assertFalse(stub.execCalled)
    }

    @Test fun `interface query is allowed without a caller check`() {
        val stub = GateStub(allowed = false)
        val handled = stub.dispatchTransaction(IBinder.INTERFACE_TRANSACTION, Parcel.obtain(), null, 0)
        assertTrue(handled)
        // The descriptor query is public: no rejection is recorded for it.
        assertNull(stub.rejectedCode)
    }

    @Test fun `allowed caller is not rejected on the interface query`() {
        val stub = GateStub(allowed = true)
        // The allowed path reads the parcel for TRANSACTION_exec, which is
        // null on the JVM — so exercise the allowed path through the
        // interface query instead, which never reads arguments.
        val handled = stub.dispatchTransaction(IBinder.INTERFACE_TRANSACTION, Parcel.obtain(), null, 0)
        assertTrue(handled)
        assertNull(stub.rejectedCode)
        assertFalse(stub.execCalled)
    }

    // ---- L-24: refresh() state decision -----------------------------------

    @Test fun `permission without a bound service is NOT_BOUND, not GRANTED`() {
        assertEquals(
            ShizukuState.NOT_BOUND,
            NexcodeShizukuManager.decidePermissionState(permissionGranted = true, serviceBound = false),
        )
    }

    @Test fun `permission with a bound service is GRANTED`() {
        assertEquals(
            ShizukuState.GRANTED,
            NexcodeShizukuManager.decidePermissionState(permissionGranted = true, serviceBound = true),
        )
    }

    @Test fun `no permission is NO_PERMISSION regardless of the service`() {
        assertEquals(
            ShizukuState.NO_PERMISSION,
            NexcodeShizukuManager.decidePermissionState(permissionGranted = false, serviceBound = true),
        )
        assertEquals(
            ShizukuState.NO_PERMISSION,
            NexcodeShizukuManager.decidePermissionState(permissionGranted = false, serviceBound = false),
        )
    }

    @Test fun `NOT_BOUND has its own description`() {
        assertTrue(NexcodeShizukuManager.stateDescription(ShizukuState.NOT_BOUND).contains("Vincular"))
    }

    // ---- C-02: server-side validation --------------------------------------

    /** Service with the app-files dir and caller UIDs faked for the JVM. */
    private class TestableService(private val filesDir: File) : NexcodeUserService() {
        override fun expectedCallerUids(): Set<Int>? = setOf(0)
        override fun appFilesDir(): File? = filesDir
    }

    private fun serviceFixture(): Pair<TestableService, File> {
        val filesDir = Files.createTempDirectory("nexcode-service-files").toFile()
        return TestableService(filesDir) to filesDir
    }

    @Test fun `exec runs a harmless absolute command in the validated workspace cwd`() {
        val (service, filesDir) = serviceFixture()
        val result = service.exec(arrayOf("/bin/echo", "hello"), null, filesDir.canonicalPath, 4096, 5_000)
        assertTrue("expected exit=0, got: $result", result.startsWith("exit=0"))
        assertTrue(result.contains("hello"))
    }

    @Test fun `exec rejects a missing working directory`() {
        val (service, _) = serviceFixture()
        val result = service.exec(arrayOf("/bin/echo", "hello"), null, null, 4096, 5_000)
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
        assertTrue(result.contains("Working directory is required"))
    }

    @Test fun `exec rejects a relative working directory`() {
        val (service, _) = serviceFixture()
        val result = service.exec(arrayOf("/bin/echo", "hello"), null, "relative/workspace", 4096, 5_000)
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
        assertTrue(result.contains("absolute path"))
    }

    @Test fun `exec rejects a relative executable`() {
        val (service, _) = serviceFixture()
        val result = service.exec(arrayOf("echo", "hi"), null, null, 4096, 5_000)
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
    }

    @Test fun `exec rejects an empty command`() {
        val (service, _) = serviceFixture()
        val result = service.exec(emptyArray(), null, null, 4096, 5_000)
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
    }

    @Test fun `exec rejects a working directory outside the allowed dirs`() {
        val (service, _) = serviceFixture()
        val result = service.exec(arrayOf("/bin/echo", "hi"), null, "/etc", 4096, 5_000)
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
    }

    @Test fun `exec rejects an environment key outside the allowlist`() {
        val (service, _) = serviceFixture()
        val result = service.exec(
            arrayOf("/bin/echo", "hi"),
            arrayOf("LD_PRELOAD=/tmp/evil.so"),
            null, 4096, 5_000,
        )
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
    }

    @Test fun `exec accepts an allowed environment key`() {
        val (service, filesDir) = serviceFixture()
        val result = service.exec(
            arrayOf("/bin/echo", "hi"),
            arrayOf("TERM=dumb"),
            filesDir.canonicalPath, 4096, 5_000,
        )
        assertTrue("expected exit=0, got: $result", result.startsWith("exit=0"))
    }

    @Test fun `exec clamps an unbounded timeout instead of hanging`() {
        val (service, filesDir) = serviceFixture()
        // Int.MAX_VALUE must be clamped to MAX_TIMEOUT_MS (600_000); the
        // command itself finishes immediately, so this returns at once.
        val result = service.exec(arrayOf("/bin/echo", "hi"), null, filesDir.canonicalPath, 4096, Int.MAX_VALUE)
        assertTrue("expected exit=0, got: $result", result.startsWith("exit=0"))
        assertEquals(600_000, NexcodeUserService.MAX_TIMEOUT_MS)
    }

    @Test fun `exec rejects a command the policy blocks`() {
        val (service, filesDir) = serviceFixture()
        val result = service.exec(arrayOf("/system/bin/sh", "-c", "rm -rf /"), null, filesDir.canonicalPath, 4096, 5_000)
        assertTrue("expected exit=-1, got: $result", result.startsWith("exit=-1"))
    }

    @Test fun `exec identity probe is exempt from validation`() {
        val (service, _) = serviceFixture()
        // The probe is ["/system/bin/sh", "-c", "id -u"] and is intentionally
        // exempt from the ordinary command/cwd policy. The test may run on
        // either an Android host (where /system/bin/sh exists and the probe
        // succeeds) or a desktop JVM host (where launch fails). Both outcomes
        // prove the request passed validation; a policy-denial response does not.
        val result = service.exec(arrayOf("/system/bin/sh", "-c", "id -u"), null, null, 4096, 5_000)
        assertNotNull(result)
        assertFalse("identity probe must bypass command validation", result.contains("Blocked:"))
        assertFalse("identity probe must bypass the ordinary cwd requirement", result.contains("Working directory is required"))
        assertTrue(
            "probe should either run or reach the platform launcher: $result",
            result.startsWith("exit=0") || result.contains("failed to launch")
        )
    }

    // ---- H-05: detached log root -------------------------------------------

    @Test fun `spawnDetached rejects a missing working directory`() {
        val (service, _) = serviceFixture()
        val pid = service.spawnDetached(arrayOf("/bin/echo", "hi"), null, null, "job.log")
        assertEquals(-1, pid)
    }

    @Test fun `spawnDetached rejects a log path outside the service log root`() {
        val (service, filesDir) = serviceFixture()
        val pid = service.spawnDetached(arrayOf("/bin/echo", "hi"), null, filesDir.canonicalPath, "/tmp/evil.log")
        assertEquals(-1, pid)
    }

    @Test fun `spawnDetached rejects a log path with dot-dot traversal`() {
        val (service, filesDir) = serviceFixture()
        val pid = service.spawnDetached(arrayOf("/bin/echo", "hi"), null, filesDir.canonicalPath, "../escape.log")
        assertEquals(-1, pid)
    }

    @Test fun `spawnDetached rejects a log path with a NUL byte`() {
        val (service, filesDir) = serviceFixture()
        val pid = service.spawnDetached(arrayOf("/bin/echo", "hi"), null, filesDir.canonicalPath, "a\u0000b.log")
        assertEquals(-1, pid)
    }
}
