// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — app/src/main/aidl/.../IHarnessService.aidl
// Adaptations: interface renamed IHarnessService -> INexcodeService; the AIDL
// file itself was removed because AGP 9.5.0 no longer generates AIDL stubs
// (task :app:compileDebugAidl does not exist). This file hand-writes the
// exact same Binder wire protocol the AIDL described: same descriptor
// ("com.x4r.nexcode.INexcodeService"), same transaction codes (destroy =
// 16777114, exit = 1, exec = 2, ... cancelCommand = 16), same parcel layout
// (enforceInterface, writeNoException, String arrays via writeStringArray).
// The Shizuku server instantiates NexcodeUserService reflectively and talks
// to it through these transactions; the app side reaches it via
// INexcodeService.Stub.asInterface(binder).

package com.x4r.nexcode

import android.os.Binder
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel

/**
 * Runs inside the Shizuku server process with ADB-shell (or root) privileges.
 * See [feature.shizuku.NexcodeUserService] for the implementation.
 *
 * Caller verification (C-02, 0.9.9; QA-01 fail-closed): every transaction except the interface
 * query goes through [Stub.isCallerAllowed]. The default denies; every
 * service must authorize its callers explicitly ([feature.shizuku.NexcodeUserService] overrides it to
 * compare [android.os.Binder.getCallingUid] against the app's own UID (and
 * the service process's own UID, which is how the Shizuku server itself
 * calls destroy()). A rejected caller gets a SecurityException on its side
 * and the refusal is logged server-side. Transaction codes are FROZEN: never
 * remove a transaction and never renumber one — the wire protocol must stay
 * compatible with clients built against this interface.
 */
interface INexcodeService : IInterface {

    // Reserved method + transaction id: the Shizuku server calls this when it
    // wants to stop running this user service.
    fun destroy()

    // Tells the in-server service to exit its process (it will be restarted
    // on the next bind).
    fun exit()

