package com.example.agentmessenger

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agentmessenger.ui.theme.AgentMessengerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val Canvas: Color @Composable get() = MaterialTheme.colorScheme.background
private val Panel: Color @Composable get() = MaterialTheme.colorScheme.surface
private val PanelRaised: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary
private val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val MainText: Color @Composable get() = MaterialTheme.colorScheme.onSurface
private val UserBubble: Color @Composable get() = MaterialTheme.colorScheme.secondaryContainer

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent { AgentMessengerTheme { AgentMessengerApp(BridgeClient(this), resumeTick) } }
    }
    override fun onResume() { super.onResume(); resumeTick++ }
}

@Composable
private fun AgentMessengerApp(client: BridgeClient, resumeTick: Int = 0) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val lightBars = MaterialTheme.colorScheme.background.red > 0.5f
    androidx.compose.runtime.SideEffect {
        androidx.core.view.WindowCompat.getInsetsController((context as android.app.Activity).window, view).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
    val scope = rememberCoroutineScope()
    val conversations = remember { mutableStateListOf<Conversation>() }
    val messages = remember { mutableStateListOf<ChatLine>() }
    val approvals = remember { mutableStateListOf<JSONObject>() }
    var current by remember { mutableStateOf<Conversation?>(null) }
    var screen by remember { mutableStateOf("contacts") }
    var settingsReturnScreen by remember { mutableStateOf("contacts") }
    var chatReturnScreen by remember { mutableStateOf("contact") }
    var paired by remember { mutableStateOf(client.isPaired()) }
    var signedIn by remember { mutableStateOf(false) }
    var accountEmail by remember { mutableStateOf<String?>(null) }
    var includeArchived by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var addressDraft by remember { mutableStateOf(client.baseAddress()) }
    var pairingCode by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Conversation?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var receiveCalls by remember { mutableStateOf(client.incomingCallsEnabled()) }
    fun alertsAllowed(): Boolean {
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            manager.areNotificationsEnabled() && manager.getNotificationChannel("agent_calls")?.importance != android.app.NotificationManager.IMPORTANCE_NONE
    }
    var callAlertsAllowed by remember { mutableStateOf(alertsAllowed()) }
    var lockScreenCallsAllowed by remember { mutableStateOf(context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()) }
    fun enableIncomingCalls() {
        client.setIncomingCallsEnabled(true)
        receiveCalls = true
        context.startForegroundService(Intent(context, IncomingCallService::class.java))
    }
    val notificationsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        callAlertsAllowed = alertsAllowed()
        lockScreenCallsAllowed = context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
        if (granted) enableIncomingCalls() else error = "Allow notifications to receive agent calls."
    }
    LaunchedEffect(paired, receiveCalls, callAlertsAllowed) {
        if (paired && receiveCalls && callAlertsAllowed) enableIncomingCalls()
    }
    var model by remember { mutableStateOf(client.selectedModel()) }
    var effort by remember { mutableStateOf(client.selectedEffort()) }
    var modelOptions by remember { mutableStateOf<List<ModelOption>>(emptyList()) }
    var modelsLoading by remember { mutableStateOf(false) }
    LaunchedEffect(screen, signedIn, paired) {
        if (screen == "settings" && signedIn && paired) {
            modelsLoading = true
            try {
                modelOptions = withContext(Dispatchers.IO) { client.models() }
            } catch (problem: Throwable) { error = problem.message }
            finally { modelsLoading = false }
        }
    }

    fun reportError(problem: Throwable) { error = problem.message ?: "Something went wrong." }

    fun refreshStatus() {
        if (!paired) return
        scope.launch {
            try {
                val status = withContext(Dispatchers.IO) { client.status() }
                signedIn = status.signedIn
                accountEmail = status.email
            } catch (problem: Throwable) { reportError(problem) }
        }
    }

    fun refreshThreads() {
        if (!paired || !signedIn) return
        loading = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { client.conversations(includeArchived) }
                conversations.clear()
                conversations.addAll(result)
                current?.let { selected -> result.firstOrNull { it.id == selected.id }?.let { current = it } }
                error = null
            } catch (problem: Throwable) { reportError(problem) }
            finally { loading = false }
        }
    }

    fun openConversation(conversation: Conversation) {
        chatReturnScreen = screen
        current = conversation
        screen = "chat"
        loading = true
        messages.clear()
        scope.launch {
            try {
                val history = withContext(Dispatchers.IO) { client.history(conversation.id) }
                if (current?.id == conversation.id && screen == "chat") {
                    val merged = (history + messages.toList()).distinctBy { it.id }
                    messages.clear()
                    messages.addAll(merged)
                    error = null
                }
            } catch (problem: Throwable) { reportError(problem) }
            finally { loading = false }
        }
    }

    fun newConversation() {
        val returnScreen = screen
        loading = true
        scope.launch {
            try {
                val conversation = withContext(Dispatchers.IO) { client.createConversation() }
                conversations.add(0, conversation)
                messages.clear()
                current = conversation
                chatReturnScreen = returnScreen
                screen = "chat"
                error = null
            } catch (problem: Throwable) { reportError(problem) }
            finally { loading = false }
        }
    }

    fun sendMessage(attachmentInput: String? = null) {
        val selected = current ?: return
        val text = attachmentInput ?: draft.trim()
        if (text.isEmpty() || sending) return
        if (attachmentInput == null) draft = ""
        if (attachmentInput == null) messages.add(ChatLine("local-${System.nanoTime()}", "user", text))
        sending = true
        error = null
        scope.launch {
            try {
                var streamedItems = false
                val reply = client.sendStreaming(selected.id, text) { event ->
                    if (event.optString("type") == "item") withContext(Dispatchers.Main) {
                        streamedItems = true
                        val id = "agent-${event.getString("itemId") }"
                        val line = ChatLine(id, "assistant", event.optString("text"))
                        val index = messages.indexOfFirst { it.id == id }
                        if (index >= 0) messages[index] = line else if (line.text.isNotBlank()) messages.add(line)
                    }
                }
                if (reply.threadId != selected.id || reply.title != null) {
                    val replacement = selected.copy(id = reply.threadId, title = reply.title ?: selected.title)
                    if (current?.id == selected.id) current = replacement
                    val oldIndex = conversations.indexOfFirst { it.id == selected.id }
                    if (oldIndex >= 0) conversations.removeAt(oldIndex)
                    conversations.add(0, replacement)
                }
                if (!streamedItems && reply.text.isNotBlank()) messages.add(ChatLine("agent-${System.nanoTime()}", "assistant", reply.text))
                refreshThreads()
            } catch (problem: Throwable) { reportError(problem) }
            finally { sending = false }
        }
    }

    LaunchedEffect(resumeTick) {
        receiveCalls = client.incomingCallsEnabled()
        callAlertsAllowed = alertsAllowed()
        lockScreenCallsAllowed = context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
        if (paired && signedIn) {
            refreshThreads()
            val selected = current
            if (screen == "chat" && selected != null && !sending) {
                try {
                    val history = withContext(Dispatchers.IO) { client.history(selected.id) }
                    if (current?.id == selected.id && !sending) { messages.clear(); messages.addAll(history) }
                } catch (problem: Exception) { reportError(problem) }
            }
        }
    }

    LaunchedEffect(paired) { if (paired) refreshStatus() }
    LaunchedEffect(includeArchived, signedIn, paired) { if (paired && signedIn) refreshThreads() }
    LaunchedEffect(screen, current?.id, paired) {
        if (screen == "chat" && current != null && paired) {
            while (true) {
                try {
                    val waiting = withContext(Dispatchers.IO) { client.pendingApprovals() }
                    approvals.clear()
                    approvals.addAll(waiting)
                } catch (_: Throwable) { }
                delay(1800)
            }
        } else approvals.clear()
    }
    LaunchedEffect(screen, paired, signedIn) {
        if (screen == "settings" && paired && !signedIn) {
            for (attempt in 0 until 90) {
                delay(2000)
                try {
                    val status = withContext(Dispatchers.IO) { client.status() }
                    signedIn = status.signedIn
                    accountEmail = status.email
                    if (status.signedIn) { info = "ChatGPT plan connected."; error = null; break }
                } catch (_: Throwable) { }
            }
        }
    }

    fun openSettings() {
        settingsReturnScreen = screen
        screen = "settings"
    }

    fun goBack() {
        when (screen) {
            "settings" -> screen = settingsReturnScreen
            "chat" -> { current = null; screen = chatReturnScreen; refreshThreads() }
            "chats" -> screen = "contact"
            "contact" -> screen = "contacts"
        }
        info = null
        error = null
    }
    BackHandler(enabled = screen != "contacts" && renameTarget == null) { goBack() }
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!renaming) renameTarget = null },
            title = { Text("Rename conversation") },
            text = { OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it.take(120) }, label = { Text("Conversation name") }, singleLine = true, enabled = !renaming) },
            confirmButton = { TextButton(enabled = !renaming && renameDraft.isNotBlank(), onClick = {
                renaming = true
                scope.launch {
                    try {
                        val name = renameDraft.trim()
                        withContext(Dispatchers.IO) { client.renameConversation(target.id, name) }
                        if (current?.id == target.id) current = current?.copy(title = name)
                        val index = conversations.indexOfFirst { it.id == target.id }
                        if (index >= 0) conversations[index] = conversations[index].copy(title = name)
                        renameTarget = null
                        error = null
                    } catch (problem: Throwable) { renameTarget = null; reportError(problem) }
                    finally { renaming = false }
                }
            }) { Text(if (renaming) "Saving…" else "Save") } },
            dismissButton = { TextButton(enabled = !renaming, onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }
    Column(Modifier.fillMaxSize().background(Canvas).statusBarsPadding().navigationBarsPadding().imePadding()) {
        AnimatedContent(
            targetState = screen,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 12 }) togetherWith
                    (fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { -it / 12 })
            },
            label = "screen transition",
        ) { targetScreen ->
        Column(Modifier.fillMaxSize()) {
        when (targetScreen) {
            "settings" -> SettingsScreen(
                receiveCalls = receiveCalls,
                callAlertsAllowed = callAlertsAllowed,
                lockScreenCallsAllowed = lockScreenCallsAllowed,
                onReceiveCalls = {
                    if (receiveCalls) {
                        client.setIncomingCallsEnabled(false); receiveCalls = false
                        context.stopService(Intent(context, IncomingCallService::class.java))
                    } else if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) enableIncomingCalls()
                    else notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                model = model, effort = effort, modelOptions = modelOptions, modelsLoading = modelsLoading,
                onModel = { choice ->
                    model = choice.id
                    if (effort !in choice.efforts) effort = choice.defaultEffort
                    client.saveInferenceSettings(model, effort)
                },
                onEffort = { effort = it; client.saveInferenceSettings(model, effort) },
                paired = paired,
                signedIn = signedIn,
                email = accountEmail,
                address = addressDraft,
                code = pairingCode,
                info = info,
                error = error,
                onAddress = { addressDraft = it },
                onCode = { pairingCode = it },
                onBack = ::goBack,
                onPair = {
                    loading = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { client.pair(addressDraft, pairingCode) }
                            paired = true
                            pairingCode = ""
                            addressDraft = client.baseAddress()
                            info = "Phone paired with the PC bridge."
                        } catch (problem: Throwable) { reportError(problem) }
                        finally { loading = false }
                    }
                },
                onReplacePairing = {
                    client.clearPairing()
                    client.setIncomingCallsEnabled(false); receiveCalls = false
                    context.stopService(Intent(context, IncomingCallService::class.java))
                    paired = false
                    signedIn = false
                    accountEmail = null
                    info = "Enter the new pairing code printed by the PC bridge."
                    error = null
                },
                onSignIn = {
                    loading = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { client.startSignIn() }
                            info = "Finish Continue with ChatGPT in the browser that opened on your PC."
                        } catch (problem: Throwable) { reportError(problem) }
                        finally { loading = false }
                    }
                },
                loading = loading,
            )
            "chat" -> {
                ChatHeader(
                    title = current?.title ?: "Conversation",
                    connection = if (signedIn) "ChatGPT plan connected" else "Sign-in needed",
                    onBack = ::goBack,
                    onRename = { current?.let { renameTarget = it; renameDraft = it.title } },
                    onCall = { current?.let { selected -> context.startActivity(Intent(context, VoiceCallActivity::class.java).putExtra("thread_id", selected.id).putExtra("name", "Agent")) } },
                    onSettings = ::openSettings,
                )
                if (error != null) ErrorBanner(error!!)
                if (loading && messages.isEmpty()) LoadingLine("Loading conversation…")
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Text("CONVERSATION", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.5.sp, modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp), textAlign = TextAlign.Center)
                    }
                    val seenCalls = mutableSetOf<String>()
                    val timeline = messages.distinctBy { it.id }.filter { it.file != null || it.callId == null || seenCalls.add(it.callId) }
                    items(timeline, key = { it.id }) { line ->
                        if (line.file != null) AttachmentCard(line.file)
                        else if (line.callId != null) CallTranscriptCard(messages.filter { it.callId == line.callId && it.file == null })
                        else MessageBubble(line)
                    }
                    if (sending) item { LoadingLine("Agent is replying…") }
                    item { Spacer(Modifier.height(8.dp)) }
                }
                approvals.firstOrNull()?.let { approval -> ApprovalCard(
                    approval = approval,
                    onDecision = { decision ->
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.decideApproval(approval.optString("id"), decision) }
                                approvals.remove(approval)
                            } catch (problem: Throwable) { reportError(problem) }
                        }
                    }
                ) }
                if (error != null) ErrorBanner(error!!)
                val displayedThreadId = current?.id
                FileSharingPanel(displayedThreadId, showFiles = false, enabled = !sending,
                    onFiles = { files ->
                        if (current?.id == displayedThreadId && screen == "chat") files.forEach { file ->
                            val line = ChatLine("file-${file.id}", file.role, "", timestamp = file.timestamp, file = file)
                            val index = messages.indexOfFirst { it.id == line.id || it.file?.id == file.id }
                            if (index >= 0) messages[index] = line else messages.add(line)
                        }
                    }, onAttached = { sendMessage(it) })
                Composer(value = draft, enabled = !sending, onValueChange = { draft = it }, onSend = { sendMessage() })
            }
            "contacts" -> {
                ContactsHeader(::openSettings)
                if (error != null) ErrorBanner(error!!)
                Text("CONTACTS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp, modifier = Modifier.padding(start = 22.dp, top = 24.dp, bottom = 12.dp))
                CodexContactRow(connected = paired && signedIn, onClick = { screen = "contact" })
            }
            "contact" -> {
                CodexContactScreen(
                    connected = paired && signedIn,
                    busy = loading || sending,
                    latest = conversations.firstOrNull { !it.archived },
                    error = error,
                    onBack = ::goBack,
                    onSettings = ::openSettings,
                    onCall = {
                        context.startActivity(Intent(context, VoiceCallActivity::class.java).putExtra("name", "Agent"))
                    },
                    onNew = ::newConversation,
                    onContinue = ::openConversation,
                    onConversations = { screen = "chats"; refreshThreads() },
                )
            }
            "chats" -> {
                ChatListHeader(
                    connected = paired && signedIn,
                    includeArchived = includeArchived,
                    onSettings = ::openSettings,
                    onBack = ::goBack,
                    onToggleArchived = { includeArchived = !includeArchived },
                    onNew = ::newConversation,
                )
                if (error != null) ErrorBanner(error!!)
                when {
                    !paired -> EmptyState("Pair this phone", "Connect to the PC bridge from Settings to reach Codex over Tailscale.", "Open Settings", ::openSettings)
                    !signedIn -> EmptyState("Connect your ChatGPT plan", "Sign in with ChatGPT to use your subscription and load Codex conversations stored on this PC.", "Open Settings", ::openSettings)
                    loading && conversations.isEmpty() -> LoadingLine("Loading PC conversations…")
                    conversations.isEmpty() -> EmptyState("No conversations yet", "Start a new conversation with Codex on your PC.", "New conversation", ::newConversation)
                    else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(conversations, key = { it.id }) { conversation -> ConversationRow(conversation, ::openConversation) }
                    }
                }
            }
        }
        }
        }
    }
}

