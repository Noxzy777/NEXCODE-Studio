package com.x4r.nexcode.core.storage

import android.net.Uri

/** A user-selected project directory whose access is provided by Android's Storage Access Framework. */
data class WorkspaceSummary(
    val treeUri: Uri,
    val rootDocumentId: String,
    val displayName: String,
    val canWrite: Boolean,
    val canCreateChildren: Boolean
)

/** A file or directory visible inside the currently selected SAF tree. */
data class WorkspaceEntry(
    val documentId: String,
    val name: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val sizeBytes: Long?,
    val lastModifiedMillis: Long?,
    val canWrite: Boolean,
    val canDelete: Boolean,
    val canRename: Boolean,
    val canCreateChildren: Boolean
) {
    val isEditableText: Boolean
        get() = !isDirectory && WorkspaceFileRules.isEditableText(name, mimeType)
}

data class OpenWorkspaceFile(
    val documentId: String,
    val name: String,
    val mimeType: String,
    val content: String,
    val savedContent: String,
    val contentSha256: String,
    val canWrite: Boolean,
    val lastModifiedMillis: Long?,
    val sizeBytes: Long?,
    val relativePath: String? = null
)


data class WorkspaceSearchMatch(
    val entry: WorkspaceEntry,
    val parentDocumentId: String,
    val relativePath: String,
    val lineNumber: Int?,
    val preview: String?,
    val isFilenameMatch: Boolean
)

data class WorkspaceSearchReport(
    val matches: List<WorkspaceSearchMatch>,
    val scannedFiles: Int,
    val skippedLargeOrUnsupportedFiles: Int,
    val isTruncated: Boolean
)
