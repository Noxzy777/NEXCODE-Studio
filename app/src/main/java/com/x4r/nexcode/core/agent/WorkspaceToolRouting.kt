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
 * Mutations require a known content hash and re-check the current document
 * immediately before writing, renaming, or deleting it.
 */
class WorkspaceToolRouting(
    private val repository: WorkspaceRepository,
    private val beforeFileMutation: suspend (path: String, documentId: String, operation: String) -> Unit = { _, _, _ -> },
    private val afterFileWrite: suspend (path: String, documentId: String, content: String, saved: WorkspaceEntry) -> Unit = { _, _, _, _ -> },
) {
    private val pathToEntry = mutableMapOf<String, WorkspaceEntry>()
    private val documentIdToPath = mutableMapOf<String, String>()
    private val expectedShaByPath = mutableMapOf<String, String>()

    private var rootDocumentId: String? = null
    private var rootCanCreateChildren: Boolean = false
    private var workspaceTreeUri: Uri? = null

    suspend fun initialize(
        expectedTreeUri: Uri? = null,
        expectedRootDocumentId: String? = null,
        initiallyModifiableFiles: List<AgentWorkspaceFileSnapshot> = emptyList()
    ) {
        val summary = repository.currentWorkspace()
            ?: throw WorkspaceException("Nenhum workspace está selecionado.")
        if (expectedTreeUri != null && summary.treeUri != expectedTreeUri) {
            throw WorkspaceException("O workspace selecionado mudou antes da inicialização das ferramentas do agente.")
        }
        if (expectedRootDocumentId != null && summary.rootDocumentId != expectedRootDocumentId) {
            throw WorkspaceException("A pasta raiz mudou antes da inicialização das ferramentas do agente.")
        }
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

        initiallyModifiableFiles.forEach { file ->
            if (WorkspaceFileRules.isSafeRelativePath(file.path) &&
                !AgentWorkspaceContextBuilder.isSensitiveFile(file.path)
            ) {
                expectedShaByPath[file.path] = file.sha256
            }
        }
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
        val parentId = resolveDirectoryDocumentId(path.orEmpty())
        val entries = withContext(Dispatchers.IO) {
            repository.listChildren(
                parentDocumentId = parentId,
                maxEntries = MAX_DIRECTORY_ENTRIES,
                expectedTreeUri = requireNotNull(workspaceTreeUri),
            )
        }
        clearDirectChildren(path.orEmpty())
        rememberEntries(path.orEmpty(), entries)
        return entries
    }

    suspend fun readFile(relativePath: String, maxBytes: Long): String {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        val entry = findEntry(path)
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
        val expected = expectedShaByPath[path]
        if (expected != null && !expected.equals(opened.contentSha256, ignoreCase = true)) {
            throw WorkspaceException("O arquivo $path mudou desde que o agente recebeu o contexto. Reinicie a tarefa para evitar usar uma versão antiga.")
        }
        expectedShaByPath[path] = opened.contentSha256
        return SecretRedactor.redact(opened.content)
    }

    suspend fun writeFile(relativePath: String, content: String) {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_AGENT_FILE_BYTES) {
            "O conteúdo excede o limite de arquivo do agente."
        }
        if (SecretRedactor.redact(content) != content) {
            throw WorkspaceException("A gravação foi bloqueada porque o conteúdo contém um possível segredo. Não envie chaves ou credenciais ao workspace pelo agente.")
        }

        val treeUri = requireNotNull(workspaceTreeUri)
        val existing = findEntry(path)
        if (existing != null) {
            if (existing.isDirectory) throw WorkspaceException("Não é possível gravar texto em uma pasta.")
            if (!WorkspaceFileRules.isEditableText(path, existing.mimeType)) {
                throw WorkspaceException("Este tipo de arquivo não está habilitado para edição pelo agente.")
            }
            if (!existing.canWrite) throw WorkspaceException("O provedor marcou este arquivo como somente leitura.")
            val expected = expectedShaByPath[path]
                ?: throw WorkspaceException("Leia o arquivo com read_file antes de editá-lo. Isso cria uma referência para detectar alterações externas.")

            val snapshot = withContext(Dispatchers.IO) {
                repository.readTextFile(existing.documentId, MAX_AGENT_FILE_BYTES.toInt(), treeUri)
            }
            if (!expected.equals(snapshot.contentSha256, ignoreCase = true)) {
                throw WorkspaceException("O arquivo $path foi alterado depois da última leitura do agente. A gravação foi bloqueada para preservar as mudanças externas.")
            }
            if (SecretRedactor.redact(snapshot.content) != snapshot.content) {
                throw WorkspaceException("A gravação foi bloqueada porque o arquivo atual contém um possível segredo. Revise-o manualmente no editor.")
            }

            beforeFileMutation(path, existing.documentId, "write")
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
            expectedShaByPath[path] = WorkspaceFileRules.sha256(content)
            afterFileWrite(path, existing.documentId, content, saved)
            return
        }

        val parentPath = path.substringBeforeLast('/', "")
        val parentId = resolveDirectoryDocumentId(parentPath)
        val parentCanCreate = if (parentPath.isBlank()) rootCanCreateChildren
            else pathToEntry[parentPath]?.canCreateChildren == true
        if (!parentCanCreate) throw WorkspaceException("A pasta de destino não permite criar arquivos.")
        val fileName = path.substringAfterLast('/')

        val created = withContext(Dispatchers.IO) {
            repository.createTextFile(parentId, fileName, expectedTreeUri = treeUri)
        }
        try {
            val emptySnapshot = withContext(Dispatchers.IO) {
                repository.readTextFile(created.documentId, MAX_AGENT_FILE_BYTES.toInt(), treeUri)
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
            expectedShaByPath[path] = WorkspaceFileRules.sha256(content)
            afterFileWrite(path, created.documentId, content, saved)
        } catch (error: Exception) {
            runCatching { repository.delete(created.documentId, expectedTreeUri = treeUri) }
            throw error
        }
    }

    suspend fun createDirectory(relativePath: String) {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        if (findEntry(path) != null) throw WorkspaceException("Diretório ou arquivo já existe: $path")

        val parentPath = path.substringBeforeLast('/', "")
        val parentId = resolveDirectoryDocumentId(parentPath)
        val parentCanCreate = if (parentPath.isBlank()) rootCanCreateChildren
            else pathToEntry[parentPath]?.canCreateChildren == true
        if (!parentCanCreate) throw WorkspaceException("A pasta de destino não permite criar diretórios.")

        val created = withContext(Dispatchers.IO) {
            repository.createDirectory(
                parentDocumentId = parentId,
                rawName = path.substringAfterLast('/'),
                expectedTreeUri = requireNotNull(workspaceTreeUri),
            )
        }
        remember(path, created)
    }

    suspend fun createFile(relativePath: String, content: String) {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        if (findEntry(path) != null) throw WorkspaceException("Arquivo já existe: $path")
        writeFile(path, content)
    }

    suspend fun renameFile(oldPath: String, newPath: String) {
        ensureInitialized()
        val old = WorkspaceFileRules.normalizeRelativePath(oldPath)
        val new = WorkspaceFileRules.normalizeRelativePath(newPath)
        ensurePathIsNotSensitive(old)
        ensurePathIsNotSensitive(new)

        val oldEntry = findEntry(old)
            ?: throw WorkspaceException("Arquivo não encontrado: $old")
        if (oldEntry.isDirectory) throw WorkspaceException("A ferramenta rename_file não renomeia pastas.")
        if (!oldEntry.canRename) throw WorkspaceException("O provedor não permite renomear este arquivo.")

        val oldParent = old.substringBeforeLast('/', "")
        val newParent = new.substringBeforeLast('/', "")
        if (oldParent != newParent) {
            throw WorkspaceException("Mover arquivos entre pastas não é suportado nesta versão; renomeie dentro da mesma pasta.")
        }
        val expected = expectedShaByPath[old]
            ?: throw WorkspaceException("Leia o arquivo com read_file antes de renomeá-lo.")
        val snapshot = withContext(Dispatchers.IO) {
            repository.readTextFile(oldEntry.documentId, MAX_AGENT_FILE_BYTES.toInt(), requireNotNull(workspaceTreeUri))
        }
        if (!expected.equals(snapshot.contentSha256, ignoreCase = true)) {
            throw WorkspaceException("O arquivo $old foi alterado depois da última leitura. A renomeação foi bloqueada.")
        }
        if (SecretRedactor.redact(snapshot.content) != snapshot.content) {
            throw WorkspaceException("A renomeação foi bloqueada porque o arquivo contém um possível segredo. Revise-o manualmente.")
        }

        beforeFileMutation(old, oldEntry.documentId, "rename")
        val renamed = withContext(Dispatchers.IO) {
            repository.rename(
                documentId = oldEntry.documentId,
                parentDocumentId = resolveDirectoryDocumentId(oldParent),
                rawNewName = new.substringAfterLast('/'),
                expectedTreeUri = requireNotNull(workspaceTreeUri),
            )
        }
        pathToEntry.remove(old)
        documentIdToPath.remove(oldEntry.documentId)
        expectedShaByPath.remove(old)
        remember(new, renamed)
        expectedShaByPath[new] = snapshot.contentSha256
    }

    suspend fun deleteFile(relativePath: String) {
        ensureInitialized()
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        ensurePathIsNotSensitive(path)
        val entry = findEntry(path)
            ?: throw WorkspaceException("Arquivo não encontrado: $path")
        if (entry.isDirectory) throw WorkspaceException("A ferramenta delete_file só pode excluir arquivos, não pastas.")
        if (!entry.canDelete) throw WorkspaceException("O provedor não permite excluir este arquivo.")
        if (!WorkspaceFileRules.isEditableText(path, entry.mimeType)) {
            throw WorkspaceException("A exclusão pelo agente só está habilitada para arquivos de texto.")
        }
        val expected = expectedShaByPath[path]
            ?: throw WorkspaceException("Leia o arquivo com read_file antes de excluí-lo.")
        val snapshot = withContext(Dispatchers.IO) {
            repository.readTextFile(entry.documentId, MAX_AGENT_FILE_BYTES.toInt(), requireNotNull(workspaceTreeUri))
        }
        if (!expected.equals(snapshot.contentSha256, ignoreCase = true)) {
            throw WorkspaceException("O arquivo $path foi alterado depois da última leitura. A exclusão foi bloqueada.")
        }
        if (SecretRedactor.redact(snapshot.content) != snapshot.content) {
            throw WorkspaceException("A exclusão foi bloqueada porque o arquivo contém um possível segredo. Revise-o manualmente.")
        }

        beforeFileMutation(path, entry.documentId, "delete")
        withContext(Dispatchers.IO) {
            repository.delete(entry.documentId, expectedTreeUri = requireNotNull(workspaceTreeUri))
        }
        pathToEntry.remove(path)
        documentIdToPath.remove(entry.documentId)
        expectedShaByPath.remove(path)
    }

    fun isEditableText(name: String, mimeType: String?): Boolean =
        WorkspaceFileRules.isEditableText(name, mimeType)

    fun clear() {
        pathToEntry.clear()
        documentIdToPath.clear()
        expectedShaByPath.clear()
        rootDocumentId = null
        rootCanCreateChildren = false
        workspaceTreeUri = null
    }

    private suspend fun findEntry(path: String): WorkspaceEntry? {
        val parentPath = path.substringBeforeLast('/', "")
        val filename = path.substringAfterLast('/')
        val entries = listFiles(parentPath.ifBlank { null })
        return entries.firstOrNull { it.name == filename }
    }

    private suspend fun resolveDirectoryDocumentId(path: String): String {
        ensureInitialized()
        if (path.isBlank()) return requireNotNull(rootDocumentId)

        var parentId = requireNotNull(rootDocumentId)
        var currentPath = ""
        for (segment in path.split('/')) {
            val children = withContext(Dispatchers.IO) {
                repository.listChildren(
                    parentDocumentId = parentId,
                    maxEntries = MAX_DIRECTORY_ENTRIES,
                    expectedTreeUri = requireNotNull(workspaceTreeUri),
                )
            }
            clearDirectChildren(currentPath)
            rememberEntries(currentPath, children)
            val directory = children.firstOrNull { it.name == segment }
                ?: throw WorkspaceException("Diretório não encontrado: $path")
            if (!directory.isDirectory) throw WorkspaceException("O caminho pai não é uma pasta: $currentPath/$segment")
            currentPath = if (currentPath.isBlank()) segment else "$currentPath/$segment"
            parentId = directory.documentId
        }
        return parentId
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

    private fun clearDirectChildren(parentPath: String) {
        val direct = pathToEntry.keys.filter { path ->
            path.substringBeforeLast('/', "") == parentPath &&
                path.count { it == '/' } == if (parentPath.isBlank()) 0 else parentPath.count { it == '/' } + 1
        }
        direct.forEach { path ->
            pathToEntry.remove(path)?.let { entry -> documentIdToPath.remove(entry.documentId) }
        }
    }

    private fun ensureInitialized() {
        if (rootDocumentId.isNullOrBlank() || workspaceTreeUri == null) {
            throw WorkspaceException("A rota SAF do agente não foi inicializada para este workspace.")
        }
    }

    private fun ensurePathIsNotSensitive(path: String) {
        val blockedDirectory = path.lowercase().split('/').any {
            it in SENSITIVE_DIRECTORIES || AgentWorkspaceContextBuilder.isExcludedDirectory(it)
        }
        if (blockedDirectory || AgentWorkspaceContextBuilder.isSensitiveFile(path)) {
            throw WorkspaceException("O acesso do agente a diretórios excluídos, credenciais ou material sensível está bloqueado.")
        }
    }

    private companion object {
        const val MAX_DIRECTORY_ENTRIES = 10_000
        const val MAX_AGENT_FILE_BYTES = 8 * 1024 * 1024L
        val SENSITIVE_DIRECTORIES = setOf(".ssh", "secrets", "credentials")
    }
}
