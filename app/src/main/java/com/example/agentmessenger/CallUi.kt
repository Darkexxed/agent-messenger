package com.example.agentmessenger

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

import android.os.SystemClock
import kotlinx.coroutines.delay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class CallSymbol { Phone, HangUp, Chat, Microphone, Retry, Info, More }

@Composable
fun IncomingAgentCallScreen(name: String, onAnswer: () -> Unit, onDecline: () -> Unit) {
    val white = Color(0xFFF7FAFF)
    Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF64879E), Color(0xFF7F929B), Color(0xFF607F95))))
        .statusBarsPadding().navigationBarsPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Incoming call", color = white, fontSize = 16.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))
        Text(name, color = white, fontWeight = FontWeight.Bold, fontSize = 38.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Voice call", color = white.copy(alpha = 0.78f), fontSize = 17.sp, modifier = Modifier.padding(top = 10.dp))
        CodexAvatar(112, Modifier.padding(top = 28.dp))
        Spacer(Modifier.weight(1.3f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(80.dp).clip(CircleShape).background(Color(0xFFDE3E36))
                    .semantics { contentDescription = "Decline call" }.clickable(role = Role.Button, onClick = onDecline), contentAlignment = Alignment.Center) {
                    CallGlyph(CallSymbol.HangUp, Modifier.size(38.dp))
                }
                Text("Decline", color = white, modifier = Modifier.padding(top = 12.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(80.dp).clip(CircleShape).background(Color(0xFFBDDFF7))
                    .semantics { contentDescription = "Answer call" }.clickable(role = Role.Button, onClick = onAnswer), contentAlignment = Alignment.Center) {
                    CallGlyph(CallSymbol.Phone, Modifier.size(35.dp), Color(0xFF173247))
                }
                Text("Answer", color = white, modifier = Modifier.padding(top = 12.dp))
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** Monochrome vector artwork, independent of the phone's emoji font. */
@Composable
fun CallGlyph(symbol: CallSymbol, modifier: Modifier = Modifier, tint: Color = Color.White, muted: Boolean = false) {
    Canvas(modifier) {
        withTransform({ scale(size.width / 24f, size.height / 24f, Offset.Zero) }) {
            val stroke = Stroke(1.8f, cap = StrokeCap.Round)
            val path = Path()
            when (symbol) {
                CallSymbol.More -> {
                    listOf(5f, 12f, 19f).forEach { y -> drawCircle(tint, 1.7f, Offset(12f, y)) }
                }
                CallSymbol.Phone -> {
                    path.moveTo(6.6f, 10.8f); path.cubicTo(8.2f, 13.9f, 10.1f, 15.8f, 13.2f, 17.4f)
                    path.lineTo(15.5f, 15.1f); path.lineTo(21f, 17f); path.lineTo(21f, 20.5f)
                    path.quadraticTo(21f, 22f, 19f, 21.8f); path.cubicTo(10f, 21f, 3f, 14f, 2.2f, 5f)
                    path.quadraticTo(2f, 3f, 3.5f, 3f); path.lineTo(7f, 3f); path.lineTo(8.9f, 8.5f); path.close()
                    drawPath(path, tint)
                }
                CallSymbol.HangUp -> {
                    path.moveTo(2f, 10f); path.cubicTo(7f, 5f, 17f, 5f, 22f, 10f)
                    path.quadraticTo(23f, 11f, 22f, 13f); path.lineTo(19f, 14f)
                    path.quadraticTo(17f, 14f, 17f, 12f); path.lineTo(17f, 10.5f)
                    path.quadraticTo(12f, 9f, 7f, 10.5f); path.lineTo(7f, 12f)
                    path.quadraticTo(7f, 14f, 5f, 14f); path.lineTo(2f, 13f)
                    path.quadraticTo(1f, 11f, 2f, 10f); path.close(); drawPath(path, tint)
                }
                CallSymbol.Chat -> {
                    path.moveTo(5f, 3f); path.lineTo(19f, 3f); path.quadraticTo(21f, 3f, 21f, 5f)
                    path.lineTo(21f, 15f); path.quadraticTo(21f, 17f, 19f, 17f)
                    path.lineTo(9f, 17f); path.lineTo(3f, 21f); path.lineTo(3f, 5f)
                    path.quadraticTo(3f, 3f, 5f, 3f); drawPath(path, tint, style = stroke)
                    drawLine(tint, Offset(7f, 8f), Offset(17f, 8f), 1.8f, StrokeCap.Round)
                    drawLine(tint, Offset(7f, 12f), Offset(14f, 12f), 1.8f, StrokeCap.Round)
                }
                CallSymbol.Microphone -> {
                    drawRoundRect(tint, Offset(9f, 2f), androidx.compose.ui.geometry.Size(6f, 12f), androidx.compose.ui.geometry.CornerRadius(3f), style = stroke)
                    path.moveTo(5f, 10f); path.cubicTo(5f, 20f, 19f, 20f, 19f, 10f); drawPath(path, tint, style = stroke)
                    drawLine(tint, Offset(12f, 18f), Offset(12f, 22f), 1.8f, StrokeCap.Round)
                    drawLine(tint, Offset(8f, 22f), Offset(16f, 22f), 1.8f, StrokeCap.Round)
                    if (muted) drawLine(tint, Offset(3f, 2f), Offset(21f, 22f), 2.4f, StrokeCap.Round)
                }
                CallSymbol.Retry -> {
                    drawArc(tint, 45f, 285f, false, Offset(4f, 4f), androidx.compose.ui.geometry.Size(16f, 16f), style = stroke)
                    path.moveTo(4f, 3f); path.lineTo(4f, 9f); path.lineTo(10f, 9f); drawPath(path, tint, style = stroke)
                }
                CallSymbol.Info -> {
                    drawCircle(tint, 9f, Offset(12f, 12f), style = stroke)
                    drawCircle(tint, 1f, Offset(12f, 7f))
                    drawLine(tint, Offset(12f, 11f), Offset(12f, 17f), 1.8f, StrokeCap.Round)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentCallScreen(name: String, threadId: String? = null, onAttached: (String) -> Unit = {}, ended: Boolean = false, connectedAt: Long?, incoming: Boolean, issue: String?, muted: Boolean, ready: Boolean, busy: Boolean,
                    transcript: List<ChatLine>, onMute: () -> Unit,
                    onRetry: () -> Unit, onPermission: () -> Unit, onEnd: () -> Unit) {
    var showChat by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var elapsedSeconds by remember(connectedAt) { mutableStateOf(0L) }
    LaunchedEffect(connectedAt, ended) {
        if (ended) return@LaunchedEffect
        val started = connectedAt ?: return@LaunchedEffect
        while (true) {
            elapsedSeconds = ((SystemClock.elapsedRealtime() - started) / 1000).coerceAtLeast(0)
            delay(1000)
        }
    }
    val callStatus = if (ended) "Call ended" else if (connectedAt == null) { if (incoming) "Connecting…" else "Calling…" }
        else "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60)
    val white = Color(0xFFF7FAFF)
    val secondary = white.copy(alpha = 0.76f)
    val background = Brush.linearGradient(listOf(Color(0xFF64879E), Color(0xFF7F929B), Color(0xFF607F95)))
    Column(Modifier.fillMaxSize().background(background).statusBarsPadding().navigationBarsPadding()
        .padding(horizontal = 28.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CallGlyph(CallSymbol.Phone, Modifier.size(19.dp), secondary)
            Text(if (!ended && issue != null && connectedAt == null) "Call unavailable" else callStatus, color = white, fontSize = 16.sp)
        }
        Spacer(Modifier.weight(0.5f))
        Text(name.takeIf { it.isNotBlank() && it != "null" && it != "New conversation" } ?: "Agent",
            color = white, fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Voice call", color = secondary, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
        CodexAvatar(104, Modifier.padding(top = 24.dp))
        if (issue != null) Text(issue, color = white, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 20.dp).fillMaxWidth(), maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            CallControl("Chat", CallSymbol.Chat, enabled = !ended, onClick = { showChat = true })
            CallControl(if (muted) "Unmute" else "Mute", CallSymbol.Microphone, selected = muted,
                muted = muted, enabled = !ended && (connectedAt != null || !ready), onClick = if (ready) onMute else onPermission)
            CallControl("More", CallSymbol.More, enabled = !ended, onClick = { showDetails = true })
        }
        Spacer(Modifier.height(28.dp))
        Box(Modifier.size(76.dp).clip(CircleShape).background(Color(0xFFDE3E36))
            .semantics { contentDescription = "End call" }.clickable(role = Role.Button, enabled = !ended, onClick = onEnd), contentAlignment = Alignment.Center) {
            CallGlyph(CallSymbol.HangUp, Modifier.size(38.dp))
        }
        Spacer(Modifier.height(12.dp))
    }
    if (showChat && !ended) {
        val list = rememberLazyListState()
        LaunchedEffect(transcript.size) { if (transcript.isNotEmpty()) list.animateScrollToItem(transcript.lastIndex) }
        ModalBottomSheet(onDismissRequest = { showChat = false }, containerColor = MaterialTheme.colorScheme.surface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Call chat", color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { showChat = false }) { Text("Hide chat", color = MaterialTheme.colorScheme.primary) }
            }
            LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(0.75f).padding(horizontal = 20.dp), state = list,
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { FileSharingPanel(threadId, enabled = !ended, onAttached = onAttached) }
                if (transcript.isEmpty()) item { Text("Your spoken messages will appear here. The call continues while chat is open.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(transcript, key = { it.id }) { line ->
                    Column(Modifier.fillMaxWidth().background(if (line.role == "user") MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp)).padding(16.dp)) {
                        Text(if (line.role == "user") "You" else "Agent", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        Text(line.text, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
        }
    }
    if (showDetails && !ended) AlertDialog(onDismissRequest = { showDetails = false }, title = { Text("Call options") },
        text = { Text(issue ?: "Keep this screen open during your call. You can view messages with Chat.") },
        confirmButton = { TextButton(enabled = !busy && connectedAt != null, onClick = { showDetails = false; onRetry() }) { Text("Reconnect audio") } },
        dismissButton = { TextButton(onClick = { showDetails = false; if (!ready) onPermission() }) { Text(if (ready) "Done" else "Allow microphone") } })
}

@Composable
private fun CallControl(label: String, symbol: CallSymbol, selected: Boolean = false, muted: Boolean = false,
                        enabled: Boolean = true, onClick: () -> Unit) {
    val tint = Color.White.copy(alpha = if (enabled) 1f else 0.38f)
    Column(Modifier.width(90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(68.dp).clip(RoundedCornerShape(26.dp))
            .background(if (selected) Color.White.copy(alpha = 0.88f) else Color(0xFF263B46).copy(alpha = 0.27f))
            .semantics { contentDescription = label }.clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            CallGlyph(symbol, Modifier.size(30.dp), if (selected) Color(0xFF304D5D) else tint, muted)
        }
        Text(label, color = tint, fontSize = 14.sp, modifier = Modifier.padding(top = 9.dp))
    }
}