@Composable
private fun ContactsHeader(onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 26.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Agent Messenger", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
            Text("Your space", color = MainText, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Text("A conversation away.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        }
        HeaderAction("⚙", "Settings", onSettings)
    }
}

@Composable
private fun CodexContactRow(connected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
        .clip(RoundedCornerShape(28.dp)).background(Panel).border(1.dp, PanelRaised, RoundedCornerShape(28.dp))
        .semantics { contentDescription = "Open Agent contact" }.clickable(onClick = onClick)
        .padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            CodexAvatar(68)
            Box(Modifier.align(Alignment.BottomEnd).size(16.dp).background(Canvas, CircleShape).padding(3.dp)
                .background(if (connected) Accent else Muted, CircleShape))
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text("Agent", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
            Text("Message or make a call", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Text(if (connected) "Connected" else "Set up connection", color = if (connected) Accent else Muted,
                fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp))
        }
        UiGlyph("chevron", Modifier.size(20.dp), Muted)
    }
}

@Composable
private fun CodexContactScreen(
    connected: Boolean, busy: Boolean, latest: Conversation?, error: String?,
    onBack: () -> Unit, onSettings: () -> Unit, onCall: () -> Unit, onNew: () -> Unit,
    onContinue: (Conversation) -> Unit, onConversations: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderAction("‹", "Back to contacts", onBack, 25)
        Text("Contact", color = MainText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 12.dp))
        HeaderAction("⚙", "Settings", onSettings)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.background(Panel, CircleShape).padding(12.dp)) { CodexAvatar(104) }
        Text("Agent", color = MainText, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Text("Messages, calls, and everything in between", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
        Text(if (connected) "Connected to your ChatGPT plan" else "Set up your connection in Settings",
            color = if (connected) Accent else Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp, bottom = 26.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onCall, enabled = connected, modifier = Modifier.weight(1f).height(58.dp),
                shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = com.example.agentmessenger.ui.theme.LocalPaleAccent.current, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) {
                CallGlyph(CallSymbol.Phone, Modifier.size(20.dp), if (connected) MaterialTheme.colorScheme.onSecondaryContainer else Muted)
                Spacer(Modifier.width(10.dp))
                Text("Call", fontWeight = FontWeight.SemiBold)
            }
            Button(onClick = onNew, enabled = connected, modifier = Modifier.weight(1f).height(58.dp),
                shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = MainText)) {
                CallGlyph(CallSymbol.Chat, Modifier.size(20.dp), if (connected && !busy) MainText else Muted)
                Spacer(Modifier.width(10.dp))
                Text("New chat", fontWeight = FontWeight.SemiBold)
            }
        }
        if (!connected) TextButton(onClick = onSettings) { Text("Open Settings", color = Accent) }
        if (error != null) ErrorBanner(error)
        if (busy) LoadingLine("Working…")
        Spacer(Modifier.height(30.dp))
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(20.dp)).clickable(onClick = onConversations).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Conversations", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Browse recent and archived chats", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Text("›", color = Accent, fontSize = 26.sp)
            }
        }
        latest?.let { conversation ->
            Text("CONTINUE CHATTING", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 10.dp))
            ConversationRow(conversation, onContinue)
        }
    }
}

