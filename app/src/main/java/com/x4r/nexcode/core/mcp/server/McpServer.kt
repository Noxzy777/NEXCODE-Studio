// NEXCODE Studio 1.0.0 — embedded MCP server: lifecycle.
//
// Loopback-only, opt-in, foreground-only. The server lives while the app
// is in the foreground; it dies with the app in 1.0.0 (no foreground
// service, no background persistence — architecture §6.6). Starting the
// server generates a fresh 256-bit bearer token in the vault; stopping it
// closes the socket immediately AND revokes that token.
//
// Binding is explicit: ServerSocket(InetAddress 127.0.0.1, port). A port
// collision is a clear error — never a silent fallback to 0.0.0.0.
// External reach is ONLY via `adb reverse` operated by the user
// (docs/mcp-codex-setup-1.0.0.md); the app never opens a tunnel.

package com.x4r.nexcode.core.mcp.server

import com.x4r.nexcode.core.mcp.McpAuditLog
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/** Lifecycle state of the embedded MCP server. */
enum class McpServerState { STOPPED, RUNNING, ERROR }

/**
 * Owns the loopback socket, the auth token and the endpoint.
 *
 * @param workspaceRoot the open workspace the READ tools may see; null
 *   means the server cannot start (no workspace open).
 * @param auditLog shared audit log (also visible on the MCP screen).
 */
class McpServer(
    private val workspaceRoot: File?,
    private val auth: McpServerAuth,
    private val auditLog: McpAuditLog = McpAuditLog(),
) {

    @Volatile
    var state: McpServerState = McpServerState.STOPPED
        private set

    @Volatile
    var port: Int = McpServerPolicy.DEFAULT_PORT
        private set

    @Volatile
    var lastError: String? = null
        private set

    /** The active bearer token (in memory). Shown ONCE in the UI; never logged. */
    val currentToken: String? get() = auth.currentToken

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var endpoint: McpHttpEndpoint? = null

    fun auditSnapshot(): List<com.x4r.nexcode.core.mcp.McpAuditEntry> = auditLog.snapshot()

    /**
     * Starts the server on 127.0.0.1:[requestedPort] and generates a fresh
     * token. Throws IllegalStateException when there is no workspace, the
     * server is already running, or the port is taken.
     */
    @Synchronized
    fun start(requestedPort: Int = McpServerPolicy.DEFAULT_PORT) {
        check(state != McpServerState.RUNNING) { "MCP server is already running." }
        val root = workspaceRoot
            ?: throw IllegalStateException("No workspace is open. Open a workspace before starting the MCP server.")
        require(requestedPort in 0..65535) { "Invalid port: $requestedPort" }
        val socket = try {
            ServerSocket(requestedPort, 8, InetAddress.getByName("127.0.0.1"))
        } catch (e: IOException) {
            lastError = "Could not listen on 127.0.0.1:$requestedPort: ${e.message}"
            state = McpServerState.ERROR
            throw IllegalStateException(lastError, e)
        }
        // The bind above is loopback-only by construction. Verify it: a
        // socket bound anywhere else is closed immediately, never served.
        val bound = socket.inetAddress
        if (!bound.isLoopbackAddress) {
            runCatching { socket.close() }
            lastError = "Refused to serve on a non-loopback address: ${bound.hostAddress}"
            state = McpServerState.ERROR
            throw IllegalStateException(lastError)
        }
        val token = auth.generateToken()
        val handlers = McpToolHandlers(FileMcpWorkspace(root))
        val ep = McpHttpEndpoint(auth, handlers, auditLog)
        endpoint = ep
        serverSocket = socket
        port = socket.localPort
        lastError = null
        state = McpServerState.RUNNING
        acceptThread = Thread({
            while (!socket.isClosed) {
                val client: Socket = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                // One short-lived thread per connection: MCP clients send
                // one POST per message and close; no thread pool is kept.
                Thread({ ep.handle(client) }, "mcp-server-conn").apply { isDaemon = true }.start()
            }
        }, "mcp-server-accept").apply {
            isDaemon = true
            start()
        }
        // Token is returned to the caller for one-time display; it is also
        // reachable via currentToken while running. Never log it.
        check(token.isNotBlank())
    }

    /** Stops the server: closes the socket immediately and revokes the token. */
    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
        endpoint?.endSession()
        endpoint = null
        auth.revoke()
        state = McpServerState.STOPPED
        lastError = null
    }

    /** "Reset permissions": stop + revoke + clear the audit log. */
    @Synchronized
    fun resetAll() {
        stop()
        auditLog.clear()
    }

    /** Loopback URL clients on this device use (external clients need adb reverse). */
    fun localUrl(): String = "http://127.0.0.1:$port${McpServerPolicy.ENDPOINT_PATH}"
}
