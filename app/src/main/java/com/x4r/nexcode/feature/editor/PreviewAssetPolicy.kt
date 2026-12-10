package com.x4r.nexcode.feature.editor

import com.x4r.nexcode.core.agent.AgentWorkspaceContextBuilder

/**
 * M-07: the allowlist of what the preview may serve to the project's own
 * JavaScript. Only real web assets are servable; dotfiles and credential
 * files (.env, keys, configs) are never served, even if they were staged.
 * The check runs on the decoded request path, per segment, so encoded
 * dotfiles (".%65nv") do not slip through. Anything not on the list gets a
 * 404, exactly like a missing file.
 *
 * Kept in its own file (no Compose dependency) so the policy is unit-testable
 * in isolation — see PreviewAssetPolicyTest.
 */
internal object PreviewAssetPolicy {
    private val servableExtensions = setOf(
        "html", "htm", "css", "js", "mjs", "json", "map", "txt", "md",
        "svg", "png", "jpg", "jpeg", "gif", "webp", "ico",
        "woff", "woff2", "ttf", "otf", "mp3", "mp4", "wasm"
    )

    fun isServableAsset(relativePath: String): Boolean {
        if (relativePath.isBlank()) return false
        val segments = relativePath.trimStart('/').split('/')
        // No dotfiles, no dot-directories, no traversal — at any depth.
        if (segments.any { it.isBlank() || it == "." || it == ".." || it.startsWith(".") }) return false
        val name = segments.last()
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension !in servableExtensions) return false
        // Defense in depth: a credential file that somehow reached staging
        // (e.g. staged before the M-06 filter existed) is still never served.
        // This is what makes "never .env / credentials" hold even for a
        // .json credential file, which the extension list alone would allow.
        return !AgentWorkspaceContextBuilder.isSensitiveFile(relativePath)
    }
}