@Composable
private fun ChatListHeader(connected: Boolean, includeArchived: Boolean, onSettings: () -> Unit, onBack: () -> Unit, onToggleArchived: () -> Unit, onNew: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderAction("‹", "Back to Agent", onBack, 25)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Conversations", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Text(if (connected) "PC connected · ChatGPT plan" else "Set up your PC connection", color = Muted, fontSize = 12.sp)
        }
        HeaderAction("+", "New conversation", onNew)
        Spacer(Modifier.width(8.dp))
        HeaderAction("⚙", "Settings", onSettings)
    }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 19.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (includeArchived) "ALL CONVERSATIONS" else "RECENT CONVERSATIONS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onToggleArchived) { Text(if (includeArchived) "Recent only" else "Include archived", color = Accent, fontSize = 12.sp) }
    }
}

@Composable
private fun ChatHeader(title: String, connection: String, onBack: () -> Unit, onSettings: () -> Unit, onRename: () -> Unit, onCall: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderAction("‹", "Back to conversations", onBack, 25)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("$title ✎", modifier = Modifier.clickable(onClick = onRename), color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(if (connection.startsWith("ChatGPT")) Accent else Color(0xFFF2B96B), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(connection, color = Muted, fontSize = 11.sp)
            }
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(PanelRaised)
            .semantics { contentDescription = "Start voice call" }
            .clickable(onClick = onCall), contentAlignment = Alignment.Center) {
            CallGlyph(CallSymbol.Phone, Modifier.size(19.dp), MainText)
        }
        Spacer(Modifier.width(6.dp))
        HeaderAction("⚙", "Settings", onSettings)
    }
}

