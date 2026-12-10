package com.x4r.nexcode.core.agent

import android.net.Uri
import com.x4r.nexcode.core.storage.WorkspaceEntry
import com.x4r.nexcode.core.storage.WorkspaceException
import com.x4r.nexcode.core.storage.WorkspaceFileRules
import com.x4r.nexcode.core.storage.WorkspaceRepository
import com.x4r.nexcode.core.tools.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolves relative agent paths only inside the currently selected SAF tree.
 * The root document ID and tree URI come from WorkspaceRepository; an empty
 * string is never treated as a valid SAF document ID.
 */
class WorkspaceToolRouting(private val repository: WorkspaceRepository) {
    private val pathToEntry = mutableMapOf<String, WorkspaceEntry>()
    private val documentIdToPath = mutableMapOf<String, String>()

    private var rootDocumentId: String? = null
    private var rootCanCreateChildren: Boolean = false
    private var workspaceTreeUri: Uri? = null

    suspend fun initialize() {
        val summary = repository.currentWorkspace()
            ?: throw WorkspaceException("Nenhum workspace está selecionado.")
        clear()
        rootDocumentId = summary.rootDocumentId
        rootCanCreateChildren = summary.canCreateChildren
        workspaceTreeUri = summary.treeUri

        val entries = withContext(Dispatchers.IO) {
            repository.listChildren(
                parentDocumentId = summary.rootDocumentId,
                maxEntries = MAX_DIRECTORY_ENTRIES,
                expectedTreeUri = summary.treeUri,
            )
        }
        rememberEntries("", entries)
    }

    fun documentIdFor(relativePath: String): String? {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        return pathToEntry[path]?.documentId
    }

    fun relativePathFor(documentId: String): String? = documentIdToPath[documentId]

    suspend fun listFiles(relativePath: String?): List<WorkspaceEntry> {
        ensureInitialized()
        val path = relativePath?.takeIf { it.isNotBlank() }?.let(WorkspaceFileRules::normalizeRelativePath)
        if (path != null) ensurePathIsNotSensitive(path)

        val parentId = if (path == null) {
            requireNotNull(rootDocumentId)
        } else {
            val parent = pathToEntry[path]
                ?: throw WorkspaceException("Caminho não encontrado no workspace: $path")
            if (!parent.isDirectory) throw WorkspaceException("O caminho não é uma pasta: $path")
            parent.documentId
        }
        val entries = withContext(Dispatchers.IO) {
            repository.listChildren(
                parentDocumentId = parentId,
                maxEntries = MAX_DIRECTORY_ENTRIES,
                expectedTreeUri = requireNotNull(workspaceTreeUri),
            )
        }
        rememberEntries(path.orEmpty(), entries)
        return entries
    }

    suspend fun readFile(relativePath: String, maxBytes: Long): String {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        val entry = pathToEntry[path]
            ?: throw WorkspaceException("Arquivo não encontrado no workspace: $path")
        if (entry.isDirectory) throw WorkspaceException("O caminho aponta para uma pasta: $path")
        if (!WorkspaceFileRules.isEditableText(path, entry.mimeType)) {
            throw WorkspaceException("Este tipo de arquivo não está habilitado para leitura pelo agente.")
        }
        require(maxBytes in 1..MAX_AGENT_FILE_BYTES) { "Limite de leitura do agente inválido." }

        val opened = withContext(Dispatchers.IO) {
            repository.readTextFile(
                documentId = entry.documentId,
                maxBytes = maxBytes.toInt(),
                expectedTreeUri = requireNotNull(workspaceTreeUri),
            )
        }
        return SecretRedactor.redact(opened.content)
    }

    suspend fun writeFile(relativePath: String, content: String) {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_AGENT_FILE_BYTES) {
            "O conteúdo excede o limite de arquivo do agente."
        }
        val treeUri = requireNotNull(workspaceTreeUri)
        val existing = pathToEntry[path]

        if (existing != null) {
            if (existing.isDirectory) throw WorkspaceException("Não é possível gravar texto em uma pasta.")
            if (!WorkspaceFileRules.isEditableText(path, existing.mimeType)) {
                throw WorkspaceException("Este tipo de arquivo não está habilitado para edição pelo agente.")
            }
            if (!existing.canWrite) throw WorkspaceException("O provedor marcou este arquivo como somente leitura.")

            val snapshot = withContext(Dispatchers.IO) {
                repository.readTextFile(existing.documentId, MAX_AGENT_FILE_BYTES, treeUri)
            }
            val saved = withContext(Dispatchers.IO) {
                repository.writeTextFile(
                    documentId = existing.documentId,
                    content = content,
                    expectedLastModifiedMillis = snapshot.lastModifiedMillis,
                    expectedSizeBytes = snapshot.sizeBytes,
                    expectedSha256 = snapshot.contentSha256,
                    expectedTreeUri = treeUri,
                )
            }
            remember(path, saved)
            return
        }

        val parentPath = path.substringBeforeLast('/', "")
        val parentId = resolveParentDocumentId(parentPath)
        val parentCanCreate = if (parentPath.isBlank()) rootCanCreateChildren
            else pathToEntry[parentPath]?.canCreateChildren == true
        if (!parentCanCreate) throw WorkspaceException("A pasta de destino não permite criar arquivos.")
        val fileName = path.substringAfterLast('/')

