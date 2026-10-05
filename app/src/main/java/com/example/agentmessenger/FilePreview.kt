package com.example.agentmessenger

import android.graphics.BitmapFactory
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun previewKind(file: SharedFile): String? {
    val extension = file.name.substringAfterLast('.', "").lowercase()
    val mime = file.mime.substringBefore(';').lowercase()
    return when {
        extension in setOf("html", "htm") || mime == "text/html" -> "html"
        mime.startsWith("image/") && mime != "image/svg+xml" || extension in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif") -> "image"
        mime.startsWith("text/") || mime in setOf("application/json", "application/xml", "image/svg+xml") ||
            extension in setOf("txt", "md", "json", "csv", "xml", "log", "js", "css", "kt", "py", "yaml", "yml", "svg") -> "text"
        else -> null
    }
}

private fun decodeText(bytes: ByteArray): String = when {
    bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
    bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF")
    else -> String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
}

@Composable
internal fun FilePreview(file: SharedFile, onClose: () -> Unit, onSave: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val kind = remember(file.id) { previewKind(file) }
    var bytes by remember(file.id) { mutableStateOf<ByteArray?>(null) }
    var error by remember(file.id) { mutableStateOf<String?>(null) }
    var attempt by remember(file.id) { mutableIntStateOf(0) }
    LaunchedEffect(file.id, attempt) {
        error = null
        try { bytes = withContext(Dispatchers.IO) { BridgeClient(context).previewFile(file) } }
        catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = failure.message ?: "Could not open this file."
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text("Close") }
                    Text(file.name, modifier = Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onSave) { Text("Save") }
                }
                HorizontalDivider()
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        error != null -> Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(error!!, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = { attempt++ }) { Text("Try again") }
                        }
                        bytes == null -> CircularProgressIndicator()
                        kind == "image" -> PreviewImage(bytes!!)
                        kind == "html" -> PreviewHtml(bytes!!)
                        else -> {
                            val content = remember(bytes) { decodeText(bytes!!.take(1024 * 1024).toByteArray()) }
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                                if (bytes!!.size > 1024 * 1024) Text("Showing the first 1 MB. Save the file to read it all.", color = MaterialTheme.colorScheme.primary)
                                SelectionContainer { Text(content, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewImage(bytes: ByteArray) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, bytes) {
        value = withContext(Dispatchers.Default) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val options = BitmapFactory.Options()
            while (bounds.outWidth / options.inSampleSize > 2048 || bounds.outHeight / options.inSampleSize > 2048) options.inSampleSize *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var x by remember { mutableFloatStateOf(0f) }
    var y by remember { mutableFloatStateOf(0f) }
    bitmap?.let {
        Image(it.asImageBitmap(), contentDescription = "File preview",
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    x = if (scale == 1f) 0f else (x + pan.x).coerceIn(-size.width * scale / 2, size.width * scale / 2)
                    y = if (scale == 1f) 0f else (y + pan.y).coerceIn(-size.height * scale / 2, size.height * scale / 2)
                }
            }.graphicsLayer(scaleX = scale, scaleY = scale, translationX = x, translationY = y))
    } ?: Text("Opening image… If this format is unsupported, save it to open in another app.", modifier = Modifier.padding(24.dp))
}

@Composable
private fun PreviewHtml(bytes: ByteArray) {
    val html = remember(bytes) { decodeText(bytes) }
    var view by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose { view?.apply { stopLoading(); loadUrl("about:blank"); destroy() }; view = null }
    }
    Column(Modifier.fillMaxSize()) {
        Text("Local page preview • external resources are disabled", style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { context ->
            WebView(context).apply {
                view = this
                settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    domStorageEnabled = false
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean = true
                }
                loadDataWithBaseURL("https://preview.invalid/", html, "text/html", "UTF-8", null)
            }
        })
    }
}