@Composable
private fun HeaderAction(label: String, description: String, action: () -> Unit, fontSize: Int = 18) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(PanelRaised)
        .semantics { contentDescription = description }.clickable(onClick = action), contentAlignment = Alignment.Center) {
        when (label) {
            "⚙" -> UiGlyph("settings", Modifier.size(22.dp), MainText)
            "‹" -> UiGlyph("back", Modifier.size(22.dp), MainText)
            "+" -> UiGlyph("add", Modifier.size(22.dp), MainText)
            else -> Text(label, color = MainText, fontSize = fontSize.sp)
        }
    }
}

@Composable
private fun ConversationRow(conversation: Conversation, onClick: (Conversation) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(20.dp))
        .background(Panel).clickable(onClick = { onClick(conversation) }).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(conversation.title, color = MainText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (conversation.preview.isNotBlank()) Text(conversation.preview, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
            if (conversation.archived) Text("ARCHIVED", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        }
        if (conversation.updatedAt > 0) Text(
            java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(conversation.updatedAt * 1000)),
            color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun EmptyState(title: String, detail: String, actionLabel: String, action: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = MainText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(detail, color = Muted, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 18.dp))
        Button(onClick = action, colors = ButtonDefaults.buttonColors(containerColor = com.example.agentmessenger.ui.theme.LocalPaleAccent.current, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) { Text(actionLabel, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun SettingsScreen(
    receiveCalls: Boolean, callAlertsAllowed: Boolean, lockScreenCallsAllowed: Boolean, onReceiveCalls: () -> Unit,
    model: String, effort: String, modelOptions: List<ModelOption>, modelsLoading: Boolean,
    onModel: (ModelOption) -> Unit, onEffort: (String) -> Unit,
    paired: Boolean, signedIn: Boolean, email: String?, address: String, code: String,
    info: String?, error: String?, onAddress: (String) -> Unit, onCode: (String) -> Unit,
    onBack: () -> Unit, onPair: () -> Unit, onReplacePairing: () -> Unit, onSignIn: () -> Unit, loading: Boolean,
) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderAction("‹", "Back", onBack, 25)
        Spacer(Modifier.width(10.dp))
        Text("Settings", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Make it yours", color = MainText, fontWeight = FontWeight.Bold, fontSize = 28.sp)
        val appearance = remember { com.example.agentmessenger.ui.theme.appearancePreferences(context) }
        var darkMode by remember { mutableStateOf(appearance.getBoolean("dark_mode", true)) }
        Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Appearance", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(if (darkMode) "Dark mode" else "Light mode", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp))
            }
            androidx.compose.material3.Switch(checked = darkMode, onCheckedChange = {
                darkMode = it; appearance.edit().putBoolean("dark_mode", it).apply()
            })
        }
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Conversation & voice", color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text("Saved automatically. Applies to the next message in chats and voice calls.", color = Muted, fontSize = 13.sp)
        Text("Voice calls", color = MainText, fontWeight = FontWeight.SemiBold)
        val callClient = remember { BridgeClient(context) }
        var fastCalls by remember { mutableStateOf(callClient.fastCallsEnabled()) }
        var callProcessingChoice by remember { mutableStateOf(callClient.callProcessingChoice()) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Quick call replies", color = MainText)
                Text("Uses the lowest supported reasoning effort in calls. Turn off to use your chosen effort.", color = Muted, fontSize = 12.sp)
            }
            androidx.compose.material3.Switch(checked = fastCalls, onCheckedChange = {
                fastCalls = it; callClient.setFastCallsEnabled(it)
            })
        }
        val fastProcessingModels = modelOptions.filter { it.fastCallTier != null }
        val processingChoices = listOf("" to "Selected model · Standard") +
            modelOptions.map { "standard:${it.id}" to "${it.label} · Standard" } +
            fastProcessingModels.map { "fast:${it.id}" to "${it.label} · Fast" }
        val savedProcessingLabel = callProcessingChoice.substringAfter(':') + if (callProcessingChoice.startsWith("fast:")) " · Fast" else " · Standard"
        SettingsPicker("Call processing", processingChoices.firstOrNull { it.first == callProcessingChoice }?.second ?: savedProcessingLabel,
            processingChoices, !modelsLoading) { choice ->
            callProcessingChoice = choice; callClient.saveCallProcessingChoice(choice)
        }
        Text("Choose a model and processing speed for calls. Fast processing consumes more of your ChatGPT plan allowance. All options use your subscription.", color = Muted, fontSize = 12.sp)
        VoiceSettingsPanel(callClient)
        Text("Use the call button in a chat. Android handles speech recognition and spoken replies. Enable incoming calls to let your PC agent ring this phone.", color = Muted, fontSize = 13.sp)
        TextButton(onClick = onReceiveCalls, enabled = paired) { Text(if (receiveCalls) "Disable incoming calls" else "Enable incoming calls", color = Accent) }
        if (receiveCalls && !callAlertsAllowed) {
            Text("Incoming calls are enabled, but Android is blocking call notifications. Allow app notifications and the Incoming agent calls category.", color = Color(0xFFFFB4AB), fontSize = 12.sp)
            TextButton(onClick = {
                context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Allow incoming call alerts", color = Accent) }
        }
        TextButton(enabled = receiveCalls, onClick = {
            context.startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, "call_listener"))
        }) { Text("Hide connection notification", color = Accent) }
        Text("Turn off the Agent call connection category in Android settings to hide the status notification. Keep Incoming agent calls enabled to receive calls.", color = Muted, fontSize = 12.sp)
        Text(if (lockScreenCallsAllowed) "Lock-screen call display is allowed." else "Allow full-screen calls to answer from the lock screen.", color = Muted, fontSize = 12.sp)
        TextButton(onClick = {
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                android.net.Uri.parse("package:${context.packageName}")))
        }) { Text("Lock-screen call settings", color = Accent) }
        val selected = modelOptions.firstOrNull { it.id == model }
        SettingsPicker("Model", selected?.label ?: model, modelOptions.map { it.id to it.label }, !modelsLoading && modelOptions.isNotEmpty()) { id ->
            modelOptions.firstOrNull { it.id == id }?.let(onModel)
        }
        SettingsPicker("Reasoning effort", effort, (selected?.efforts ?: emptyList()).map { it to it }, selected != null, onEffort)
        if (modelsLoading) Text("Loading models…", color = Muted, fontSize = 12.sp)
        if (!signedIn) Text("Connect your ChatGPT plan to load model choices.", color = Muted, fontSize = 12.sp)
        }
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connection", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text("Run the AgentMessenger bridge on your PC while you use the app. It binds only to the PC’s Tailscale address.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        if (!paired) {
            LabeledInput("PC Tailscale address", address, "http://100.x.x.x:8765", onAddress)
            LabeledInput("One-time pairing code", code, "Enter the code shown in the PC bridge window", onCode)
            Button(onClick = onPair, enabled = !loading && address.isNotBlank() && code.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = com.example.agentmessenger.ui.theme.LocalPaleAccent.current, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) {
                Text(if (loading) "Pairing…" else "Pair this phone", fontWeight = FontWeight.SemiBold)
            }
        } else {
            InfoPanel("Paired to ${address.ifBlank { "the PC" }}", "The phone’s bridge token is stored encrypted with Android Keystore.")
            TextButton(onClick = onReplacePairing) { Text("Re-pair this phone", color = Accent) }
        }
        }
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ChatGPT subscription", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(top = 7.dp))
        Text("AgentMessenger uses Sign in with ChatGPT and Codex app-server. It does not use an API key.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        if (signedIn) {
            InfoPanel("Connected to your ChatGPT plan", email ?: "Codex conversations saved on this PC are available in Chats.")
        } else {
            Button(onClick = onSignIn, enabled = paired && !loading, colors = ButtonDefaults.buttonColors(containerColor = com.example.agentmessenger.ui.theme.LocalPaleAccent.current, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) {
                Text(if (loading) "Opening sign-in…" else "Continue with ChatGPT", fontWeight = FontWeight.SemiBold)
            }
            if (!paired) Text("Pair the phone first.", color = Muted, fontSize = 12.sp)
        }
        }
        info?.let { InfoPanel("Ready", it) }
        error?.let { ErrorBanner(it) }
    }
}