        val created = withContext(Dispatchers.IO) {
            repository.createTextFile(parentId, fileName, expectedTreeUri = treeUri)
        }
        try {
            val emptySnapshot = withContext(Dispatchers.IO) {
                repository.readTextFile(created.documentId, MAX_AGENT_FILE_BYTES, treeUri)
            }
            val saved = withContext(Dispatchers.IO) {
                repository.writeTextFile(
                    documentId = created.documentId,
                    content = content,
                    expectedLastModifiedMillis = emptySnapshot.lastModifiedMillis,
                    expectedSizeBytes = emptySnapshot.sizeBytes,
                    expectedSha256 = emptySnapshot.contentSha256,
                    expectedTreeUri = treeUri,
                )
            }
            remember(path, saved)
        } catch (error: Exception) {
            // Do not leave a half-created file behind when its initial write fails.
            runCatching { repository.delete(created.documentId, expectedTreeUri = treeUri) }
            throw error
        }
    }

    suspend fun createFile(relativePath: String, content: String) {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        if (pathToEntry.containsKey(path)) throw WorkspaceException("Arquivo já existe: $path")
        writeFile(path, content)
    }

    suspend fun renameFile(oldPath: String, newPath: String) {
        ensureInitialized()
        val old = WorkspaceFileRules.normalizeRelativePath(oldPath)
        val new = WorkspaceFileRules.normalizeRelativePath(newPath)
        ensurePathIsNotSensitive(old)
        ensurePathIsNotSensitive(new)

        val oldEntry = pathToEntry[old]
            ?: throw WorkspaceException("Arquivo não encontrado: $old")
        if (oldEntry.isDirectory) throw WorkspaceException("A ferramenta rename_file não renomeia pastas.")
        if (!oldEntry.canRename) throw WorkspaceException("O provedor não permite renomear este arquivo.")

        val oldParent = old.substringBeforeLast('/', "")
        val newParent = new.substringBeforeLast('/', "")
        if (oldParent != newParent) {
            throw WorkspaceException("Mover arquivos entre pastas não é suportado nesta versão; renomeie dentro da mesma pasta.")
        }
        val parentId = resolveParentDocumentId(oldParent)
        val renamed = withContext(Dispatchers.IO) {
            repository.rename(
                documentId = oldEntry.documentId,
                parentDocumentId = parentId,
                rawNewName = new.substringAfterLast('/'),
                expectedTreeUri = requireNotNull(workspaceTreeUri),
            )
        }
        pathToEntry.remove(old)
        documentIdToPath.remove(oldEntry.documentId)
        remember(new, renamed)
    }

    suspend fun deleteFile(relativePath: String) {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        val entry = pathToEntry[path]
            ?: throw WorkspaceException("Arquivo não encontrado: $path")
        if (entry.isDirectory) throw WorkspaceException("A ferramenta delete_file só pode excluir arquivos, não pastas.")
        if (!entry.canDelete) throw WorkspaceException("O provedor não permite excluir este arquivo.")

        withContext(Dispatchers.IO) {
            repository.delete(entry.documentId, expectedTreeUri = requireNotNull(workspaceTreeUri))
        }
        pathToEntry.remove(path)
        documentIdToPath.remove(entry.documentId)
    }

    fun isEditableText(name: String, mimeType: String?): Boolean =
        WorkspaceFileRules.isEditableText(name, mimeType)

    fun clear() {
        pathToEntry.clear()
        documentIdToPath.clear()
        rootDocumentId = null
        rootCanCreateChildren = false
        workspaceTreeUri = null
    }

    private fun rememberEntries(parentPath: String, entries: List<WorkspaceEntry>) {
        entries.forEach { entry ->
            val path = if (parentPath.isBlank()) entry.name else "$parentPath/${entry.name}"
            if (WorkspaceFileRules.isSafeRelativePath(path)) remember(path, entry)
        }
    }

    private fun remember(path: String, entry: WorkspaceEntry) {
        pathToEntry[path] = entry
        documentIdToPath[entry.documentId] = path
    }

    private fun resolveParentDocumentId(parentPath: String): String {
        if (parentPath.isBlank()) return requireNotNull(rootDocumentId)
        val parent = pathToEntry[parentPath]
            ?: throw WorkspaceException("Diretório pai não encontrado: $parentPath")
        if (!parent.isDirectory) throw WorkspaceException("O destino não é uma pasta: $parentPath")
        return parent.documentId
    }

    private fun ensureInitialized() {
        if (rootDocumentId.isNullOrBlank() || workspaceTreeUri == null) {
            throw WorkspaceException("A rota SAF do agente não foi inicializada para este workspace.")
        }
    }

    private fun ensurePathIsNotSensitive(path: String) {
        val blockedDirectory = path.lowercase().split('/').any { it in SENSITIVE_DIRECTORIES }
        if (blockedDirectory || AgentWorkspaceContextBuilder.isSensitiveFile(path)) {
            throw WorkspaceException("O acesso do agente a arquivos de credenciais ou material sensível está bloqueado.")
        }
    }

    private companion object {
        const val MAX_DIRECTORY_ENTRIES = 10_000
        const val MAX_AGENT_FILE_BYTES = 8 * 1024 * 1024L
        val SENSITIVE_DIRECTORIES = setOf(".ssh", "secrets", "credentials")
    }
}
