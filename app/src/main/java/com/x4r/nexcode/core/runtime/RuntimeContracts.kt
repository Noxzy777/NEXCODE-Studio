package com.x4r.nexcode.core.runtime

/** Implementations will be added after the UI and process lifecycle are established. */
interface PocketLinuxRuntime {
    suspend fun install(distributionId: String): RuntimeResult
    suspend fun start(distributionId: String): RuntimeResult
    suspend fun stop(distributionId: String): RuntimeResult
}

interface TerminalSessionManager {
    suspend fun openSession(workingDirectory: String): TerminalSessionResult
    suspend fun write(sessionId: String, input: String): RuntimeResult
    suspend fun closeSession(sessionId: String): RuntimeResult
}

data class RuntimeResult(
    val success: Boolean,
    val message: String
)

data class TerminalSessionResult(
    val success: Boolean,
    val sessionId: String? = null,
    val message: String
)