@Composable
private fun VoiceSettingsPanel(client: BridgeClient) {
    val context = LocalContext.current
    var selectedVoice by remember { mutableStateOf(client.selectedVoice()) }
    var selectedEngine by remember { mutableStateOf(client.selectedVoiceEngine()) }
    var selectedLanguage by remember { mutableStateOf(client.voiceLanguage()) }
    val languageLabel = if (selectedLanguage == "es-ES") "Spanish (Spain)" else "English"
    var engines by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var voiceReload by remember { mutableStateOf(0) }
    val downloadVoices = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { voiceReload++ }
    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var options by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var voiceStatus by remember { mutableStateOf("Loading installed voices…") }
    androidx.compose.runtime.DisposableEffect(context, selectedEngine, selectedLanguage, voiceReload) {
        options = emptyList()
        voiceStatus = "Loading $languageLabel voices…"
        var disposed = false
        var created: TextToSpeech? = null
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        created = TextToSpeech(context.applicationContext, { status -> main.post {
            if (!disposed) {
                if (status == TextToSpeech.SUCCESS) {
                    engine = created
                    engines = created?.engines.orEmpty().map { it.name to it.label }
                    options = created?.let { SpeechVoiceSettings.available(it, selectedLanguage) }.orEmpty().map { voice ->
                        voice.name to "${voice.locale.getDisplayCountry(java.util.Locale.ENGLISH)} · ${voice.name}${if (voice.isNetworkConnectionRequired) " (online)" else " (offline)"}"
                    }
                    voiceStatus = if (options.isEmpty()) "No $languageLabel voices are installed in this engine. Download voices below or select another speech engine."
                        else "${options.size} $languageLabel voices available. Preview to choose your voice. Pitch and speed stay unchanged."
                } else voiceStatus = "Enable a text-to-speech engine in your phone settings to choose a voice."
            }
        } }, selectedEngine.takeIf { it.isNotBlank() })
        onDispose { disposed = true; created?.stop(); created?.shutdown(); engine = null }
    }
    SettingsPicker("Call language", languageLabel, listOf("en" to "English", "es-ES" to "Spanish (Spain)"), true) {
        engine?.stop(); selectedLanguage = it; client.saveVoiceLanguage(it); selectedVoice = client.selectedVoice()
    }
    SettingsPicker("Speech engine", engines.firstOrNull { it.first == selectedEngine }?.second ?: "Phone default",
        listOf("" to "Phone default") + engines, engines.isNotEmpty()) {
        engine?.stop(); selectedEngine = it; selectedVoice = ""; client.saveVoiceEngine(it)
    }
    val automatic = "Automatic $languageLabel (prefer offline)"
    SettingsPicker("Speaking voice", options.firstOrNull { it.first == selectedVoice }?.second ?: automatic,
        listOf("" to automatic) + options, engine != null) {
        engine?.stop(); selectedVoice = it; client.saveVoice(it)
    }
    Text(voiceStatus, color = Muted, fontSize = 12.sp)
    if (selectedVoice.isNotBlank() && engine != null && options.none { it.first == selectedVoice }) {
        Text("Your saved voice is unavailable. Calls will use an available voice until you select another.", color = Muted, fontSize = 12.sp)
    }
    TextButton(enabled = engine != null, onClick = {
        engine?.let { speech ->
            val voice = SpeechVoiceSettings.apply(speech, client)
            val sample = if (selectedLanguage == "es-ES") "Hola. Estoy listo para ayudarte. ¿Por dónde empezamos?" else "Hello. I'm ready to help. Let's get started."
            if (voice == null) voiceStatus = "Download a $languageLabel voice or select another speech engine."
            else if (speech.speak(sample, TextToSpeech.QUEUE_FLUSH, null, "voice-preview") == TextToSpeech.ERROR) {
                voiceStatus = "Voice preview could not play. Try another installed voice."
            }
        }
    }) { Text("Preview voice", color = Accent) }
    TextButton(enabled = engine != null, onClick = {
        engine?.stop()
        val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        (selectedEngine.takeIf { it.isNotBlank() } ?: engine?.defaultEngine)?.let { intent.setPackage(it) }
        try { downloadVoices.launch(intent) }
        catch (_: android.content.ActivityNotFoundException) { voiceStatus = "This engine has no voice downloader. Install another speech engine in Android settings, then select it here." }
    }) { Text("Download $languageLabel voices", color = Accent) }
}

