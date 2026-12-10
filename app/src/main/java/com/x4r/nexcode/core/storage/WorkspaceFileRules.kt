package com.x4r.nexcode.core.storage

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object WorkspaceFileRules {
    private val textExtensions = setOf(
        "kt", "kts", "java", "xml", "json", "yaml", "yml", "toml", "properties",
        "gradle", "md", "txt", "html", "htm", "css", "js", "mjs", "ts", "tsx",
        "jsx", "py", "sh", "bash", "zsh", "c", "h", "cc", "cpp", "hpp", "rs",
        "go", "dart", "swift", "sql", "svg", "gitignore", "editorconfig", "pro",
        "bat", "cmd", "ps1", "makefile", "dockerfile", "conf", "ini", "cfg", "env",
        "mod", "sum", "lock", "gradle.kts", "cmake", "mk", "patch", "diff", "rst"
    )
    private val knownBinaryExtensions = setOf(
        "apk", "aab", "dex", "jar", "class", "so", "o", "a", "png", "jpg", "jpeg", "gif",
        "webp", "bmp", "ico", "pdf", "zip", "7z", "rar", "gz", "xz", "bz2", "db", "sqlite",
        "sqlite3", "mp3", "wav", "ogg", "mp4", "mkv", "webm", "ttf", "otf", "woff", "woff2",
        "bin", "dat", "exe", "dll", "keystore", "jks", "p12", "pfx"
    )
    private val extensionlessTextNames = setOf(
        "makefile", "dockerfile", "license", "readme", "notice", "authors", "contributors",
        "changelog", "gradlew", "gemfile", "rakefile", "procfile", "justfile", "cmakelists.txt",
        ".gitignore", ".gitattributes", ".editorconfig", ".npmrc", ".yarnrc", ".env"
    )

    fun validateName(rawName: String): String {
        val name = rawName.trim()
        require(name.isNotEmpty()) { "O nome não pode ficar vazio." }
        require(name != "." && name != "..") { "Esse nome não é permitido." }
        require(name.none { it == '/' || it == '\\' || it.isISOControl() }) {
            "Use apenas o nome do arquivo, sem caminhos ou caracteres de controle."
        }
        require(name.length <= 180) { "O nome é muito longo (máximo de 180 caracteres)." }
        return name
    }

    /** Validates a path relative to the selected workspace root. */
    fun isSafeRelativePath(rawPath: String): Boolean {
        if (rawPath.isBlank() || rawPath.startsWith('/') || rawPath.startsWith('\\')) return false
        if ('\\' in rawPath || '\u0000' in rawPath || rawPath.any { it.isISOControl() }) return false
        if (rawPath.endsWith('/') || rawPath.contains("//")) return false
        return rawPath.split('/').all { segment ->
            segment.isNotBlank() && segment != "." && segment != ".." && segment.none { it == ':' || it.isISOControl() }
        }
    }

    fun normalizeRelativePath(rawPath: String): String {
        val normalized = rawPath.trim()
        require(isSafeRelativePath(normalized)) { "Caminho relativo inseguro: $rawPath" }
        return normalized
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return bytesToHex(digest)
    }

    /** Hex-encodes raw bytes (e.g. a MessageDigest result) without re-hashing. */
    fun bytesToHex(bytes: ByteArray): String {
        val hex = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            bytes.forEach { byte ->
                val value = byte.toInt() and 0xff
                append(hex[value ushr 4])
                append(hex[value and 0x0f])
            }
        }
    }

    fun sha256(text: String): String = sha256(text.toByteArray(StandardCharsets.UTF_8))

    fun isEditableText(name: String, mimeType: String?): Boolean {
        val lower = name.lowercase()
        if (lower in extensionlessTextNames || lower.startsWith(".env.")) return true
        val extension = lower.substringAfterLast('.', missingDelimiterValue = "")
        if (extension in knownBinaryExtensions) return false
        if (extension in textExtensions) return true
        return mimeType?.startsWith("text/", ignoreCase = true) == true ||
            mimeType.equals("application/json", ignoreCase = true) ||
            mimeType.equals("application/xml", ignoreCase = true) ||
            mimeType.equals("application/x-yaml", ignoreCase = true)
    }
}

