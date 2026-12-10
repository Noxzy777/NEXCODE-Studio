package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.storage.WorkspaceFileRules
import com.x4r.nexcode.core.tools.SecretRedactor

/** A text file read from the selected SAF workspace, with the snapshot used for conflict checks. */
data class AgentWorkspaceFileSnapshot(
    val path: String,
    val documentId: String,
    val parentDocumentId: String,
    val content: String,
    val sha256: String,
    val lastModifiedMillis: Long?,
    val sizeBytes: Long?,
    val canWrite: Boolean,
    val canDelete: Boolean = false,
    val mimeType: String = "text/plain"
)

data class AgentWorkspaceDirectorySnapshot(
    val path: String,
    val documentId: String,
    val canCreateChildren: Boolean
)

data class AgentWorkspaceSnapshot(
    val files: List<AgentWorkspaceFileSnapshot>,
    val directories: Map<String, AgentWorkspaceDirectorySnapshot>,
    val workspaceTreeUri: String,
    val workspaceRootDocumentId: String,
    val omittedFiles: Int = 0,
    val unreadableFiles: Int = 0
)

data class AgentWorkspaceContextResult(
    val text: String,
    val includedFiles: Int,
    val omittedFiles: Int,
    val includedPaths: Set<String>,
    /** Files can be proposed for editing only when their context was complete and unredacted. */
    val modifiablePaths: Set<String>
)

/** Strict relative-path rules shared by AI patch parsing and workspace resolution. */
object AgentWorkspacePath {
    fun isSafeRelativePath(rawPath: String): Boolean = WorkspaceFileRules.isSafeRelativePath(rawPath)

    fun normalize(rawPath: String): String = WorkspaceFileRules.normalizeRelativePath(rawPath)
}

/** Builds a small, deterministic context rather than sending the entire workspace blindly. */
object AgentWorkspaceContextBuilder {
    private val excludedDirectories = setOf(
        ".git", ".gradle", ".idea", ".kotlin", ".cache", ".ssh", "secrets", "credentials",
        "build", "node_modules", "vendor", "dist", "target", "out", "coverage", ".superpowers"
    )

    fun isExcludedDirectory(name: String): Boolean = name.trim().lowercase() in excludedDirectories

    /** Credential-bearing files are never included in provider context. */
    fun isSensitiveFile(path: String): Boolean {
        if (!WorkspaceFileRules.isSafeRelativePath(path)) return true
        val parts = path.lowercase().split('/')
        val name = parts.last()
        if (parts.dropLast(1).any { it in setOf(".ssh", "secrets", "credentials") }) return true
        if (parts.takeLast(2) == listOf(".docker", "config.json")) return true
        if (parts.takeLast(2) == listOf(".aws", "credentials")) return true
        if (parts.takeLast(2) == listOf(".kube", "config")) return true
        if (name == ".env" || name.startsWith(".env.") || name.endsWith(".env") || name in setOf(
                ".npmrc", ".pypirc", ".netrc", ".git-credentials", "credentials.json",
                "secrets.json", "secrets.yaml", "secrets.yml", "service-account.json",
                "google-services.json", "id_rsa", "id_ed25519", "id_ecdsa",
                "credentials"
            )
        ) return true
        val extension = name.substringAfterLast('.', "")
        if (extension in setOf("pem", "key", "p8", "pkcs8", "p12", "pfx", "jks", "keystore", "ppk", "asc", "gpg")) return true
        return name.contains("firebase-adminsdk") && extension == "json"
    }

    fun build(
        files: List<AgentWorkspaceFileSnapshot>,
        activePath: String?,
        maxChars: Int
    ): AgentWorkspaceContextResult {
        require(maxChars > 0) { "maxChars must be positive" }
        val unique = files.asSequence()
            .filter { AgentWorkspacePath.isSafeRelativePath(it.path) }
            .filterNot { isSensitiveFile(it.path) }
            .distinctBy { it.path }
            .sortedWith(compareBy<AgentWorkspaceFileSnapshot>({ if (it.path == activePath) 0 else 1 }, { it.path }))
            .toList()
        val out = StringBuilder()
        var included = 0
        val includedPaths = linkedSetOf<String>()
        val modifiablePaths = linkedSetOf<String>()
        for (file in unique) {
            val safeContent = SecretRedactor.redact(file.content)
            val wasRedacted = safeContent != file.content
            val access = when {
                wasRedacted -> "read-only; credentials redacted"
                file.canWrite -> "writable"
                else -> "read-only"
            }
            val header = "\n\nFILE: ${file.path} [$access]\n"
            // Never expose a silent prefix as though it were the complete file.
            // The model may only propose edits for files it received in full.
            if (out.length + header.length + safeContent.length > maxChars) continue
            out.append(header)
            out.append(safeContent)
            included++
            includedPaths += file.path
            if (file.canWrite && !wasRedacted) modifiablePaths += file.path
        }
        val omitted = (unique.size - included).coerceAtLeast(0)
        if (omitted > 0 && out.length < maxChars) {
            val footer = "\n\n[Contexto limitado: $omitted arquivo(s) não incluído(s).]\n"
            if (out.length + footer.length <= maxChars) out.append(footer)
        }
        return AgentWorkspaceContextResult(
            text = out.toString(),
            includedFiles = included,
            omittedFiles = omitted + files.size - unique.size,
            includedPaths = includedPaths,
            modifiablePaths = modifiablePaths
        )
    }
}