@Composable
private fun SettingsPicker(label: String, value: String, options: List<Pair<String, String>>, enabled: Boolean, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(PanelRaised, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Box {
            TextButton(onClick = { expanded = true }, enabled = enabled) { Text("$value ▾", color = MainText) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (id, title) ->
                    DropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; onSelect(id) })
                }
            }
        }
    }
}

@Composable
private fun LabeledInput(label: String, value: String, placeholder: String, onChange: (String) -> Unit) {
    Column {
        Text(label, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
        BasicTextField(
            value = value, onValueChange = onChange,
            modifier = Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(13.dp)).padding(horizontal = 14.dp, vertical = 14.dp),
            textStyle = androidx.compose.ui.text.TextStyle(color = MainText, fontSize = 14.sp),
            singleLine = true,
            decorationBox = { inner -> Box {
                if (value.isEmpty()) Text(placeholder, color = Muted.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            } }
        )
    }
}

@Composable
private fun InfoPanel(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text(title, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(detail, color = Muted, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Text(message, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 12.sp, lineHeight = 17.sp,
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 10.dp))
}

@Composable
private fun LoadingLine(text: String) {
    Text(text, color = Muted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = TextAlign.Center)
}

@Composable
private fun MessageBubble(message: ChatLine) {
    val fromAgent = message.role != "user"
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (fromAgent) Alignment.Start else Alignment.End) {
        Text(if (fromAgent) "Agent" else "You", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 5.dp))
        Surface(
            color = if (fromAgent) Panel else UserBubble,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = if (fromAgent) 22.dp else 7.dp, bottomStart = if (fromAgent) 7.dp else 22.dp),
            modifier = Modifier.fillMaxWidth(0.87f)
        ) {
            Text(message.text, color = if (fromAgent) MainText else MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 15.sp, lineHeight = 22.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp))
        }
    }
}

