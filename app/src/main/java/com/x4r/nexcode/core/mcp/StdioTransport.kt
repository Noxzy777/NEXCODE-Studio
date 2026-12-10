// NEXCODE Studio 1.0.0 — MCP stdio transport (NDJSON over process pipes).
//
// Status in 1.0.0: PARTIAL (docs/mcp-architecture-1.0.0.md §2.1 C2, §2.3).
// The framing below is real and tested (NDJSON read/write, timeouts, output
// caps, child supervision). What is NOT wired in this release is a way to
// LAUNCH a third-party MCP server process on the phone:
//
//  - There is no `node`, `npx`, `python` or `uvx` on Android, so the usual
//    `npx <server>` / `uvx <server>` commands do not exist here.
//  - Since targetSdk 29, W^X blocks execve() of files the app wrote itself;
//    only binaries in nativeLibraryDir or inside the proot prefix are
//    executable. Downloading a binary and executing it would also violate
//    the executable-code policy.
//  - The only real path is a server installed INSIDE the Pocket Linux (proot)
//    prefix, launched through the existing proot runtime — that wiring is
//    Phase 2D work, not this MVP.
//
// So: [StdioTransport] works over any already-running [Process] (and over
// plain streams, which is how the unit tests drive its NDJSON framing),
// and [StdioServerLauncher] refuses to spawn an arbitrary command on the
// device, with the reason — never a fake "success". McpClient refuses stdio
// server configs in the MVP for exactly this reason.

package com.x4r.nexcode.core.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * NDJSON stdio transport over a pair of streams (or a child [Process]).
 * One JSON-RPC message per line on stdin/stdout; stderr is the child's logs
 * (drained and discarded, never parsed as protocol). Responses are matched
 * to requests by id on a single reader thread.
 *
 * The stream constructor is the primary one: the process constructor is a
 * thin wrapper that also owns the child's lifecycle (EOF on stdin is the
 * stdio shutdown signal; a lingering child is terminated).
 *
 * @param input the child's stdout (one JSON-RPC message per line).
 * @param output the child's stdin.
 * @param errorStream the child's stderr, drained so it can never block.
 * @param onClose invoked on [close] (e.g. destroy the child process).
 * @param responseTimeoutMs cap for one request/response round-trip.
 */
