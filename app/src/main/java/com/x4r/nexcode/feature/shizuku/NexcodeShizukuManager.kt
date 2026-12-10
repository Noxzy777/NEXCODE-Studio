package com.x4r.nexcode.feature.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.x4r.nexcode.INexcodeService
import com.x4r.nexcode.core.tools.SecretRedactor
import com.x4r.nexcode.core.tools.ShellPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import java.io.File

/**
 * Shizuku integration for NEXCODE (Fase F, foundation).
 *
 * Design (adapted from AndroidHarness `data/env/ShizukuManager.kt` — the
 * harness manager is 751 lines and couples deployment, wireless ADB and
 * compat layers; this is a trimmed manager covering exactly what NEXCODE
 * needs now: state detection, permission request, user-service bind,
 * privileged exec gated by [ShellPolicy], and revocation handling):
 *
 * - No privileged command runs without an explicit user action in the UI
 *   (the terminal offers "Executar via Shizuku" per command, never by default).
 * - Commands require an explicit workspace root and an in-root working directory;
 *   ShellPolicy performs best-effort preflight checks, not privileged sandboxing.
 *   Output is passed through SecretRedactor.
 * - Revocation (binder death, permission revoked, service disconnect) moves
 *   the state to REVOKED and drops the service reference; nothing retries
 *   silently.
 *
 * Privileged execution is safe ONLY because the server side enforces it too
 * (C-02, 0.9.9): NexcodeUserService rejects binder callers that are not the
 * app itself and re-validates argv/env/cwd plus ShellPolicy on every exec.
 * The client-side checks in [runPrivileged] are preflight, not the boundary.
 * [runPrivileged] is currently dead code (no UI caller in this build); keep
 * it that way until a caller exists that has been reviewed against C-01/C-02.
 * The dead grant mechanism (grantKey/isGranted) was removed in 0.9.9 (H-08).
 *
 * The server side is [NexcodeUserService] (adapted from the harness
 * HarnessUserService) + [INexcodeService] (hand-written Binder — AGP 9.5.0
 * no longer generates AIDL stubs, so the wire protocol is implemented
 * directly in `INexcodeService.kt`). Shizuku API 13.1.5
 * (Apache-2.0) is the dependency.
 */
enum class ShizukuState {
    UNKNOWN, NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, GRANTED, REVOKED, BIND_FAILED,
    /** Permission granted, but the user service is not bound yet (L-24). */
    NOT_BOUND
}

data class PrivilegedResult(val exitCode: Int, val timedOut: Boolean, val output: String)

class NexcodeShizukuManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(ShizukuState.UNKNOWN)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    private var service: INexcodeService? = null
    private var bound = false

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        service = null
        bound = false
        _state.value = ShizukuState.REVOKED
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) refresh() else _state.value = ShizukuState.NO_PERMISSION
    }

    init {
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
    }

    fun isShizukuAppInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /** Re-detects the current state. Call after install / permission grant / revocation. */
    fun refresh() {
        if (!isShizukuAppInstalled()) {
            _state.value = ShizukuState.NOT_INSTALLED
            return
        }
        if (!Shizuku.pingBinder()) {
            _state.value = ShizukuState.NOT_RUNNING
            return
        }
        // L-24: permission alone is NOT "ready" — GRANTED requires a bound
        // service. Permission granted without a service is NOT_BOUND.
        _state.value = decidePermissionState(
            permissionGranted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED,
            serviceBound = service != null,
        )
    }

    fun requestPermission(requestCode: Int = REQUEST_CODE) {
        if (Shizuku.pingBinder()) Shizuku.requestPermission(requestCode)
    }

    fun bindUserService() {
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            _state.value = ShizukuState.NO_PERMISSION
            return
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context, NexcodeUserService::class.java))
            .daemon(false)
            .debuggable(false)
            .processNameSuffix("shizuku")
            .version(1)
        Shizuku.bindUserService(args, boundConnection)
    }

    fun unbindUserService() {
        runCatching { Shizuku.unbindUserService(userServiceArgs(), boundConnection, true) }
        service = null
        bound = false
    }

    private fun userServiceArgs() = Shizuku.UserServiceArgs(ComponentName(context, NexcodeUserService::class.java))
        .daemon(false)
        .debuggable(false)
        .processNameSuffix("shizuku")
        .version(1)

    // One ServiceConnection instance is used for both bind and unbind.
    private val boundConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.let { INexcodeService.Stub.asInterface(it) }
            bound = service != null
            _state.value = if (bound) ShizukuState.GRANTED else ShizukuState.BIND_FAILED
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            _state.value = ShizukuState.REVOKED
        }

        override fun onNullBinding(name: ComponentName?) {
            service = null
            bound = false
            _state.value = ShizukuState.BIND_FAILED
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            bound = false
            _state.value = ShizukuState.REVOKED
        }
    }

    fun isServiceReady(): Boolean = bound && service != null

    /**
     * UID the privileged service runs as. Null when not bound.
     *
     * Privilege contract (M-04): this is the capability probe the UI uses to
     * reflect what the service can do. 0 means the service runs as ROOT
     * (Shizuku started via Sui/root): root file operations (rootList/rootRead/
     * rootWrite) are available. 2000 means SHELL only (Shizuku started over
     * ADB): exec/spawnDetached work, but every root* call fails with "Root is
     * required" and the UI must show root file browsing as unavailable. There
     * is no in-between and no way for the app to escalate from 2000 to 0.
     */
    suspend fun privilegedUid(): Int? = withContext(Dispatchers.IO) {
        runCatching { service?.getUid() }.getOrNull()
    }

    /**
     * Runs [cmd] as the Shizuku server uid. A workspace root and contained working
     * directory are mandatory; ShellPolicy is a best-effort preflight guard only,
     * not a substitute for Shizuku permission or OS-level authorization. Output is redacted.
     *
     * Safety (H-08/C-02): this path is only safe because the server side
     * (NexcodeUserService) verifies the binder caller and re-validates
     * argv/env/cwd plus ShellPolicy on every exec. Do NOT call this from any
     * flow that bypasses the server (there is none in this build), and do NOT
     * treat the client-side checks here as the boundary. Currently dead code
     * (no UI caller): keep it that way until a reviewed caller exists.
     */
    suspend fun runPrivileged(
        cmd: Array<String>,
        env: Array<String>? = null,
        dir: String? = null,
        workspaceRoot: File? = null,
        maxBytes: Int = 64 * 1024,
        timeoutMs: Int = 30_000
    ): PrivilegedResult = withContext(Dispatchers.IO) {
        val svc = service ?: return@withContext PrivilegedResult(-1, false, "Shizuku: serviço não vinculado.")
        if (cmd.isEmpty() || cmd.any { it.isBlank() } || !File(cmd.first()).isAbsolute) {
            return@withContext PrivilegedResult(-1, false, "Shizuku: use um executável absoluto e argumentos não vazios.")
        }
        val safeEnvironmentKeys = setOf("LANG", "LC_ALL", "LC_CTYPE", "TERM", "COLORTERM")
        if (env?.any { entry ->
                val separator = entry.indexOf('=')
                if (separator <= 0) true else {
                    val key = entry.substring(0, separator)
                    val value = entry.substring(separator + 1)
                    !key.matches(Regex("^[A-Za-z_][A-Za-z0-9_]*$")) || key !in safeEnvironmentKeys || '\u0000' in value
                }
            } == true
        ) {
            return@withContext PrivilegedResult(-1, false, "Shizuku: variável de ambiente não permitida.")
        }
        val root = workspaceRoot
            ?: return@withContext PrivilegedResult(-1, false, "Shizuku: workspace root é obrigatório para validar a execução.")
        val workingDirectory = runCatching { (dir?.let(::File) ?: root).canonicalFile }.getOrElse {
            return@withContext PrivilegedResult(-1, false, "Shizuku: diretório de trabalho inválido.")
        }
        val joined = cmd.joinToString(" ")
        // 0.9.9 (coordenador, segunda auditoria R-4): same H-07 denylist as
        // the server side — a future caller must not reach infra dirs here.
        val denied = ShellPolicy.denyReason(
            joined, root,
            cwd = workingDirectory,
            deniedRoots = ShellPolicy.infraDeniedRoots(root),
        )
        if (denied != null) return@withContext PrivilegedResult(-1, false, denied)
        val raw = runCatching { svc.exec(cmd, env, workingDirectory.path, maxBytes, timeoutMs) }.getOrElse {
            return@withContext PrivilegedResult(-1, false, "Shizuku: falha ao executar (${it.message}).")
        } ?: return@withContext PrivilegedResult(-1, false, "Shizuku: sem resposta do serviço.")
        val parsed = parseResult(raw)
        parsed.copy(output = SecretRedactor.redact(parsed.output))
    }

    /** Stops the service's active commands (e.g. on explicit user cancel). */
    suspend fun stopActiveCommands(): Int = withContext(Dispatchers.IO) {
        runCatching { service?.cancelActive() ?: 0 }.getOrDefault(0)
    }

    private fun parseResult(raw: String): PrivilegedResult {
        val lines = raw.lines()
        val exit = lines.firstOrNull { it.startsWith("exit=") }?.removePrefix("exit=")?.toIntOrNull() ?: -1
        val timedOut = lines.firstOrNull { it.startsWith("timeout=") }?.removePrefix("timeout=") == "1"
        val output = lines.drop(2).joinToString("\n")
        return PrivilegedResult(exit, timedOut, output)
    }

    fun close() {
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        unbindUserService()
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val REQUEST_CODE = 1001

        /**
         * Pure state decision for refresh(), extracted so the L-24 fix is unit
         * testable without the Shizuku binder: GRANTED means permission AND a
         * bound service; permission without a service is NOT_BOUND.
         */
        internal fun decidePermissionState(permissionGranted: Boolean, serviceBound: Boolean): ShizukuState = when {
            !permissionGranted -> ShizukuState.NO_PERMISSION
            serviceBound -> ShizukuState.GRANTED
            else -> ShizukuState.NOT_BOUND
        }

        fun stateDescription(state: ShizukuState): String = when (state) {
            ShizukuState.UNKNOWN -> "Estado do Shizuku desconhecido."
            ShizukuState.NOT_INSTALLED -> "App Shizuku não instalado. Instale o Shizuku para usar o shell privilegiado (UID 2000)."
            ShizukuState.NOT_RUNNING -> "Shizuku instalado, mas não está em execução. Abra o app Shizuku e inicie-o (via ADB ou sem fio)."
            ShizukuState.NO_PERMISSION -> "Shizuku em execução, mas o NEXCODE não tem permissão. Toque em \"Permitir\" no Shizuku."
            ShizukuState.GRANTED -> "Shizuku pronto (permissão concedida e serviço vinculado)."
            ShizukuState.NOT_BOUND -> "Shizuku: permissão concedida, mas o serviço não está vinculado. Toque em \"Vincular serviço\"."
            ShizukuState.REVOKED -> "Permissão do Shizuku revogada ou serviço desconectado. Vincule novamente."
            ShizukuState.BIND_FAILED -> "Não foi possível vincular o serviço do NEXCODE no Shizuku."
        }
    }
}