@Composable
private fun ApprovalCard(approval: JSONObject, onDecision: (String) -> Unit) {
    val params = approval.optJSONObject("params") ?: JSONObject()
    val command = params.optString("command")
    val cwd = params.optString("cwd")
    val reason = params.optString("reason")
    Column(Modifier.fillMaxWidth().background(Color(0xFF2D2619), RoundedCornerShape(14.dp)).padding(14.dp)) {
        Text("Agent is requesting approval", color = Color(0xFFFFD486), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(reason.ifBlank { command.ifBlank { "Allow this operation to continue?" } }, color = MainText, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 5.dp))
        if (command.isNotBlank()) Text(command, color = MainText, fontSize = 11.sp, lineHeight = 16.sp, modifier = Modifier.fillMaxWidth().padding(top = 7.dp).background(Panel, RoundedCornerShape(8.dp)).padding(9.dp))
        if (cwd.isNotBlank()) Text(cwd, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onDecision("decline") }) { Text("Decline", color = Muted) }
            TextButton(onClick = { onDecision("accept") }) { Text("Allow once", color = Accent, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Composer(value: String, enabled: Boolean, onValueChange: (String) -> Unit, onSend: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Canvas).padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Row(Modifier.weight(1f).border(1.dp, PanelRaised, RoundedCornerShape(26.dp)).background(Panel, RoundedCornerShape(26.dp)).padding(start = 16.dp, end = 7.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = value, onValueChange = onValueChange, enabled = enabled,
                modifier = Modifier.weight(1f).padding(vertical = 9.dp),
                textStyle = androidx.compose.ui.text.TextStyle(color = MainText, fontSize = 15.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                decorationBox = { inner -> Box {
                    if (value.isEmpty()) Text("Message Agent…", color = Muted, fontSize = 15.sp)
                    inner()
                } }
            )
            Box(Modifier.size(38.dp).background(if (enabled) com.example.agentmessenger.ui.theme.LocalPaleAccent.current else PanelRaised, CircleShape).clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onSend
            ), contentAlignment = Alignment.Center) {
                UiGlyph("send", Modifier.size(20.dp), MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun MessengerPreview() {
    AgentMessengerTheme { MessageBubble(ChatLine("1", "assistant", "Conversation messages will show here.")) }
}
