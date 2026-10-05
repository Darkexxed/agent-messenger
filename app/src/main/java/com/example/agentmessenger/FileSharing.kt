package com.example.agentmessenger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@Composable
fun FileSharingPanel(threadId: String?, showFiles: Boolean = true, enabled: Boolean = true,
                     onFiles: (List<SharedFile>) -> Unit = {}, onAttached: (String) -> Unit) {
    val context = LocalContext.current
    val client = remember { BridgeClient(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val latestOnFiles by rememberUpdatedState(onFiles)
    var files by remember(threadId) { mutableStateOf(emptyList<SharedFile>()) }
    var working by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && threadId != null) scope.launch {
            working = true; issue = null
            try { val input = withContext(Dispatchers.IO) { client.uploadFile(threadId, uri) }; onAttached(input) }
            catch (error: Exception) { if (error !is CancellationException) issue = error.message }
            finally { working = false }
        }
    }
    LaunchedEffect(threadId) {
        if (threadId != null) while (isActive) {
            try { files = withContext(Dispatchers.IO) { client.sharedFiles(threadId) }; ensureActive(); latestOnFiles(files) }
            catch (error: Exception) { if (error is CancellationException) throw error }
            delay(2000)
        }
    }
    Column(Modifier.fillMaxWidth()) {
        TextButton(enabled = enabled && !working && threadId != null, onClick = { pick.launch(arrayOf("*/*")) }) {
            Text(if (working) "Sending file…" else "Attach file", color = MaterialTheme.colorScheme.primary)
        }
        issue?.let { Text(it, color = Color(0xFFFFB4AB), fontSize = 12.sp) }
        if (showFiles) files.forEach { AttachmentCard(it) }
    }
}

@Composable
fun AttachmentCard(file: SharedFile) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember(file.id) { mutableStateOf(false) }
    var status by remember(file.id) { mutableStateOf<String?>(null) }
    var working by remember(file.id) { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(file.mime)) { uri ->
        if (uri != null) scope.launch {
            working = true
            try { withContext(Dispatchers.IO) { BridgeClient(context.applicationContext).saveFile(file, uri) }; status = "Saved" }
            catch (error: Exception) { if (error !is CancellationException) status = error.message }
            finally { working = false }
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(20.dp))
        .clickable(enabled = !working) { if (previewKind(file) != null) preview = true else save.launch(file.name) }.padding(14.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(file.name.substringAfterLast('.', "FILE").uppercase().take(4), color = MaterialTheme.colorScheme.primary, fontSize = 10.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text(file.name, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text("${if (file.role == "user") "You" else "Agent"} · ${file.size / 1024} KB · ${if (working) "Saving…" else if (previewKind(file) != null) "Tap to preview" else "Tap to save"}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        status?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        TextButton(enabled = !working, onClick = { save.launch(file.name) }) { Text("Save file") }
    }
    if (preview) FilePreview(file, onClose = { preview = false }, onSave = { save.launch(file.name) })
}

@Composable
fun CallTranscriptCard(lines: List<ChatLine>) {
    var expanded by remember(lines.firstOrNull()?.callId) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(20.dp)).padding(14.dp)) {
        val time = lines.firstOrNull()?.timestamp?.takeIf { it > 0 }?.let { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(it)) }.orEmpty()
        Text("Voice call${if (time.isNotBlank()) " · $time" else ""}", color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded })
        Text(if (expanded) "Hide transcript" else "${lines.size} messages · Tap to expand", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
            modifier = Modifier.clickable { expanded = !expanded }.padding(top = 6.dp))
        if (expanded) lines.forEach { line ->
            Text(if (line.role == "user") "You" else "Agent", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
            Text(line.text, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
        }
    }
}
