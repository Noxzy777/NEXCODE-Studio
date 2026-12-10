package com.x4r.nexcode.feature.editor

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONTokener
import com.x4r.nexcode.core.tools.SecretRedactor
import com.x4r.nexcode.ui.theme.NexcodePalette
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Local HTML preview with relative resources served from a bounded app-private staging copy.
 * Network, navigation, file access and cross-origin requests remain blocked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HtmlLivePreview(
    html: String,
    assetRoot: String?,
    assetRevision: Int,
    relativePath: String,
    isPreparingAssets: Boolean,
    assetMessage: String?,
    onRefreshAssets: () -> Unit,
    modifier: Modifier = Modifier
) {
    val consoleLines = remember { mutableStateListOf<String>() }
    var showConsole by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedHtml by remember { mutableStateOf<String?>(null) }
    var lastLoadedViewport by remember { mutableStateOf(false) }
    var lastLoadedBaseUrl by remember { mutableStateOf<String?>(null) }
    var lastLoadedAssetRevision by remember { mutableStateOf(-1) }
    // L-03: the key DOM storage was last cleared for (file + asset root).
    // Every file and every project shares the preview.invalid origin, so
    // storage must be wiped whenever either side changes — otherwise one
    // project's page reads another project's localStorage/IndexedDB.
    var lastStorageClearedFor by remember { mutableStateOf<String?>(null) }
    var desktopViewport by remember { mutableStateOf(false) }
    val currentAssetRoot by rememberUpdatedState(assetRoot)
    val baseUrl = previewBaseUrl(relativePath)

    Column(modifier = modifier.fillMaxSize().background(NexcodePalette.Background)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Button(
                onClick = {
                    lastLoadedHtml = null
                    webViewRef?.loadDataWithBaseURL(baseUrl, applyInlinePreviewPolicy(html, desktopViewport), "text/html", "UTF-8", null)
                    lastLoadedHtml = html
                    lastLoadedViewport = desktopViewport
                    lastLoadedBaseUrl = baseUrl
                    lastLoadedAssetRevision = assetRevision
                },
                modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.SurfaceRaised, contentColor = NexcodePalette.TextPrimary)
            ) { Text("ATUALIZAR", fontSize = 10.sp) }
            Button(
                onClick = { showConsole = !showConsole },
                modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.SurfaceRaised, contentColor = NexcodePalette.TextPrimary)
            ) { Text("CONSOLE (${consoleLines.size})", fontSize = 10.sp) }
            Button(
                onClick = { desktopViewport = !desktopViewport },
                modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.SurfaceRaised, contentColor = NexcodePalette.TextPrimary)
            ) { Text(if (desktopViewport) "DESKTOP" else "MOBILE", fontSize = 10.sp) }
            Button(
                onClick = onRefreshAssets,
                enabled = !isPreparingAssets,
                modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.SurfaceRaised, contentColor = NexcodePalette.TextPrimary)
            ) { Text(if (isPreparingAssets) "PREPARANDO…" else "ATUALIZAR RECURSOS", fontSize = 10.sp) }
            Button(
                onClick = { consoleLines.clear() },
                modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.SurfaceRaised, contentColor = NexcodePalette.TextPrimary)
            ) { Text("LIMPAR LOG", fontSize = 10.sp) }
            Button(
                onClick = {
                    showConsole = true
                    webViewRef?.evaluateJavascript(DOM_INSPECT_SCRIPT) { rawResult ->
                        val tree = runCatching { JSONTokener(rawResult).nextValue() as? String }.getOrNull()
                            ?: "Não foi possível ler a árvore DOM."
                        consoleLines.add("DOM — primeiros 80 elementos:")
                        consoleLines.addAll(tree.lines().filter { it.isNotBlank() }.take(80))
                        while (consoleLines.size > 100) consoleLines.removeAt(0)
                    }
                },
                modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NexcodePalette.SurfaceRaised, contentColor = NexcodePalette.TextPrimary)
            ) { Text("DOM", fontSize = 10.sp) }
        }

        if (!assetMessage.isNullOrBlank()) {
            Text(assetMessage, color = NexcodePalette.TextSecondary, fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp))
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(if (showConsole) 0.68f else 1f),
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(AndroidColor.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.setSupportMultipleWindows(false)
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.allowFileAccessFromFileURLs = false
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        settings.safeBrowsingEnabled = true
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                            val uri = request.url
                            val root = currentAssetRoot?.let { runCatching { File(it).canonicalFile }.getOrNull() }
                            if (uri.scheme == "https" && uri.host == PREVIEW_HOST && root != null) {
                                return serveStagedAsset(root, uri.encodedPath.orEmpty())
                            }
                            return blockedResponse("External network and navigation are disabled in preview")
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                            // L-02: the project's own console output is
                            // untrusted text — a page can print a secret it
                            // read from anywhere (including a staged file).
                            // Redact before it reaches the visible log.
                            val redacted = SecretRedactor.redact(message.message())
                            consoleLines.add("${message.messageLevel()}: $redacted (${message.lineNumber()})")
                            while (consoleLines.size > 100) consoleLines.removeAt(0)
                            return true
                        }
                    }
                    webViewRef = this
                    loadDataWithBaseURL(baseUrl, applyInlinePreviewPolicy(html, desktopViewport), "text/html", "UTF-8", null)
                    lastLoadedHtml = html
                    lastLoadedViewport = desktopViewport
                    lastLoadedBaseUrl = baseUrl
                    lastLoadedAssetRevision = assetRevision
                }
            },
            update = { view ->
                if (lastLoadedHtml != html || lastLoadedViewport != desktopViewport || lastLoadedBaseUrl != baseUrl || lastLoadedAssetRevision != assetRevision) {
                    // L-03: wipe DOM storage when the file or the project
                    // changed. The origin is shared, so without this the new
                    // page inherits the previous file/project's storage.
                    val storageKey = "$baseUrl|$assetRoot"
                    if (storageKey != lastStorageClearedFor) {
                        WebStorage.getInstance().deleteAllData()
                        view.clearCache(true)
                        lastStorageClearedFor = storageKey
                    }
                    view.loadDataWithBaseURL(baseUrl, applyInlinePreviewPolicy(html, desktopViewport), "text/html", "UTF-8", null)
                    lastLoadedHtml = html
                    lastLoadedViewport = desktopViewport
                    lastLoadedBaseUrl = baseUrl
                    lastLoadedAssetRevision = assetRevision
                }
            }
        )
        if (showConsole) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(0.32f).background(NexcodePalette.CodeBackground).padding(8.dp)
            ) {
                items(consoleLines) { line ->
                    Text(line, color = NexcodePalette.TextSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }

    DisposableEffect(webViewRef) {
        onDispose {
            webViewRef?.let { view ->
                view.stopLoading()
                view.destroy()
            }
            webViewRef = null
            // L-03: preview DOM storage must not survive the preview itself.
            WebStorage.getInstance().deleteAllData()
        }
    }
}

private const val PREVIEW_BASE_URL = "https://preview.invalid/"
private const val PREVIEW_HOST = "preview.invalid"

private fun previewBaseUrl(relativePath: String): String {
    val safe = relativePath.trimStart('/').split('/').filter { it.isNotBlank() && it != "." && it != ".." }
    val encoded = safe.joinToString("/") { Uri.encode(it) }
    return PREVIEW_BASE_URL + encoded
}

private fun blockedResponse(message: String) = WebResourceResponse(
    "text/plain", "UTF-8", 403, "Blocked by NEXCODE preview",
    mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(message.toByteArray())
)

private fun serveStagedAsset(root: File, requestedPath: String): WebResourceResponse {
    return try {
        val decoded = URLDecoder.decode(requestedPath.replace("+", "%2B"), StandardCharsets.UTF_8.name()).trimStart('/')
        // M-07: only servable asset extensions, never dotfiles or
        // credential files — the project's own JS must not fetch them.
        if (!PreviewAssetPolicy.isServableAsset(decoded)) {
            return WebResourceResponse("text/plain", "UTF-8", 404, "Not found", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(byteArrayOf()))
        }
        val candidate = File(root, decoded).canonicalFile
        if (!candidate.toPath().startsWith(root.toPath()) || !candidate.isFile) {
            WebResourceResponse("text/plain", "UTF-8", 404, "Not found", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(byteArrayOf()))
        } else {
            val mime = previewMimeType(candidate.extension)
            val charset = if (mime.startsWith("text/") || mime in setOf("application/javascript", "application/json", "image/svg+xml")) "UTF-8" else null
            WebResourceResponse(mime, charset, candidate.inputStream())
        }
    } catch (_: Exception) {
        blockedResponse("Invalid local resource path")
    }
}

private fun previewMimeType(extension: String): String = when (extension.lowercase()) {
    "html", "htm" -> "text/html"
    "css" -> "text/css"
    "js", "mjs" -> "application/javascript"
    "json", "map" -> "application/json"
    "txt", "md" -> "text/plain"
    "svg" -> "image/svg+xml"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "ico" -> "image/x-icon"
    "woff" -> "font/woff"
    "woff2" -> "font/woff2"
    "ttf" -> "font/ttf"
    "otf" -> "font/otf"
    "mp3" -> "audio/mpeg"
    "mp4" -> "video/mp4"
    "wasm" -> "application/wasm"
    else -> "application/octet-stream"
}

private val DOM_INSPECT_SCRIPT = """
    (function() {
      return Array.from(document.querySelectorAll('body *')).slice(0, 80).map(function(node) {
        var id = node.id ? '#' + node.id : '';
        var classes = typeof node.className === 'string' && node.className.trim()
          ? '.' + node.className.trim().split(/\s+/).join('.') : '';
        return node.tagName.toLowerCase() + id + classes;
      }).join('\n');
    })()
""".trimIndent()

/** Inline-only preview: scripts run locally; external fetches and navigation remain blocked. */
private fun applyInlinePreviewPolicy(html: String, desktopViewport: Boolean): String {
    val policy = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; " +
        "script-src 'unsafe-inline' https://preview.invalid; style-src 'unsafe-inline' https://preview.invalid; " +
        "img-src https://preview.invalid data: blob:; font-src https://preview.invalid data:; " +
        "media-src https://preview.invalid data: blob:; connect-src https://preview.invalid; frame-src 'none'; " +
        "object-src 'none'; form-action 'none'; base-uri 'none'\">"
    val viewport = if (desktopViewport) "<meta name=\"viewport\" content=\"width=1280, initial-scale=1\">"
        else "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">"
    val diagnostics = "<script>(function(){window.addEventListener('error',function(e){console.error('JS error: '+e.message+' ('+e.lineno+':'+e.colno+')')});window.addEventListener('unhandledrejection',function(e){console.error('Unhandled promise: '+String(e.reason))})})();</script>"
    val head = Regex("(?i)<head(?:\\s[^>]*)?>").find(html)
    return if (head != null) {
        html.substring(0, head.range.last + 1) + policy + viewport + diagnostics + html.substring(head.range.last + 1)
    } else {
        "<!doctype html><html><head>$policy$viewport$diagnostics</head><body>$html</body></html>"
    }
}