class StdioTransport(
    private val input: InputStream,
    output: OutputStream,
    errorStream: InputStream? = null,
    private val onClose: (() -> Unit)? = null,
    private val responseTimeoutMs: Long = McpLimits.READ_TIMEOUT_MS.toLong(),
) : McpTransport {

    /** Convenience constructor over an owned child process. */
    constructor(
        process: Process,
        responseTimeoutMs: Long = McpLimits.READ_TIMEOUT_MS.toLong(),
    ) : this(
        input = process.inputStream,
        output = process.outputStream,
        errorStream = process.errorStream,
        onClose = {
            if (process.isAlive) {
                runCatching { process.destroy() }
                runCatching {
                    if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
                }
            }
        },
        responseTimeoutMs = responseTimeoutMs,
    )

    private val writer: BufferedWriter =
        BufferedWriter(OutputStreamWriter(output, StandardCharsets.UTF_8))
    private val reader: BufferedReader =
        BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
    private val incoming = LinkedBlockingQueue<JSONObject>()
    private val readerThread: Thread
    private var nextId = 1L

    @Volatile
    private var closed = false

    init {
        // Drain stderr so a chatty child can never block on a full pipe.
        if (errorStream != null) {
            Thread({ errorStream.bufferedReader(StandardCharsets.UTF_8).forEachLine { /* logs only */ } }, "mcp-stdio-stderr").apply {
                isDaemon = true
                start()
            }
        }
        readerThread = Thread({
            try {
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val text = line!!.trim()
                    if (text.isEmpty()) continue
                    if (text.length > McpLimits.MAX_RESPONSE_CHARS) continue // oversized line: drop, never OOM
                    val parsed = McpProtocol.parseMessage(text) ?: continue
                    incoming.offer(parsed)
                }
            } catch (_: Exception) {
                // Reader dies with the process; pending requests time out.
            } finally {
                closed = true
            }
        }, "mcp-stdio-reader").apply {
            isDaemon = true
            start()
        }
    }

    override suspend fun request(method: String, params: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            check(!closed) { "MCP stdio transport is closed." }
            val id = nextId++
            val body = McpProtocol.request(id, method, params).toString()
            if (body.toByteArray(StandardCharsets.UTF_8).size > McpLimits.MAX_REQUEST_BYTES) {
                throw McpTransportException("MCP request exceeds the ${McpLimits.MAX_REQUEST_BYTES}-byte cap.")
            }
            synchronized(writer) {
                writer.write(body)
                writer.newLine()
                writer.flush()
            }
            val response = run {
                var found: JSONObject? = null
                // Blocking poll with its own timeout (no withTimeout here:
                // cancelling the coroutine would not interrupt the poll and
                // would misreport a timeout as a cancellation).
                val deadline = System.currentTimeMillis() + responseTimeoutMs
                while (found == null) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) {
                        throw McpTransportException("MCP stdio server did not answer within ${responseTimeoutMs}ms.")
                    }
                    val candidate = incoming.poll(remaining, TimeUnit.MILLISECONDS)
                        ?: throw McpTransportException("MCP stdio server did not answer within ${responseTimeoutMs}ms.")
                    // Skip notifications / responses for other ids (should not
                    // happen on a 1:1 session, but never misattribute one).
                    val candidateId = candidate.opt("id")
                    if (candidateId is Number && candidateId.toLong() == id) found = candidate
                }
                found
            }
            McpProtocol.unwrapResponse(response, id)
        }

    override suspend fun notify(method: String, params: JSONObject?) {
        withContext(Dispatchers.IO) {
            val body = McpProtocol.notification(method, params).toString()
            synchronized(writer) {
                writer.write(body)
                writer.newLine()
                writer.flush()
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { writer.close() }
        // Unblock the reader thread FIRST. Its blocked readLine() holds the
        // BufferedReader/InputStreamReader lock, so calling reader.close()
        // from here deadlocks: close() waits for a lock that readLine only
        // releases when the stream ends. Two unblock paths, both needed:
        //  - interrupt(): a thread parked in PipedInputStream.read's timed
        //    wait() throws InterruptedIOException at once. (Closing the
        //    read side of a pipe does NOT do this: PipedInputStream.read()
        //    checks closedByReader only on entry, so a reader already
        //    waiting inside the loop waits forever — observed as a 17 min
        //    hang in StdioTransportTest.)
        //  - input.close() + onClose(): a child process ends when its stdin
        //    closes / it is destroyed, which EOFs its stdout pipe (a native
        //    process-pipe read is not interruptible, so the interrupt alone
        //    would not free it).
        // reader.close() is deliberately NOT called from another thread:
        // the BufferedReader holds no resource beyond the raw stream, which
        // is closed above, and the reader thread's finally marks closed.
        readerThread.interrupt()
        runCatching { input.close() }
        runCatching { onClose?.invoke() }
    }

    /** Human-readable status for diagnostics (never the child's output). */
    fun status(): String = if (closed) "closed" else "open"
}

/**
 * The launch gate for MCP stdio servers on Android. In 1.0.0 there is NO
 * supported way to spawn a third-party MCP server process on the phone, so
 * this always fails closed with the reason. It exists so call sites get a
 * single, honest answer instead of each inventing a spawn attempt.
 *
 * Future (Phase 2D): a server installed inside the Pocket Linux prefix may
 * be launched via the proot runtime, with origin verification (same
 * discipline as the Debian packages of Pocket Linux). That path is not
 * wired here and must not be faked by launching an unverified binary.
 */
object StdioServerLauncher {

    /** Always returns failure in 1.0.0 — see the class doc above. */
    fun launch(command: List<String>, env: Map<String, String>): Result<Process> =
        Result.failure(
            IllegalStateException(
                "MCP stdio servers cannot be launched on this device in NEXCODE 1.0.0: " +
                    "there is no node/npx/python/uvx on Android, and W^X (targetSdk 36) only " +
                    "allows executing binaries from nativeLibraryDir or inside the Pocket Linux " +
                    "prefix. Command refused, not executed: ${command.firstOrNull() ?: "(empty)"}. " +
                    "Use a Streamable HTTP server instead, or wait for the proot path (Phase 2D).",
            ),
        )

    /** Whether ANY stdio launch is possible in this build. Always false in 1.0.0. */
    fun isSupported(): Boolean = false
}
