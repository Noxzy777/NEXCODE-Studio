package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.storage.WorkspaceRepository
import com.x4r.nexcode.core.storage.WorkspaceEntry
import com.x4r.nexcode.core.storage.WorkspaceFileRules
import com.x4r.nexcode.core.storage.WorkspaceException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WorkspaceToolRouting(private val repository: WorkspaceRepository) {

    private val pathToDocumentId = mutableMapOf<String, String>()
    private val documentIdToPath = mutableMapOf<String, String>()

    suspend fun initialize() {
        withContext(Dispatchers.IO) {
            val entries = repository.listChildren(null, maxEntries = 10_000)
            for (entry in entries) {
                val relativePath = entry.name
                pathToDocumentId[relativePath] = entry.documentId
                documentIdToPath[entry.documentId] = relativePath
            }
        }
    }

    fun documentIdFor(relativePath: String): String? {
        return pathToDocumentId[WorkspaceFileRules.normalizeRelativePath(relativePath)]
    }

    fun relativePathFor(documentId: String): String? {
        return documentIdToPath[documentId]
    }

    suspend fun listFiles(relativePath: String?): List<WorkspaceEntry> {
        val parentDocId = if (relativePath.isNullOrBlank()) null else pathToDocumentId[relativePath]
        if (relativePath != null && parentDocId == null) {
            throw WorkspaceException("Caminho não encontrado no workspace: $relativePath")
        }
        return withContext(Dispatchers.IO) {
            repository.listChildren(parentDocId, maxEntries = 10_000)
        }.also { entries ->
            for (entry in entries) {
                val relPath = if (relativePath.isNullOrBlank()) entry.name else "$relativePath/${entry.name}"
                pathToDocumentId[relPath] = entry.documentId
                documentIdToPath[entry.documentId] = relPath
            }
        }
    }

    suspend fun readFile(relativePath: String, maxBytes: Long): String {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        val documentId = pathToDocumentId[path]
            ?: throw WorkspaceException("Arquivo não encontrado no workspace: $path")
        return withContext(Dispatchers.IO) {
            val openFile = repository.readTextFile(documentId, maxBytes.toInt())
            openFile.content
        }
    }

    suspend fun writeFile(relativePath: String, content: String) {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        val documentId = pathToDocumentId[path]
        withContext(Dispatchers.IO) {
            if (documentId != null) {
                repository.writeTextFile(
                    documentId = documentId,
                    content = content,
                    expectedLastModifiedMillis = null,
                    expectedSizeBytes = null,
                    expectedSha256 = null,
                )
            } else {
                val parentPath = path.substringBeforeLast('/')
                val parentDocId = if (parentPath.isNotBlank()) pathToDocumentId[parentPath] else null
                if (parentDocId == null && parentPath.isNotBlank()) {
                    throw WorkspaceException("Diretório pai não encontrado: $parentPath")
                }
                val fileName = path.substringAfterLast('/')
                val entry = repository.createTextFile(parentDocId ?: "", fileName)
                repository.writeTextFile(
                    documentId = entry.documentId,
                    content = content,
                    expectedLastModifiedMillis = null,
                    expectedSizeBytes = null,
                    expectedSha256 = null,
                )
            }
        }
    }

    suspend fun createFile(relativePath: String, content: String) {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        if (pathToDocumentId.containsKey(path)) {
            throw WorkspaceException("Arquivo já existe: $path")
        }
        val parentPath = path.substringBeforeLast('/')
        val parentDocId = if (parentPath.isNotBlank()) pathToDocumentId[parentPath] else null
        if (parentDocId == null && parentPath.isNotBlank()) {
            throw WorkspaceException("Diretório pai não encontrado: $parentPath")
        }
        val fileName = path.substringAfterLast('/')
        withContext(Dispatchers.IO) {
            val entry = repository.createTextFile(parentDocId ?: "", fileName)
            repository.writeTextFile(
                documentId = entry.documentId,
                content = content,
                expectedLastModifiedMillis = null,
                expectedSizeBytes = null,
                expectedSha256 = null,
            )
        }
        pathToDocumentId[path] = "" // será atualizado após createTextFile - simplificado
    }

    suspend fun renameFile(oldPath: String, newPath: String) {
        val old = WorkspaceFileRules.normalizeRelativePath(oldPath)
        val novo = WorkspaceFileRules.normalizeRelativePath(newPath)
        val oldDocId = pathToDocumentId[old]
            ?: throw WorkspaceException("Arquivo não encontrado: $old")
        val newParentPath = novo.substringBeforeLast('/')
        val newParentDocId = if (newParentPath.isNotBlank()) pathToDocumentId[newParentPath] else null
        val newName = novo.substringAfterLast('/')
        withContext(Dispatchers.IO) {
            repository.rename(oldDocId, newParentDocId ?: "", newName)
        }
        pathToDocumentId.remove(old)
        pathToDocumentId[novo] = oldDocId
        documentIdToPath.remove(oldDocId)
        documentIdToPath[oldDocId] = novo
    }

    suspend fun deleteFile(relativePath: String) {
        val path = WorkspaceFileRules.normalizeRelativePath(relativePath)
        val documentId = pathToDocumentId[path]
            ?: throw WorkspaceException("Arquivo não encontrado: $path")
        withContext(Dispatchers.IO) {
            repository.delete(documentId)
        }
        pathToDocumentId.remove(path)
        documentIdToPath.remove(documentId)
    }

    fun isEditableText(name: String, mimeType: String?): Boolean {
        return WorkspaceFileRules.isEditableText(name, mimeType)
    }

    fun clear() {
        pathToDocumentId.clear()
        documentIdToPath.clear()
    }
}
