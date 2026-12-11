package com.x4r.nexcode.core.storage

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.x4r.nexcode.core.agent.AgentWorkspaceContextBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/**
 * SAF-backed project storage. No broad storage permission is requested; the app can only
 * access the directory explicitly selected by the user.
 *
 * A document ID is meaningful only inside the active tree URI, so callers must not persist
 * or reuse it with another workspace.
 */
class WorkspaceRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    suspend fun attachWorkspace(treeUri: Uri, grantedFlags: Int): WorkspaceSummary = withContext(Dispatchers.IO) {
        require(DocumentsContract.isTreeUri(treeUri)) { "O seletor não retornou uma pasta válida." }

        val persistableFlags = grantedFlags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if ((persistableFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
            throw WorkspaceException("O Android não concedeu permissão de leitura para a pasta.")
        }

        val previousUri = preferences.getString(KEY_TREE_URI, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        try {
            resolver.takePersistableUriPermission(treeUri, persistableFlags)
        } catch (error: SecurityException) {
            // Some document providers grant read access but refuse write access. Keep the
            // workspace usable in read-only mode when the read grant itself is available.
            try {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (readError: Exception) {
                throw WorkspaceException("O Android não permitiu manter acesso à pasta selecionada.", readError)
            }
        } catch (error: IllegalArgumentException) {
            throw WorkspaceException("O seletor não forneceu uma permissão persistente para esta pasta.", error)
        }

        val summary = try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            readWorkspaceSummary(treeUri, rootId)
        } catch (error: Exception) {
            if (previousUri != treeUri) releasePersistedPermission(treeUri)
            throw WorkspaceException("Não foi possível acessar a pasta selecionada.", error)
        }
        if (!preferences.edit().putString(KEY_TREE_URI, treeUri.toString()).commit()) {
            if (previousUri != treeUri) releasePersistedPermission(treeUri)
            throw WorkspaceException("Não foi possível salvar a pasta do projeto neste dispositivo.")
        }
        if (previousUri != null && previousUri != treeUri) {
            releasePersistedPermission(previousUri)
            // M-06: the previous workspace's staged copies do not carry over.
            bestEffortCleanup { clearWorkspaceCaches() }
        }
        // M-06: expiry sweep on (re)attach — cheap, best-effort.
        bestEffortCleanup { purgeExpiredStaging() }
        summary
    }

    suspend fun currentWorkspace(): WorkspaceSummary? = withContext(Dispatchers.IO) {
        val rawUri = preferences.getString(KEY_TREE_URI, null) ?: return@withContext null
        val treeUri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return@withContext null
        if (!DocumentsContract.isTreeUri(treeUri)) return@withContext null

        val hasPersistedRead = resolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
        if (!hasPersistedRead) {
            throw WorkspaceException("A permissão para acessar o workspace foi revogada. Escolha a pasta novamente.")
        }

        try {
            val summary = readWorkspaceSummary(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            // M-06: expiry sweep on restore (app startup) — cheap, best-effort.
            bestEffortCleanup { purgeExpiredStaging() }
            summary
        } catch (error: Exception) {
            throw WorkspaceException("O workspace salvo não está mais acessível. Escolha a pasta novamente.", error)
        }
    }

    suspend fun forgetWorkspace() = withContext(Dispatchers.IO) {
        val rawUri = preferences.getString(KEY_TREE_URI, null)
        if (!preferences.edit().remove(KEY_TREE_URI).commit()) {
            throw WorkspaceException("Não foi possível remover o workspace salvo deste dispositivo.")
        }
        rawUri?.let { raw -> runCatching { Uri.parse(raw) }.getOrNull() }?.let(::releasePersistedPermission)
        // M-06: staged copies, SAF write backups and agent checkpoints must
        // not outlive the workspace. The workspace itself (SAF) is untouched.
        bestEffortCleanup { clearWorkspaceCaches() }
    }

    /**
     * Best-effort wrapper for suspend cleanup: swallows everything except
     * cancellation, which must always propagate. 1.0.0, F-04: the swallow
     * stays, but it is no longer silent — the failure class is logged at
     * debug level (no paths or messages, so no secret can leak).
     */
    private suspend fun bestEffortCleanup(block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.d(TAG, "Best-effort cleanup failed (${error::class.java.simpleName}); continuing.")
        }
    }

    /**
     * M-06: removes every regenerable copy of the current workspace — preview
     * staging directories, the build staging directory, SAF write backups and
     * agent checkpoints. Called when the workspace is forgotten or replaced.
     * Best-effort by design: a cleanup failure never fails the forget/switch
     * itself. The Pocket Linux session directories (filesDir/linux-workspaces)
     * are intentionally NOT deleted here: a Linux session may still be
     * running, and its lifecycle belongs to the session owner.
     */
    suspend fun clearWorkspaceCaches() {
        withContext(Dispatchers.IO) {
            runCatching { deleteStalePreviewDirectories(appContext.cacheDir, except = null) }
            runCatching { File(appContext.cacheDir, BUILD_STAGING_DIR_NAME).deleteRecursively() }
            runCatching { File(appContext.filesDir, SAF_BACKUP_DIR_NAME).deleteRecursively() }
            runCatching { FileCheckpointStore(File(appContext.filesDir, CHECKPOINT_DIR_NAME)).deleteAll() }
        }
    }

    /** M-06: expiry sweep over the app-private staging areas (best-effort). */
    suspend fun purgeExpiredStaging(maxAgeMillis: Long = STALE_STAGING_MAX_AGE_MILLIS) {
        withContext(Dispatchers.IO) {
            runCatching { purgeStaleStaging(appContext.cacheDir, appContext.filesDir, maxAgeMillis) }
        }
    }

    suspend fun listChildren(
        parentDocumentId: String? = null,
        maxEntries: Int = Int.MAX_VALUE,
        expectedTreeUri: Uri? = null
    ): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        require(maxEntries > 0) { "O limite de itens deve ser positivo." }
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentId = parentDocumentId ?: rootId
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )

        val workspaceCanWrite = hasWorkspaceWritePermission(treeUri)
        val result = mutableListOf<WorkspaceEntry>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (result.size < maxEntries && cursor.moveToNext()) {
                val documentId = cursor.stringOrEmpty(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                if (documentId.isBlank()) continue
                val name = cursor.stringOrFallback(DocumentsContract.Document.COLUMN_DISPLAY_NAME, "(sem nome)")
                val mime = cursor.stringOrEmpty(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val flags = cursor.longOrDefault(DocumentsContract.Document.COLUMN_FLAGS, -1L).toInt()
                val isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val supportsFlags = flags >= 0
                result += WorkspaceEntry(
                    documentId = documentId,
                    name = name,
                    mimeType = mime,
                    isDirectory = isDirectory,
                    sizeBytes = cursor.nullableLong(DocumentsContract.Document.COLUMN_SIZE),
                    lastModifiedMillis = cursor.nullableLong(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                    canWrite = workspaceCanWrite && (!supportsFlags || (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0),
                    canDelete = workspaceCanWrite && (!supportsFlags || (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0),
                    canRename = workspaceCanWrite && (!supportsFlags || (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0),
                    canCreateChildren = isDirectory && workspaceCanWrite &&
                        (!supportsFlags || (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0)
                )
            }
        } ?: throw WorkspaceException("O provedor de arquivos não conseguiu listar esta pasta.")

        result.sortedWith(compareBy<WorkspaceEntry>({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /**
     * Copies the selected SAF tree into an app-private POSIX directory for tools such as Gradle.
     * SAF content:// URIs are not filesystem paths, so build tools must never be pointed at them.
     * Generated folders are skipped and traversal is bounded to protect device storage.
     */
    suspend fun stageWorkspace(destination: File, onProgress: (Int, String) -> Unit = { _, _ -> }): Int = withContext(Dispatchers.IO) {
        val treeUri = requiredTreeUri()
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        validateStageDestination(destination)
        destination.deleteRecursively()
        if (!destination.mkdirs() && !destination.isDirectory) {
            throw WorkspaceException("Não foi possível criar a cópia temporária do workspace.")
        }
        val canonicalRoot = destination.canonicalFile
        val visited = mutableSetOf<String>()
        var copiedFiles = 0
        var copiedBytes = 0L
        var visitedEntries = 0

        suspend fun copyDirectory(parentId: String, targetDirectory: File, depth: Int, relativeDir: String) {
            currentCoroutineContext().ensureActive()
            if (depth > MAX_STAGE_DEPTH) throw WorkspaceException("O workspace excede a profundidade máxima de $MAX_STAGE_DEPTH pastas.")
            if (!visited.add(parentId)) return
            val children = listChildren(parentId, maxEntries = MAX_STAGE_ENTRIES)
            val namesInDirectory = mutableSetOf<String>()
            for (entry in children) {
                currentCoroutineContext().ensureActive()
                visitedEntries += 1
                if (visitedEntries > MAX_STAGE_ENTRIES) throw WorkspaceException("O workspace excede o limite de $MAX_STAGE_ENTRIES itens para staging.")
                val name = entry.name
                if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\') || name.any { it.code < 32 }) {
                    continue
                }
                val relativePath = if (relativeDir.isEmpty()) name else "$relativeDir/$name"
                // M-06: generated directories were already skipped; sensitive
                // files (and credential-only directories) are now skipped
                // too, with the same predicate the agent uses to keep
                // credentials out of provider context.
                if (isExcludedFromStaging(relativePath, entry.isDirectory)) continue
                if (!namesInDirectory.add(name)) {
                    throw WorkspaceException("O provedor retornou nomes duplicados na mesma pasta: $name")
                }
                val target = File(targetDirectory, name).canonicalFile
                if (!target.toPath().startsWith(canonicalRoot.toPath())) {
                    throw WorkspaceException("Caminho inseguro encontrado no workspace: $name")
                }
                if (entry.isDirectory) {
                    if (!target.mkdirs() && !target.isDirectory) throw WorkspaceException("Não foi possível criar a pasta temporária: $name")
                    copyDirectory(entry.documentId, target, depth + 1, relativePath)
                } else {
                    if (entry.sizeBytes != null && entry.sizeBytes > MAX_STAGE_FILE_BYTES) {
                        throw WorkspaceException("O arquivo $name excede o limite de ${MAX_STAGE_FILE_BYTES / (1024 * 1024)} MB para staging.")
                    }
                    target.parentFile?.mkdirs()
                    val input = resolver.openInputStream(documentUri(treeUri, entry.documentId))
                        ?: throw WorkspaceException("Não foi possível ler o arquivo $name.")
                    input.use { source -> target.outputStream().use { sink ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            copiedBytes += count
                            if (copiedBytes > MAX_STAGE_TOTAL_BYTES) {
                                throw WorkspaceException("O workspace ultrapassa o limite de ${MAX_STAGE_TOTAL_BYTES / (1024 * 1024)} MB para staging.")
                            }
                            sink.write(buffer, 0, count)
                        }
                    } }
                    copiedFiles += 1
                    if (copiedFiles % 20 == 0) onProgress(copiedFiles, name)
                }
            }
        }

        try {
            copyDirectory(rootId, canonicalRoot, 0, "")
            onProgress(copiedFiles, "concluído")
            // M-06: the previous preview directory is removed once the new
            // staging is ready — never before, because the WebView may still
            // be serving assets from it while staging runs. 1.0.0, F-01: a
            // cleanup that fails is no longer silent — the expiry sweep is
            // the only remaining safety net, so log the failure.
            if (destination.name.startsWith(PREVIEW_DIR_PREFIX)) {
                val removed = runCatching { deleteStalePreviewDirectories(appContext.cacheDir, except = destination) }.getOrNull()
                if (removed == null) {
                    Log.w(TAG, "Preview staging: cleanup of previous directories failed; stale copies remain until the expiry sweep.")
                }
            }
            copiedFiles
        } catch (error: Exception) {
            destination.deleteRecursively()
            throw error
        }
    }

    /**
     * Staging is destructive: reject paths outside this app's private files/cache roots,
     * root aliases, and symlinked path components before deleting an existing destination.
     */
    private fun validateStageDestination(destination: File) {
        val requested = destination.absoluteFile.toPath().normalize()
        val allowedRoots = listOf(appContext.filesDir, appContext.cacheDir).map { root ->
            root.absoluteFile.toPath().normalize() to root.canonicalFile.toPath().normalize()
        }
        val allowedRoot = allowedRoots.firstOrNull { (absolute, _) -> requested.startsWith(absolute) }
            ?: throw WorkspaceException("O staging só pode usar diretórios privados do NEXCODE.")
        val (absoluteRoot, canonicalRoot) = allowedRoot
        val canonicalDestination = runCatching { destination.canonicalFile.toPath().normalize() }.getOrNull()
            ?: throw WorkspaceException("Não foi possível canonicalizar o destino de staging.")
        if (requested == absoluteRoot || canonicalDestination == canonicalRoot || !canonicalDestination.startsWith(canonicalRoot)) {
            throw WorkspaceException("O destino de staging não pode ser a raiz privada nem escapar dela.")
        }
        // The app data root itself may be an Android alias (for example /data/data
        // versus /data/user/0); allow that root alias, but reject symlinks below it.
        var current = absoluteRoot
        for (part in absoluteRoot.relativize(requested)) {
            current = current.resolve(part)
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(current) || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                    throw WorkspaceException("O caminho de staging contém um componente inseguro: $current")
                }
            }
        }
    }

    /** Copies a finished APK into the root of the active writable workspace via SAF. */
    suspend fun storeBuildArtifact(apk: File, fileName: String): Uri = withContext(Dispatchers.IO) {
        require(apk.isFile && apk.length() > 0L) { "O APK de build não existe ou está vazio." }
        require(fileName.isNotBlank() && fileName.none { it == '/' || it == '\\' } && fileName != "." && fileName != "..") {
            "Nome de APK inválido."
        }
        val treeUri = requiredTreeUri()
        if (!hasWorkspaceWritePermission(treeUri)) throw WorkspaceException("O workspace está em modo somente leitura; não é possível salvar o APK nele.")
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val outputUri = DocumentsContract.createDocument(resolver, rootUri, "application/vnd.android.package-archive", fileName)
            ?: throw WorkspaceException("O provedor de arquivos não conseguiu criar o APK no workspace.")
        try {
            val output = resolver.openOutputStream(outputUri, "w")
                ?: throw WorkspaceException("Não foi possível abrir o destino para gravar o APK.")
            apk.inputStream().use { input -> output.use { input.copyTo(it) } }
            // M-08: verify the exported copy. A truncated APK in the
            // workspace is worse than a failed export, so on mismatch the
            // document is deleted by the catch below.
            val expectedSha = apk.inputStream().use { sha256OfStream(it) }
            val writtenSha = resolver.openInputStream(outputUri)?.use { sha256OfStream(it) }
                ?: throw WorkspaceException("Não foi possível verificar o APK exportado.")
            if (!writtenSha.equals(expectedSha, ignoreCase = true)) {
                throw WorkspaceException("A cópia do APK não pôde ser verificada.")
            }
            outputUri
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, outputUri) }
            throw error
        }
    }

    suspend fun searchWorkspace(
        rawQuery: String,
        matchCase: Boolean = false,
        maxResults: Int = MAX_SEARCH_RESULTS
    ): WorkspaceSearchReport = withContext(Dispatchers.IO) {
        val query = rawQuery.trim()
        require(query.isNotEmpty()) { "Digite algo para pesquisar no projeto." }
        require(query.length <= 160) { "A pesquisa deve ter no máximo 160 caracteres." }
        val resultLimit = maxResults.coerceIn(1, MAX_SEARCH_RESULTS)
        val needle = if (matchCase) query else query.lowercase()
        val treeUri = requiredTreeUri()
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<SearchDirectory>()
        val visited = mutableSetOf<String>()
        val matches = mutableListOf<WorkspaceSearchMatch>()
        queue.addLast(SearchDirectory(rootId, "", 0))
        var scannedFiles = 0
        var scannedDirectories = 0
        var visitedEntries = 0
        var skippedFiles = 0
        var bytesRead = 0L
        var truncated = false

        while (queue.isNotEmpty() && matches.size < resultLimit &&
            scannedFiles < MAX_SEARCH_FILES && scannedDirectories < MAX_SEARCH_DIRECTORIES &&
            visitedEntries < MAX_SEARCH_ENTRIES
        ) {
            currentCoroutineContext().ensureActive()
            val directory = queue.removeFirst()
            if (directory.depth > MAX_SEARCH_DEPTH || !visited.add(directory.documentId)) continue
            scannedDirectories++
            val remainingEntries = MAX_SEARCH_ENTRIES - visitedEntries
            // Read at most one sentinel row beyond the remaining budget. This prevents a
            // provider with a directory containing hundreds of thousands of children from
            // materializing the entire directory during a bounded search.
            val fetchedChildren = listChildren(
                parentDocumentId = directory.documentId,
                maxEntries = remainingEntries + 1
            )
            val hasMoreChildren = fetchedChildren.size > remainingEntries
            val children = fetchedChildren.take(remainingEntries)
            if (hasMoreChildren) truncated = true
            for (entry in children) {
                currentCoroutineContext().ensureActive()
                visitedEntries++
                if (matches.size >= resultLimit || scannedFiles >= MAX_SEARCH_FILES) {
                    truncated = true
                    break
                }
                val path = if (directory.path.isBlank()) entry.name else "${directory.path}/${entry.name}"
                if (entry.isDirectory) {
                    if (entry.name.lowercase() in IGNORED_SEARCH_DIRECTORIES) continue
                    if (directory.depth < MAX_SEARCH_DEPTH) {
                        queue.addLast(SearchDirectory(entry.documentId, path, directory.depth + 1))
                    } else {
                        truncated = true
                    }
                    continue
                }

                scannedFiles++
                val comparablePath = if (matchCase) path else path.lowercase()
                if (comparablePath.contains(needle)) {
                    matches += WorkspaceSearchMatch(
                        entry = entry,
                        parentDocumentId = directory.documentId,
                        relativePath = path,
                        lineNumber = null,
                        preview = null,
                        isFilenameMatch = true
                    )
                    if (matches.size >= resultLimit) {
                        truncated = true
                        break
                    }
                }

                if (!entry.isEditableText) {
                    skippedFiles++
                    continue
                }
                val remainingBudget = MAX_SEARCH_TOTAL_BYTES - bytesRead
                if (remainingBudget <= 0L) {
                    truncated = true
                    break
                }
                val perFileLimit = minOf(MAX_SEARCH_FILE_BYTES.toLong(), remainingBudget).toInt()
                if (entry.sizeBytes != null && entry.sizeBytes > perFileLimit) {
                    skippedFiles++
                    continue
                }

                val content = try {
                    readTextFile(entry.documentId, maxBytes = perFileLimit).content
                } catch (error: CancellationException) {
                    throw error
                } catch (_: WorkspaceException) {
                    skippedFiles++
                    continue
                } catch (_: java.io.FileNotFoundException) {
                    skippedFiles++
                    continue
                }
                bytesRead += content.toByteArray(StandardCharsets.UTF_8).size
                val lines = content.split('\n')
                for ((index, line) in lines.withIndex()) {
                    val comparableLine = if (matchCase) line else line.lowercase()
                    if (comparableLine.contains(needle)) {
                        val cleanLine = line.trim().replace('\t', ' ')
                        matches += WorkspaceSearchMatch(
                            entry = entry,
                            parentDocumentId = directory.documentId,
                            relativePath = path,
                            lineNumber = index + 1,
                            preview = cleanLine.take(MAX_SEARCH_PREVIEW_CHARS),
                            isFilenameMatch = false
                        )
                        if (matches.size >= resultLimit) {
                            truncated = true
                            break
                        }
                    }
                }
                if (matches.size >= resultLimit) break
            }
            if (hasMoreChildren) break
        }
        if (queue.isNotEmpty() || scannedFiles >= MAX_SEARCH_FILES ||
            scannedDirectories >= MAX_SEARCH_DIRECTORIES || visitedEntries >= MAX_SEARCH_ENTRIES
        ) truncated = true
        WorkspaceSearchReport(
            matches = matches,
            scannedFiles = scannedFiles,
            skippedLargeOrUnsupportedFiles = skippedFiles,
            isTruncated = truncated
        )
    }

    suspend fun readTextFile(
        documentId: String,
        maxBytes: Int = DEFAULT_MAX_TEXT_BYTES,
        expectedTreeUri: Uri? = null
    ): OpenWorkspaceFile = withContext(Dispatchers.IO) {
        require(maxBytes in 1..MAX_ALLOWED_TEXT_BYTES) { "Limite de leitura inválido." }
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val documentUri = documentUri(treeUri, documentId)
        val metadata = queryDocument(documentUri, treeUri)
        if (metadata.isDirectory) throw WorkspaceException("Uma pasta não pode ser aberta no editor.")
        if (!WorkspaceFileRules.isEditableText(metadata.name, metadata.mimeType)) {
            throw WorkspaceException("Este tipo de arquivo não está habilitado para edição de texto.")
        }

        if (metadata.sizeBytes != null && metadata.sizeBytes > maxBytes) {
            throw WorkspaceException("Arquivo maior que o limite de edição de ${maxBytes / (1024 * 1024)} MB.")
        }
        val bytes = resolver.openInputStream(documentUri)?.use { input ->
            val initialCapacity = metadata.sizeBytes?.coerceIn(0L, maxBytes.toLong())?.toInt() ?: 8_192
            val output = ByteArrayOutputStream(initialCapacity)
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) throw WorkspaceException("Arquivo maior que o limite de edição de ${maxBytes / (1024 * 1024)} MB.")
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } ?: throw WorkspaceException("Não foi possível abrir este arquivo.")

        if (bytes.any { it == 0.toByte() }) throw WorkspaceException("O arquivo parece ser binário e não será aberto como texto.")
        val content = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (error: CharacterCodingException) {
            throw WorkspaceException("O arquivo não está codificado em UTF-8. Ele foi preservado sem alterações.", error)
        }
        OpenWorkspaceFile(
            documentId = documentId,
            name = metadata.name,
            mimeType = metadata.mimeType,
            content = content,
            savedContent = content,
            contentSha256 = WorkspaceFileRules.sha256(bytes),
            canWrite = metadata.canWrite,
            lastModifiedMillis = metadata.lastModifiedMillis,
            sizeBytes = metadata.sizeBytes
        )
    }

    suspend fun writeTextFile(
        documentId: String,
        content: String,
        expectedLastModifiedMillis: Long?,
        expectedSizeBytes: Long?,
        expectedSha256: String?,
        expectedTreeUri: Uri? = null
    ): WorkspaceEntry = withContext(Dispatchers.IO) {
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_ALLOWED_TEXT_BYTES) {
            throw WorkspaceException("O arquivo excede o limite de gravação de 8 MB.")
        }
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val documentUri = documentUri(treeUri, documentId)
        val metadata = queryDocument(documentUri, treeUri)
        if (metadata.isDirectory) throw WorkspaceException("Não é possível salvar texto em uma pasta.")
        if (!metadata.canWrite) throw WorkspaceException("O provedor marcou este arquivo como somente leitura.")
        val hasComparableSnapshot = expectedLastModifiedMillis != null || expectedSizeBytes != null
        val changedTimestamp = expectedLastModifiedMillis != null &&
            metadata.lastModifiedMillis != null && expectedLastModifiedMillis != metadata.lastModifiedMillis
        val changedSize = expectedSizeBytes != null &&
            metadata.sizeBytes != null && expectedSizeBytes != metadata.sizeBytes
        val currentBytes = readDocumentBytes(documentUri, MAX_ALLOWED_TEXT_BYTES)
        val currentSha256 = WorkspaceFileRules.sha256(currentBytes)
        val changedContent = expectedSha256 != null && !expectedSha256.equals(currentSha256, ignoreCase = true)
        if (changedContent || (expectedSha256 == null && hasComparableSnapshot && (changedTimestamp || changedSize))) {
            throw WorkspaceConflictException("Este arquivo foi alterado fora do NEXCODE desde que foi aberto. Copie suas edições e reabra o arquivo antes de salvar.")
        }

        // M-08: SAF has no atomic compare-and-swap or replace. A temp
        // document + rename was evaluated and rejected: API 36 has no
        // buildParentDocumentUriUsingTree (verified against android.jar), so
        // the parent would have to be derived from provider-specific
        // documentId strings; and replacing the document changes its
        // documentId on path-based providers while the editor keeps the
        // original id, orphaning the open file. The safe alternative is:
        // snapshot the current bytes into an app-private backup, overwrite,
        // then re-read and compare SHA-256. On any mismatch the backup is
        // written back and verified. A failed write therefore never silently
        // truncates the file. Residual risk (a crash between the provider
        // write and the restore) is documented in SECURITY.md. The backup
        // is deleted on success so previous content — which may hold secrets
        // — never lingers; a backup that survives a failed restore is pruned
        // by the staging expiry sweep.
        val newSha256 = WorkspaceFileRules.sha256(bytes)
        val backupFile = safWriteBackupFile(documentId)
        try {
            backupFile.parentFile?.mkdirs()
            backupFile.writeBytes(currentBytes)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw WorkspaceException("Não foi possível preservar uma cópia de segurança antes de salvar.", error)
        }
        try {
            resolver.openOutputStream(documentUri)?.use { output ->
                output.write(bytes)
                output.flush()
            } ?: throw WorkspaceException("O provedor não abriu o arquivo para gravação.")
        } catch (error: CancellationException) {
            runCatching { restoreSafDocument(documentUri, currentBytes) }
            throw error
        } catch (error: Exception) {
            val restored = restoreSafDocument(documentUri, currentBytes)
            if (restored) {
                throw WorkspaceException("A gravação falhou e o conteúdo anterior foi restaurado. Tente salvar novamente.", error)
            }
            throw WorkspaceException("A gravação falhou e a restauração não pôde ser confirmada. Uma cópia de segurança foi preservada no armazenamento privado do app.", error)
        }
        val writtenSha256 = try {
            readDocumentSha256(documentUri, MAX_ALLOWED_TEXT_BYTES)
        } catch (error: CancellationException) {
            runCatching { restoreSafDocument(documentUri, currentBytes) }
            throw error
        } catch (error: Exception) {
            val restored = restoreSafDocument(documentUri, currentBytes)
            if (restored) {
                throw WorkspaceException("A gravação não pôde ser confirmada e o conteúdo anterior foi restaurado. Tente salvar novamente.", error)
            }
            throw WorkspaceException("A gravação não pôde ser confirmada e a restauração falhou. Uma cópia de segurança foi preservada no armazenamento privado do app.", error)
        }
        if (!writtenSha256.equals(newSha256, ignoreCase = true)) {
            val restored = restoreSafDocument(documentUri, currentBytes)
            if (restored) {
                throw WorkspaceException("A gravação foi interrompida e o conteúdo anterior foi restaurado. Tente salvar novamente.")
            }
            throw WorkspaceException("A gravação foi interrompida e a restauração não pôde ser confirmada. Uma cópia de segurança foi preservada no armazenamento privado do app.")
        }
        runCatching { backupFile.delete() }
        queryDocument(documentUri, treeUri)
    }

    suspend fun createTextFile(parentDocumentId: String, rawName: String, expectedTreeUri: Uri? = null): WorkspaceEntry = withContext(Dispatchers.IO) {
        val name = WorkspaceFileRules.validateName(rawName)
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val parentUri = documentUri(treeUri, parentDocumentId)
        val parent = queryDocument(parentUri, treeUri)
        if (!parent.isDirectory || !parent.canCreateChildren) throw WorkspaceException("Esta pasta não permite criar itens.")
        ensureNameAvailable(treeUri, parentDocumentId, name)
        val uri = DocumentsContract.createDocument(resolver, parentUri, "text/plain", name)
            ?: throw WorkspaceException("O provedor não conseguiu criar o arquivo.")
        queryDocument(uri, treeUri)
    }

    suspend fun createDirectory(parentDocumentId: String, rawName: String, expectedTreeUri: Uri? = null): WorkspaceEntry = withContext(Dispatchers.IO) {
        val name = WorkspaceFileRules.validateName(rawName)
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val parentUri = documentUri(treeUri, parentDocumentId)
        val parent = queryDocument(parentUri, treeUri)
        if (!parent.isDirectory || !parent.canCreateChildren) throw WorkspaceException("Esta pasta não permite criar itens.")
        ensureNameAvailable(treeUri, parentDocumentId, name)
        val uri = DocumentsContract.createDocument(
            resolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            name
        ) ?: throw WorkspaceException("O provedor não conseguiu criar a pasta.")
        queryDocument(uri, treeUri)
    }

    suspend fun rename(documentId: String, parentDocumentId: String, rawNewName: String, expectedTreeUri: Uri? = null): WorkspaceEntry = withContext(Dispatchers.IO) {
        val newName = WorkspaceFileRules.validateName(rawNewName)
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val originalUri = documentUri(treeUri, documentId)
        val original = queryDocument(originalUri, treeUri)
        if (!original.canRename) throw WorkspaceException("Este provedor não permite renomear este item.")
        if (original.name == newName) return@withContext original
        ensureNameAvailable(treeUri, parentDocumentId, newName, ignoredDocumentId = documentId)
        val renamedUri = DocumentsContract.renameDocument(resolver, originalUri, newName)
            ?: throw WorkspaceException("O provedor não conseguiu renomear este item.")
        queryDocument(renamedUri, treeUri)
    }

    suspend fun delete(documentId: String, expectedTreeUri: Uri? = null) = withContext(Dispatchers.IO) {
        val treeUri = requiredTreeUri()
        requireExpectedTree(treeUri, expectedTreeUri)
        val uri = documentUri(treeUri, documentId)
        val metadata = queryDocument(uri, treeUri)
        if (!metadata.canDelete) throw WorkspaceException("Este provedor não permite excluir este item.")
        if (!DocumentsContract.deleteDocument(resolver, uri)) {
            throw WorkspaceException("O provedor não conseguiu excluir este item.")
        }
    }

    /** Reads a whole document, bounded — the bytes the conflict check and the M-08 backup share. */
    private fun readDocumentBytes(uri: Uri, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        var total = 0
        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw WorkspaceConflictException("O arquivo cresceu além do limite de edição. Reabra-o antes de salvar.")
                }
                output.write(buffer, 0, read)
            }
        } ?: throw WorkspaceException("Não foi possível verificar se o arquivo foi alterado externamente.")
        return output.toByteArray()
    }

    private fun readDocumentSha256(uri: Uri, maxBytes: Int): String =
        WorkspaceFileRules.sha256(readDocumentBytes(uri, maxBytes))

    /** Streaming SHA-256 for large files (APK export verification) — never buffers the whole file. */
    private fun sha256OfStream(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var read: Int
        while (input.read(buffer).also { read = it } >= 0) digest.update(buffer, 0, read)
        return WorkspaceFileRules.bytesToHex(digest.digest())
    }

    /** M-08: the app-private backup holding the pre-write bytes of [documentId]. */
    private fun safWriteBackupFile(documentId: String): File =
        File(File(appContext.filesDir, SAF_BACKUP_DIR_NAME), safBackupFileName(documentId))

    /**
     * M-08: writes [bytes] back to the document and verifies the result by
     * re-reading it. Never throws: a false return means the restore itself
     * could not be verified and the caller must report that the backup was
     * preserved.
     */
    private fun restoreSafDocument(documentUri: Uri, bytes: ByteArray): Boolean {
        return runCatching {
            resolver.openOutputStream(documentUri)?.use { output ->
                output.write(bytes)
                output.flush()
            } ?: return false
            WorkspaceFileRules.sha256(readDocumentBytes(documentUri, MAX_ALLOWED_TEXT_BYTES))
                .equals(WorkspaceFileRules.sha256(bytes), ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun readWorkspaceSummary(treeUri: Uri, rootId: String): WorkspaceSummary {
        val rootUri = documentUri(treeUri, rootId)
        val root = queryDocument(rootUri, treeUri)
        return WorkspaceSummary(
            treeUri = treeUri,
            rootDocumentId = rootId,
            displayName = root.name,
            canWrite = hasWorkspaceWritePermission(treeUri),
            canCreateChildren = root.canCreateChildren
        )
    }

    private fun hasWorkspaceWritePermission(treeUri: Uri): Boolean =
        resolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }

    private fun releasePersistedPermission(uri: Uri) {
        runCatching {
            val permission = resolver.persistedUriPermissions.firstOrNull { it.uri == uri }
            if (permission != null) {
                var flags = 0
                if (permission.isReadPermission) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
                if (permission.isWritePermission) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                if (flags != 0) resolver.releasePersistableUriPermission(uri, flags)
            }
        }
    }

    private fun requireExpectedTree(actual: Uri, expected: Uri?) {
        if (expected != null && actual != expected) {
            throw WorkspaceConflictException("O workspace ativo mudou durante a operação. Nenhuma alteração foi aplicada à pasta diferente.")
        }
    }

    private fun requiredTreeUri(): Uri {
        val raw = preferences.getString(KEY_TREE_URI, null)
            ?: throw WorkspaceException("Nenhuma pasta de projeto está aberta.")
        val uri = runCatching { Uri.parse(raw) }.getOrElse {
            throw WorkspaceException("A referência da pasta do projeto está inválida.", it)
        }
        if (!DocumentsContract.isTreeUri(uri)) throw WorkspaceException("A pasta de projeto salva está inválida.")
        if (resolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }) {
            throw WorkspaceException("A permissão para acessar o workspace foi revogada. Escolha a pasta novamente.")
        }
        return uri
    }

    private fun documentUri(treeUri: Uri, documentId: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    private fun queryDocument(uri: Uri, treeUri: Uri): WorkspaceEntry {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )
        resolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) throw WorkspaceException("O arquivo não existe mais ou o acesso foi revogado.")
            val id = cursor.stringOrEmpty(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                .ifBlank { DocumentsContract.getDocumentId(uri) }
            val name = cursor.stringOrFallback(DocumentsContract.Document.COLUMN_DISPLAY_NAME, "(sem nome)")
            val mime = cursor.stringOrEmpty(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val flags = cursor.longOrDefault(DocumentsContract.Document.COLUMN_FLAGS, -1L).toInt()
            val isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
            val supportsFlags = flags >= 0
            val workspaceCanWrite = hasWorkspaceWritePermission(treeUri)
            return WorkspaceEntry(
                documentId = id,
                name = name,
                mimeType = mime,
                isDirectory = isDirectory,
                sizeBytes = cursor.nullableLong(DocumentsContract.Document.COLUMN_SIZE),
                lastModifiedMillis = cursor.nullableLong(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                canWrite = workspaceCanWrite && (!supportsFlags || (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0),
                canDelete = workspaceCanWrite && (!supportsFlags || (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0),
                canRename = workspaceCanWrite && (!supportsFlags || (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0),
                canCreateChildren = isDirectory && workspaceCanWrite &&
                    (!supportsFlags || (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0)
            )
        } ?: throw WorkspaceException("Não foi possível consultar os metadados do arquivo.")
    }

    private fun ensureNameAvailable(
        treeUri: Uri,
        parentId: String,
        name: String,
        ignoredDocumentId: String? = null
    ) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            // AUD-H04: bounded scan — a provider directory with hundreds of
            // thousands of children must not block name validation forever.
            // If no duplicate is found within the cap, creation proceeds and
            // the provider itself rejects a real collision.
            var checked = 0
            while (checked < MAX_NAME_CHECK_ENTRIES && cursor.moveToNext()) {
                checked++
                if (nameIndex < 0) continue
                val currentId = if (idIndex >= 0) cursor.getString(idIndex) else null
                val currentName = cursor.getString(nameIndex)
                if (currentId != ignoredDocumentId && currentName.equals(name, ignoreCase = true)) {
                    throw WorkspaceException("Já existe um item chamado '$name' nesta pasta.")
                }
            }
        } ?: throw WorkspaceException("Não foi possível verificar os nomes desta pasta.")
    }

    private fun Cursor.stringOrEmpty(column: String): String {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getString(index).orEmpty() else ""
    }

    private fun Cursor.stringOrFallback(column: String, fallback: String): String =
        stringOrEmpty(column).ifBlank { fallback }

    private fun Cursor.nullableLong(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getLong(index) else null
    }

    private fun Cursor.longOrDefault(column: String, fallback: Long): Long {
        val index = getColumnIndex(column)
        return if (index >= 0 && !isNull(index)) getLong(index) else fallback
    }

    private data class SearchDirectory(val documentId: String, val path: String, val depth: Int)

    companion object {
        private const val TAG = "WorkspaceRepository"
        private const val MAX_SEARCH_RESULTS = 200
        private const val MAX_SEARCH_FILES = 2_500
        private const val MAX_SEARCH_DIRECTORIES = 1_500
        private const val MAX_SEARCH_ENTRIES = 12_000
        private const val MAX_SEARCH_DEPTH = 48
        private const val MAX_SEARCH_FILE_BYTES = 256 * 1024
        private const val MAX_SEARCH_TOTAL_BYTES = 24L * 1024 * 1024
        private const val MAX_SEARCH_PREVIEW_CHARS = 180
        private const val MAX_NAME_CHECK_ENTRIES = 10_000
        private val IGNORED_SEARCH_DIRECTORIES = setOf(
            ".git", ".gradle", ".idea", ".cxx", "build", "node_modules", "vendor",
            ".dart_tool", "pods", "target", "dist", "out"
        )
        private const val PREFERENCES_NAME = "nexcode_workspace"
        private const val KEY_TREE_URI = "active_tree_uri"
        private const val MAX_STAGE_DEPTH = 30
        private const val MAX_STAGE_ENTRIES = 15_000
        private const val MAX_STAGE_FILE_BYTES = 128L * 1024 * 1024
        private const val MAX_STAGE_TOTAL_BYTES = 768L * 1024 * 1024
        private val STAGE_IGNORED_DIRECTORIES = setOf(".git", ".gradle", ".idea", "build", ".cxx")
        /** Directories that only hold credentials — skipped wholesale from staging (M-06). */
        private val SENSITIVE_STAGE_DIRECTORIES = setOf(".ssh", "secrets", "credentials")
        /** Prefix of the per-refresh preview staging directories (M-06). */
        const val PREVIEW_DIR_PREFIX = "nexcode-preview-assets-"
        private const val BUILD_STAGING_DIR_NAME = "nexcode-build-staging"
        private const val SAF_BACKUP_DIR_NAME = "saf-write-backups"
        private const val CHECKPOINT_DIR_NAME = "checkpoints"
        /** Staging older than this is pruned by the expiry sweep (M-06). */
        const val STALE_STAGING_MAX_AGE_MILLIS = 24L * 60 * 60 * 1000
        const val DEFAULT_MAX_TEXT_BYTES = 2 * 1024 * 1024
        const val MAX_ALLOWED_TEXT_BYTES = 8 * 1024 * 1024

        /**
         * M-06: decides whether a workspace entry is staged. Generated
         * directories were already skipped; sensitive files are now skipped
         * too, reusing the same predicate the agent uses to keep credentials
         * out of provider context (AgentWorkspaceContextBuilder.isSensitiveFile).
         * Unsafe paths fail closed (isSensitiveFile returns true for them).
         */
        fun isExcludedFromStaging(relativePath: String, isDirectory: Boolean): Boolean {
            val name = relativePath.substringAfterLast('/')
            if (isDirectory && (name in STAGE_IGNORED_DIRECTORIES || name.lowercase() in SENSITIVE_STAGE_DIRECTORIES)) return true
            return AgentWorkspaceContextBuilder.isSensitiveFile(relativePath)
        }

        /** M-08: deterministic, filesystem-safe name for a SAF write backup. */
        fun safBackupFileName(documentId: String): String =
            "saf-${WorkspaceFileRules.sha256(documentId)}.bak"

        /**
         * M-06: deletes stale preview staging directories
         * (nexcode-preview-assets-*) under [cacheDir], keeping [except] (the
         * directory that just became current). Returns the number deleted.
         * Best-effort: a failure on one directory never aborts the rest.
         */
        fun deleteStalePreviewDirectories(cacheDir: File, except: File?): Int {
            var deleted = 0
            val keep = except?.let { runCatching { it.canonicalFile }.getOrNull() }
            val children = runCatching { cacheDir.listFiles() }.getOrNull().orEmpty()
            for (child in children) {
                if (!child.name.startsWith(PREVIEW_DIR_PREFIX)) continue
                if (keep != null && runCatching { child.canonicalFile == keep }.getOrDefault(false)) continue
                if (runCatching { child.deleteRecursively() }.getOrDefault(false)) deleted++
            }
            return deleted
        }

        /**
         * M-06: expiry sweep over the app-private staging areas. Deletes
         * preview directories, the build staging directory and SAF write
         * backups older than [maxAgeMillis], plus checkpoints older than
         * [maxAgeMillis]. Returns the number of entries removed. Only known
         * names/prefixes are touched; anything else under cacheDir/filesDir
         * is left alone.
         */
        fun purgeStaleStaging(cacheDir: File, filesDir: File, maxAgeMillis: Long): Int {
            require(maxAgeMillis > 0) { "maxAgeMillis must be positive." }
            val cutoff = System.currentTimeMillis() - maxAgeMillis
            var removed = 0
            fun deleteIfStale(dir: File): Boolean {
                if (!dir.exists()) return false
                if (dir.lastModified() >= cutoff) return false
                return runCatching { dir.deleteRecursively() }.getOrDefault(false)
            }
            runCatching { cacheDir.listFiles() }.getOrNull().orEmpty().forEach { child ->
                if (child.name.startsWith(PREVIEW_DIR_PREFIX) && deleteIfStale(child)) removed++
            }
            if (deleteIfStale(File(cacheDir, BUILD_STAGING_DIR_NAME))) removed++
            // SAF write backups: one file per document; prune stale ones and
            // drop the directory itself when it becomes empty.
            val backupDir = File(filesDir, SAF_BACKUP_DIR_NAME)
            runCatching { backupDir.listFiles() }.getOrNull().orEmpty().forEach { backup ->
                if (backup.isFile && backup.lastModified() < cutoff && runCatching { backup.delete() }.getOrDefault(false)) removed++
            }
            if (runCatching { backupDir.listFiles() }.getOrNull()?.isEmpty() == true) {
                runCatching { backupDir.delete() }
            }
            removed += runCatching {
                FileCheckpointStore(File(filesDir, CHECKPOINT_DIR_NAME)).purgeExpired(maxAgeMillis)
            }.getOrDefault(0)
            return removed
        }
    }
}

class WorkspaceException(message: String, cause: Throwable? = null) : IOException(message, cause)

class WorkspaceConflictException(message: String) : IOException(message)