    /**
     * Executes a command as the Shizuku server process uid (shell 2000, or
     * root when started via Sui/root).
     *
     * @param cmd argv, e.g. ["sh", "-c", "ls -l /sdcard"]
     * @param env "KEY=VALUE" entries, may be null
     * @param dir absolute working directory inside the workspace or an approved
     *            scratch root; null is reserved for the built-in identity probe
     * @param maxBytes cap on the combined stdout+stderr returned (bounded well
     *                 below the binder transaction limit)
     * @param timeoutMs hard kill timeout in milliseconds
     * @return "exit=N\ntimeout=0|1\n<combined output>" (N=-1 when launch failed)
     */
    fun exec(cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String

    /**
     * Starts a command as a detached child of the Shizuku server process,
     * output appended to logPath. A non-null absolute working directory inside
     * the workspace or an approved scratch root is required. Because it lives
     * in the server process it survives the app being killed. Returns the pid,
     * or -1 on failure.
     */
    fun spawnDetached(cmd: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int

    /** kill(pid, 0)-style liveness probe. */
    fun isProcessAlive(pid: Int): Boolean

    /** SIGKILL a process by pid. */
    fun killProcess(pid: Int): Boolean

    /** Interrupt only commands started by this service. */
    fun cancelActive(): Int
    fun activeCommandCount(): Int
    fun getUid(): Int
    fun rootList(path: String, offset: Int): String
    fun rootRead(path: String): String
    fun rootWrite(path: String, expectedHash: String, text: String): String
    fun resumeCommands()

    /** Stop a recovered job only after verifying it still owns its unique log. */
    fun killTrackedProcess(pid: Int, logPath: String): Boolean

    /** Reserve before dispatch so cancellation can also prevent a queued command from starting. */
    fun registerCommand(): String
    fun execRegistered(id: String, cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String

    /** Cancels only this reservation/command; other chats and detached jobs keep running. */
    fun cancelCommand(id: String)

    abstract class Stub : Binder(), INexcodeService {
        companion object {
            const val DESCRIPTOR = "com.x4r.nexcode.INexcodeService"

            const val TRANSACTION_destroy = 16777114
            const val TRANSACTION_exit = 1
            const val TRANSACTION_exec = 2
            const val TRANSACTION_spawnDetached = 3
            const val TRANSACTION_isProcessAlive = 4
            const val TRANSACTION_killProcess = 5
            const val TRANSACTION_cancelActive = 6
            const val TRANSACTION_activeCommandCount = 7
            const val TRANSACTION_getUid = 8
            const val TRANSACTION_rootList = 9
            const val TRANSACTION_rootRead = 10
            const val TRANSACTION_rootWrite = 11
            const val TRANSACTION_resumeCommands = 12
            const val TRANSACTION_killTrackedProcess = 13
            const val TRANSACTION_registerCommand = 14
            const val TRANSACTION_execRegistered = 15
            const val TRANSACTION_cancelCommand = 16

            fun asInterface(obj: IBinder?): INexcodeService? {
                if (obj == null) return null
                val iin = obj.queryLocalInterface(DESCRIPTOR)
                if (iin != null && iin is INexcodeService) return iin
                return Proxy(obj)
            }
        }

        override fun asBinder(): IBinder = this

        override fun getInterfaceDescriptor(): String = DESCRIPTOR

        /**
         * Caller gate (C-02). Fail closed by default: every concrete service
         * must explicitly authorize its Binder callers. The production
         * [feature.shizuku.NexcodeUserService] overrides this with the UID
         * comparison. Keeping the gate here ensures every transaction passes
         * through one choke point.
         */
        protected open fun isCallerAllowed(): Boolean = false

        /** Called for every refused transaction so the service can log it. */
        protected open fun onCallerRejected(code: Int, callingUid: Int) {}

        /**
         * Binder entry point. Its signature must match [Binder.onTransact]
         * exactly (non-null `data`): the framework never sends a null data
         * parcel. The gate + dispatch live in [dispatchTransaction], which
         * takes a nullable parcel so the C-02 gate stays unit-testable on the
         * JVM, where `Parcel.obtain()` returns null.
         */
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
            dispatchTransaction(code, data, reply, flags)

        internal fun dispatchTransaction(code: Int, data: Parcel?, reply: Parcel?, flags: Int): Boolean {
            // The interface query only reveals the public descriptor string;
            // every real transaction is caller-checked first, before any
            // argument is read from the parcel.
            if (code != INTERFACE_TRANSACTION && !isCallerAllowed()) {
                val callingUid = Binder.getCallingUid()
                onCallerRejected(code, callingUid)
                reply?.writeException(
                    SecurityException("INexcodeService: caller uid $callingUid is not authorized for transaction $code"),
                )
                return true
            }
            // The interface query needs no parcel: answer it before the
            // null-data check so a bare descriptor probe always works.
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESCRIPTOR)
                return true
            }
            // The framework never sends a null data parcel; fail closed
            // instead of crashing on it. (data is nullable here so the C-02
            // gate above stays unit-testable on the JVM, where Parcel.obtain()
            // returns null — see [dispatchTransaction].)
            if (data == null) return false
            when (code) {
                TRANSACTION_destroy -> {
                    data.enforceInterface(DESCRIPTOR)
                    destroy()
                    reply?.writeNoException()
                    return true
                }
                TRANSACTION_exit -> {
                    data.enforceInterface(DESCRIPTOR)
                    exit()
                    reply?.writeNoException()
                    return true
                }
                TRANSACTION_exec -> {
                    data.enforceInterface(DESCRIPTOR)
                    val cmd = data.createStringArray() ?: emptyArray()
                    val env = data.createStringArray()
                    val dir = data.readString()
                    val maxBytes = data.readInt()
                    val timeoutMs = data.readInt()
                    val result = exec(cmd, env, dir, maxBytes, timeoutMs)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_spawnDetached -> {
                    data.enforceInterface(DESCRIPTOR)
                    val cmd = data.createStringArray() ?: emptyArray()
                    val env = data.createStringArray()
                    val dir = data.readString()
                    val logPath = data.readString() ?: ""
                    val result = spawnDetached(cmd, env, dir, logPath)
                    reply?.writeNoException()
                    reply?.writeInt(result)
                    return true
                }
                TRANSACTION_isProcessAlive -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = isProcessAlive(data.readInt())
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_killProcess -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = killProcess(data.readInt())
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_cancelActive -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = cancelActive()
                    reply?.writeNoException()
                    reply?.writeInt(result)
                    return true
                }
                TRANSACTION_activeCommandCount -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = activeCommandCount()
                    reply?.writeNoException()
                    reply?.writeInt(result)
                    return true
                }
                TRANSACTION_getUid -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = getUid()
                    reply?.writeNoException()
                    reply?.writeInt(result)
                    return true
                }
                TRANSACTION_rootList -> {
                    data.enforceInterface(DESCRIPTOR)
                    val path = data.readString() ?: ""
                    val offset = data.readInt()
                    val result = rootList(path, offset)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_rootRead -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = rootRead(data.readString() ?: "")
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_rootWrite -> {
                    data.enforceInterface(DESCRIPTOR)
                    val path = data.readString() ?: ""
                    val expectedHash = data.readString() ?: ""
                    val text = data.readString() ?: ""
                    val result = rootWrite(path, expectedHash, text)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_resumeCommands -> {
                    data.enforceInterface(DESCRIPTOR)
                    resumeCommands()
                    reply?.writeNoException()
                    return true
                }
                TRANSACTION_killTrackedProcess -> {
                    data.enforceInterface(DESCRIPTOR)
                    val pid = data.readInt()
                    val logPath = data.readString() ?: ""
                    val result = killTrackedProcess(pid, logPath)
                    reply?.writeNoException()
                    reply?.writeInt(if (result) 1 else 0)
                    return true
                }
                TRANSACTION_registerCommand -> {
                    data.enforceInterface(DESCRIPTOR)
                    val result = registerCommand()
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_execRegistered -> {
                    data.enforceInterface(DESCRIPTOR)
                    val id = data.readString() ?: ""
                    val cmd = data.createStringArray() ?: emptyArray()
                    val env = data.createStringArray()
                    val dir = data.readString()
                    val maxBytes = data.readInt()
                    val timeoutMs = data.readInt()
                    val result = execRegistered(id, cmd, env, dir, maxBytes, timeoutMs)
                    reply?.writeNoException()
                    reply?.writeString(result)
                    return true
                }
                TRANSACTION_cancelCommand -> {
                    data.enforceInterface(DESCRIPTOR)
                    cancelCommand(data.readString() ?: "")
                    reply?.writeNoException()
                    return true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    private class Proxy(private val remote: IBinder) : INexcodeService {
        override fun asBinder(): IBinder = remote

        override fun destroy() = transactVoid(Stub.TRANSACTION_destroy) {}

        override fun exit() = transactVoid(Stub.TRANSACTION_exit) {}

        override fun exec(cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(Stub.DESCRIPTOR)
                data.writeStringArray(cmd)
                data.writeStringArray(env)
                data.writeString(dir)
                data.writeInt(maxBytes)
                data.writeInt(timeoutMs)
                remote.transact(Stub.TRANSACTION_exec, data, reply, 0)
                reply.readException()
                return reply.readString() ?: ""
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

        override fun spawnDetached(cmd: Array<String>, env: Array<String>?, dir: String?, logPath: String): Int {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(Stub.DESCRIPTOR)
                data.writeStringArray(cmd)
                data.writeStringArray(env)
                data.writeString(dir)
                data.writeString(logPath)
                remote.transact(Stub.TRANSACTION_spawnDetached, data, reply, 0)
                reply.readException()
                return reply.readInt()
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

        override fun isProcessAlive(pid: Int): Boolean = transactInt(Stub.TRANSACTION_isProcessAlive) { it.writeInt(pid) } != 0

        override fun killProcess(pid: Int): Boolean = transactInt(Stub.TRANSACTION_killProcess) { it.writeInt(pid) } != 0

        override fun cancelActive(): Int = transactInt(Stub.TRANSACTION_cancelActive) {}

        override fun activeCommandCount(): Int = transactInt(Stub.TRANSACTION_activeCommandCount) {}

        override fun getUid(): Int = transactInt(Stub.TRANSACTION_getUid) {}

        override fun rootList(path: String, offset: Int): String =
            transactString(Stub.TRANSACTION_rootList) { it.writeString(path); it.writeInt(offset) }

        override fun rootRead(path: String): String =
            transactString(Stub.TRANSACTION_rootRead) { it.writeString(path) }

        override fun rootWrite(path: String, expectedHash: String, text: String): String =
            transactString(Stub.TRANSACTION_rootWrite) { it.writeString(path); it.writeString(expectedHash); it.writeString(text) }

        override fun resumeCommands() = transactVoid(Stub.TRANSACTION_resumeCommands) {}

        override fun killTrackedProcess(pid: Int, logPath: String): Boolean =
            transactInt(Stub.TRANSACTION_killTrackedProcess) { it.writeInt(pid); it.writeString(logPath) } != 0

        override fun registerCommand(): String = transactString(Stub.TRANSACTION_registerCommand) {}

        override fun execRegistered(id: String, cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String =
            transactString(Stub.TRANSACTION_execRegistered) {
                it.writeString(id)
                it.writeStringArray(cmd)
                it.writeStringArray(env)
                it.writeString(dir)
                it.writeInt(maxBytes)
                it.writeInt(timeoutMs)
            }

        override fun cancelCommand(id: String) = transactVoid(Stub.TRANSACTION_cancelCommand) { it.writeString(id) }

        private inline fun transactVoid(code: Int, writeArgs: (Parcel) -> Unit) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(Stub.DESCRIPTOR)
                writeArgs(data)
                remote.transact(code, data, reply, 0)
                reply.readException()
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

        private inline fun transactInt(code: Int, writeArgs: (Parcel) -> Unit): Int {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(Stub.DESCRIPTOR)
                writeArgs(data)
                remote.transact(code, data, reply, 0)
                reply.readException()
                return reply.readInt()
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

        private inline fun transactString(code: Int, writeArgs: (Parcel) -> Unit): String {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(Stub.DESCRIPTOR)
                writeArgs(data)
                remote.transact(code, data, reply, 0)
                reply.readException()
                return reply.readString() ?: ""
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }
}
