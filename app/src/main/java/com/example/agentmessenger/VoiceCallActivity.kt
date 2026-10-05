package com.example.agentmessenger

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agentmessenger.ui.theme.AgentMessengerTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class VoiceCallActivity : ComponentActivity() {
    private var session by mutableStateOf<VoiceSession?>(null)
    private var callEnded by mutableStateOf(false)
    private val endHandler = Handler(Looper.getMainLooper())
    private var endTone: ToneGenerator? = null
    private var permissionMessage by mutableStateOf("Microphone permission is needed for a voice call.")
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && !callEnded) startSession() else permissionMessage = "Microphone permission was denied. Grant it to talk, or end the call."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val callId = intent.getStringExtra("call_id")
        if (callId != null) { setShowWhenLocked(true); setTurnScreenOn(true) }
        if (callId != null) startService(Intent(this, IncomingCallService::class.java).setAction("silence").putExtra("call_id", callId))
        setContent {
            AgentMessengerTheme {
                BackHandler { endCall() }
                AgentCallScreen(
                    name = intent.getStringExtra("name") ?: "Agent",
                    connectedAt = session?.connectedAt,
                    threadId = session?.conversationId,
                    onAttached = { session?.submitAttachment(it) },
                    ended = callEnded,
                    incoming = callId != null,
                    issue = session?.callIssue ?: if (session == null) permissionMessage else null,
                    muted = session?.muted ?: false,
                    ready = session != null,
                    busy = session?.busy ?: false,
                    transcript = session?.transcript?.toList() ?: emptyList(),
                    onMute = { if (!callEnded) session?.toggleMute() },
                    onRetry = { if (!callEnded) session?.retry() },
                    onPermission = { if (!callEnded) microphone.launch(Manifest.permission.RECORD_AUDIO) },
                    onEnd = { endCall() },
                )
            }
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startSession()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startSession() {
        if (!callEnded && session == null) session = VoiceSession(this, intent.getStringExtra("thread_id"), intent.getStringExtra("call_id"), intent.getStringExtra("message")) { endCall() }
    }
    private fun endCall() {
        if (callEnded) return
        callEnded = true
        // Stop capture/playback and signal the end immediately; only the UI lingers.
        session?.close()
        if (session == null) intent.getStringExtra("call_id")?.let { id ->
            CoroutineScope(Dispatchers.IO).launch { try { BridgeClient(applicationContext).updateCall(id, "ended") } catch (_: Exception) {} }
        }
        try {
            endTone = ToneGenerator(AudioManager.STREAM_MUSIC, 100).also {
                it.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
            }
        } catch (_: RuntimeException) { endTone?.release(); endTone = null }
        endHandler.postDelayed({ endTone?.release(); endTone = null }, 600)
        endHandler.postDelayed({
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setShowWhenLocked(false); setTurnScreenOn(false)
            if (intent.getStringExtra("call_id") != null) finishAndRemoveTask() else finish()
        }, 2000)
    }
    override fun onResume() { super.onResume(); session?.resume() }
    override fun onPause() { session?.pause(); super.onPause() }
    override fun onDestroy() {
        endHandler.removeCallbacksAndMessages(null)
        endTone?.stopTone(); endTone?.release(); endTone = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(false); setTurnScreenOn(false)
        session?.close()
        if (session == null) intent.getStringExtra("call_id")?.let { id ->
            CoroutineScope(Dispatchers.IO).launch { try { BridgeClient(applicationContext).updateCall(id, "ended") } catch (_: Exception) {} }
        }
        super.onDestroy()
    }
}

private class VoiceSession(
    private val activity: ComponentActivity,
    private var threadId: String?,
    private var callId: String?,
    private val greeting: String?,
    private val onRemoteEnd: () -> Unit,
) : RecognitionListener {
    val conversationId: String? get() = threadId
    private var permissionThreadId: String? = null
    private val outgoing = callId == null
    var phase by mutableStateOf(if (callId == null) "Calling Agent…" else "Connecting…")
    var muted by mutableStateOf(false)
    var busy by mutableStateOf(callId == null)
    var connectedAt by mutableStateOf<Long?>(null)
        private set
    val callIssue: String? get() = when {
        phase in listOf("Calling Agent…", "Connecting…", "Listening…", "Transcribing…", "Agent is replying…", "Agent is speaking…", "Microphone muted", "Call paused. Return to this screen to talk.") -> null
        Regex("401|token|sign.in|unauthorized", RegexOption.IGNORE_CASE).containsMatchIn(phase) -> "Reconnect your account in app Settings, then call again."
        setupFailed -> "Call could not connect. Please hang up and try again."
        else -> "Audio interrupted. Open More to reconnect audio."
    }
    var inferenceLabel by mutableStateOf("")
    var playbackVoice by mutableStateOf("")
    val transcript = mutableStateListOf<ChatLine>()
    val approvals = mutableStateListOf<org.json.JSONObject>()
    private val announcedApprovals = mutableSetOf<String>()
    private var approvalInFlight: String? = null
    private val client = BridgeClient(activity)
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var audioReady = false
    private var threadReady = false
    private var closed = false
    private var paused = false
    private var listening = false
    private var pickupReady = callId != null
    private var ringbackReady = false
    private var callStarted = false
    private var setupFailed = false
    private var ringback: ToneGenerator? = null
    private val speechQueue = java.util.ArrayDeque<String>()
    private val spokenOffsets = mutableMapOf<String, Int>()
    private var lastUtterance = ""
    private var awaitingReply = false
    private var userSpeaking = false
    private var steering = false
    private var replyEpoch = 0L
    private var recognitionHadPlayback = false
    private var externalAudio = true
    private var audioSource: CallAudioSource? = null
    private var silentRestarts = 0
    private var recognitionRetryAt = 0L
    private val interruptedItems = linkedMapOf<String, Pair<String, Boolean>>()
    private val inputLock = Mutex()
    private val suppressedItems = mutableSetOf<String>()
    private val steeringItems = linkedMapOf<String, Pair<String, Boolean>>()
    private val playbackTexts = java.util.ArrayDeque<String>()
    private var echoUntil = 0L
    private var lastPlaybackEndedAt = 0L
    private var recognitionSpeechStartedAt = 0L
    private var interruptionCandidateAt = 0L
    private var interruptionCandidate = ""
    private var spokenText: String? = null
    private var nextSpokenText: String? = null
    private var nextUtterance = ""
    private var speechEndedAt = 0L
    private var responseStartedAt = 0L
    private var firstReplyAt = 0L
    private var firstQueuedAt = 0L
    private var firstAudioAt = 0L
    private var pendingFirstSpeech: Pair<String, String>? = null
    private var firstSpeechFlushScheduled = false
    private val flushFirstSpeech = Runnable {
        firstSpeechFlushScheduled = false
        val pending = pendingFirstSpeech
        pendingFirstSpeech = null
        if (!closed && !paused && !muted && firstQueuedAt == 0L && pending != null) receiveSpeechItem(pending.first, pending.second, false)
    }
    private var onDevice = SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)
    val speechMode: String get() = (if (onDevice) "On-device speech recognition" else "Android speech service · audio may be processed online") +
        "\n" + playbackVoice

    init {
        if (outgoing) {
            scope.launch {
                delay(kotlin.random.Random.nextLong(900L, 1401L))
                ringbackReady = true
                startRingback()
            }
            scope.launch {
                // A little variation makes each outgoing call feel like it is being answered.
                delay(kotlin.random.Random.nextLong(4000L, 7001L))
                pickupReady = true
                maybeStart()
            }
            scope.launch {
                delay(30000L)
                if (!callStarted && !closed && !setupFailed) failSetup("Call could not connect. End the call and try again.")
            }
        }
        if (onDevice || SpeechRecognizer.isRecognitionAvailable(activity)) {
            recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(activity) else SpeechRecognizer.createSpeechRecognizer(activity)
            recognizer?.setRecognitionListener(this)
        } else failSetup("No speech recognition service is installed. Install or enable an Android speech service.")
        tts = TextToSpeech(activity, { status ->
            if (!closed && status == TextToSpeech.SUCCESS) {
                val engine = tts
                engine?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                val voice = engine?.let { SpeechVoiceSettings.apply(it, client) }
                if (voice == null) {
                    failSetup("No voice is installed for your call language. Download one in Settings or choose another speech engine.")
                    return@TextToSpeech
                }
                playbackVoice = (voice?.name ?: "Android default voice") +
                    if (voice?.isNetworkConnectionRequired == true) " · online voice" else ""
                audioReady = true
                maybeStart()
            } else if (!closed) failSetup("Android text-to-speech is unavailable. Enable a voice in phone settings.")
        }, client.selectedVoiceEngine().takeIf { it.isNotBlank() })
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { handler.post {
                if (listening) recognitionHadPlayback = true
                if (!closed && responseStartedAt > 0 && firstAudioAt == 0L && utteranceId == lastUtterance) {
                    firstAudioAt = SystemClock.elapsedRealtime()
                    recordTiming("audio_started response_ms=${firstAudioAt - responseStartedAt} synthesis_ms=${firstAudioAt - firstQueuedAt}")
                }
            } }
            override fun onDone(utteranceId: String?) { handler.post {
                if (!closed && !paused && utteranceId == lastUtterance) {
                    lastPlaybackEndedAt = SystemClock.elapsedRealtime()
                    echoUntil = lastPlaybackEndedAt + 2200
                    spokenText = nextSpokenText; lastUtterance = nextUtterance
                    nextSpokenText = null; nextUtterance = ""; playNextSpeech()
                }
            } }
            @Deprecated("Platform callback")
            override fun onError(utteranceId: String?) { handler.post {
                if (!closed && !paused && (utteranceId == lastUtterance || utteranceId == nextUtterance)) {
                    tts?.stop(); spokenText = null; lastUtterance = ""; nextSpokenText = null; nextUtterance = ""; speechQueue.clear()
                    busy = awaitingReply; phase = "Voice playback failed. Tap Listen again."
                }
            } }
        })
        scope.launch {
            if (setupFailed) return@launch
            try {
                withContext(Dispatchers.IO) {
                    if (outgoing) {
                        callId = client.registerOutgoingCall(threadId)
                        if (closed) { client.updateCall(callId!!, "ended"); return@withContext }
                    }
                    else callId?.let { client.updateCall(it, "accepted") }
                    startCallHeartbeat()
                    val conversation = client.createCallConversation(callId ?: error("Call registration failed."))
                    threadId = conversation.first
                    permissionThreadId = conversation.second
                }
                threadReady = true
                maybeStart()
                while (isActive && !closed) {
                    try {
                        val waiting = withContext(Dispatchers.IO) { client.pendingApprovals() }
                        val relevant = waiting.filter { (it.optJSONObject("params")?.optString("threadId") == threadId || it.optJSONObject("params")?.optString("threadId") == permissionThreadId) }
                        approvals.clear(); approvals.addAll(relevant)
                        approvals.firstOrNull()?.let { request ->
                            if (callStarted && !paused && announcedApprovals.add(request.optString("id"))) {
                                stopForSpeech(); userSpeaking = false
                                val explanation = request.optString("description").take(500)
                                speak(explanation + ". " + approvalVoiceHint())
                            }
                        }
                    } catch (_: Exception) {}
                    delay(1800)
                }
            } catch (error: Exception) { if (error !is CancellationException) failSetup(error.message ?: "Call could not connect.") }
        }
    }

    private fun maybeStart() {
        if (threadReady && audioReady && pickupReady && !closed && !paused && !setupFailed && !callStarted) {
            callStarted = true
            connectedAt = SystemClock.elapsedRealtime()
            stopRingback()
            busy = false
            when {
                !greeting.isNullOrBlank() -> speak(greeting)
                outgoing -> speak(if (client.voiceLanguage() == "es-ES") "Hola. ¿En qué puedo ayudarte?" else "Hello. How can I help?")
                else -> listen()
            }
        }
    }

    private fun startCallHeartbeat() {
        scope.launch {
            while (isActive && !closed && !setupFailed) {
                val id = callId ?: break
                try {
                    val state = withContext(Dispatchers.IO) { client.callHeartbeat(id) }
                    if (state != "accepted") { onRemoteEnd(); break }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    if (error.message?.contains("Call not found", ignoreCase = true) == true) { onRemoteEnd(); break }
                }
                delay(3000)
            }
        }
    }

    private fun startRingback() {
        if (closed || paused || callStarted || setupFailed || !outgoing || !ringbackReady || ringback != null) return
        try {
            ringback = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
            ringback?.startTone(ToneGenerator.TONE_SUP_RINGTONE)
        } catch (_: RuntimeException) {
            // Tone playback is cosmetic; unavailable audio must not prevent the call.
            stopRingback()
        }
    }

    private fun stopRingback() {
        ringback?.stopTone()
        ringback?.release()
        ringback = null
    }

    private fun failSetup(message: String) {
        setupFailed = true
        stopRingback()
        busy = false
        phase = message
        callId?.let { id -> scope.launch(Dispatchers.IO) { try { client.updateCall(id, "ended") } catch (_: Exception) {} } }
    }

    private fun listen() {
        if (SystemClock.elapsedRealtime() < recognitionRetryAt) return
        if (closed || paused || muted || listening || !callStarted || setupFailed || !threadReady || !audioReady || recognizer == null) return
        listening = true
        recognitionHadPlayback = spokenText != null || SystemClock.elapsedRealtime() < echoUntil
        interruptionCandidateAt = 0L; interruptionCandidate = ""
        recognitionSpeechStartedAt = 0L
        speechEndedAt = 0L
        phase = "Listening…"
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, SpeechVoiceSettings.locale(client).toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .apply { if (client.fastCallsEnabled()) putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS) }
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (client.fastCallsEnabled()) 400L else 500L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (client.fastCallsEnabled()) 300L else 350L)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, onDevice)
            if (externalAudio) {
                audioSource = CallAudioSource()
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audioSource!!.descriptor)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            }
            recordTiming("recognizer_started external_audio=$externalAudio")
            recognizer?.startListening(intent)
        } catch (error: Exception) {
            listening = false; closeAudioSource()
            if (externalAudio) { externalAudio = false; handler.postDelayed({ listen() }, 1000) }
            else phase = error.message ?: "Microphone could not start."
        }
    }
    private fun speak(text: String) {
        if (closed || userSpeaking || steering) return
        val readable = text.replace(Regex("```[\\s\\S]*?```"), "Code is shown in the transcript.").replace(Regex("[*#`]"), "")
        readable.chunked(3000).filter { it.isNotBlank() }.forEach { speechQueue.addLast(it) }
        playNextSpeech()
    }
    private fun playNextSpeech() {
        if (closed || paused || userSpeaking || steering) return
        if (spokenText != null) {
            // Queue one chunk ahead so the speech engine can prepare it during playback.
            if (nextSpokenText == null && speechQueue.isNotEmpty()) {
                nextSpokenText = speechQueue.removeFirst()
                nextUtterance = "voice-${System.nanoTime()}"
                rememberPlayback(nextSpokenText!!)
                if (tts?.speak(nextSpokenText, TextToSpeech.QUEUE_ADD, playbackParams(), nextUtterance) == TextToSpeech.ERROR) {
                    speechQueue.addFirst(nextSpokenText!!); nextSpokenText = null; nextUtterance = ""
                }
            }
            return
        }
        if (speechQueue.isEmpty()) {
            busy = awaitingReply
            if (awaitingReply) phase = "Agent is replying…"
            listen()
            return
        }
        busy = true; phase = "Agent is speaking…"
        spokenText = speechQueue.removeFirst()
        rememberPlayback(spokenText!!)
        listen()
        if (responseStartedAt > 0 && firstQueuedAt == 0L) {
            firstQueuedAt = SystemClock.elapsedRealtime()
            recordTiming("audio_queued response_ms=${firstQueuedAt - responseStartedAt}")
        }
        lastUtterance = "voice-${System.nanoTime()}"
        if (tts?.speak(spokenText, TextToSpeech.QUEUE_FLUSH, playbackParams(), lastUtterance) == TextToSpeech.ERROR) {
            spokenText = null; lastUtterance = ""; speechQueue.clear()
            busy = awaitingReply; phase = "Voice playback failed. Tap Listen again."
        } else playNextSpeech()
    }
    private fun receiveSpeechItem(itemId: String, text: String, done: Boolean) {
        if (closed) return
        val lineId = "voice-agent-$itemId"
        val index = transcript.indexOfFirst { it.id == lineId }
        if (text.isNotBlank()) {
            val line = ChatLine(lineId, "assistant", text)
            if (index < 0) transcript.add(line) else transcript[index] = line
        }
        if (steering && !userSpeaking && itemId !in suppressedItems) {
            steeringItems[itemId] = text to done
            return
        }
        if (userSpeaking) { interruptedItems[itemId] = text to done; return }
        if (itemId in suppressedItems) {
            suppressedItems.add(itemId); spokenOffsets[itemId] = text.length
            return
        }
        var offset = spokenOffsets[itemId] ?: 0
        // Never replay an item when its authoritative completion arrives after its deltas.
        if (offset > text.length) return
        while (offset < text.length) {
            val tail = text.substring(offset)
            val punctuation = Regex("""[.!?]["')\]]*(?=\s|$)""").find(tail)
            val firstChunk = firstQueuedAt == 0L
            val clause = if (firstChunk) Regex("[,;:]\\s").findAll(tail).firstOrNull { it.range.first >= 35 } else null
            val end = when {
                done -> tail.length
                tail.contains("```") -> 0 // Wait for the closed block so it can be omitted from speech.
                punctuation != null -> punctuation.range.last + 1
                clause != null -> clause.range.last + 1
                firstChunk && firstQueuedAt == 0L && firstReplyAt > 0 && SystemClock.elapsedRealtime() - firstReplyAt >= 100 && tail.length >= 28 -> tail.lastIndexOf(' ').takeIf { it >= 20 } ?: 0
                firstChunk && tail.length >= 55 -> tail.lastIndexOf(' ', 55).takeIf { it >= 28 } ?: 0
                tail.length >= 180 -> tail.lastIndexOf(' ', 180).takeIf { it >= 80 } ?: 0
                else -> 0
            }
            if (end == 0) {
                if (firstChunk && firstQueuedAt == 0L && firstReplyAt > 0 && tail.length >= 28 && !tail.contains("```")) {
                    pendingFirstSpeech = itemId to text
                    if (!firstSpeechFlushScheduled) {
                        firstSpeechFlushScheduled = true
                        handler.postDelayed(flushFirstSpeech, (100 - (SystemClock.elapsedRealtime() - firstReplyAt)).coerceAtLeast(20))
                    }
                }
                break
            }
            val chunk = tail.substring(0, end)
            offset += end
            spokenOffsets[itemId] = offset
            speak(chunk)
            if (firstQueuedAt > 0) {
                pendingFirstSpeech = null; firstSpeechFlushScheduled = false; handler.removeCallbacks(flushFirstSpeech)
            }
        }
    }
    override fun onResults(results: Bundle?) { handleRecognition(results, true) }
    private fun handleRecognition(results: Bundle?, ended: Boolean) {
        if (!listening) return
        if (ended) { listening = false; closeAudioSource() }
        silentRestarts = 0
        if (closed || paused || muted) return
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
        if (text.isBlank()) { abandonInterruption(); listen(); return }
        val approval = approvals.firstOrNull()
        if (approval != null) {
            val decision = voiceApprovalDecision(text)
            // A new utterance after playback can intentionally repeat the decision phrase.
            // Never interpret the agent's prompt or an utterance begun during it as consent.
            val afterPrompt = spokenText == null && recognitionSpeechStartedAt > lastPlaybackEndedAt + 250
            if (decision != null && afterPrompt) {
                stopForSpeech(); interruptedItems.clear(); userSpeaking = false
                transcript.add(ChatLine("voice-permission-${System.nanoTime()}", "user", text))
                recordTiming("permission_voice_decision decision=$decision")
                decide(approval.optString("id"), decision)
            } else if (afterPrompt && !isPlaybackEcho(text)) {
                stopForSpeech(); userSpeaking = false; speak(approvalVoiceHint())
            } else abandonInterruption()
            listen()
            return
        }
        // Even a false partial that stopped playback must not bypass the echo filter.
        if (isPlaybackEcho(text) || (recognitionHadPlayback && !isClearInterruption(text))) {
            abandonInterruption(); listen(); return
        }

        stopForSpeech()
        interruptedItems.clear()
        userSpeaking = false
        steering = true
        responseStartedAt = SystemClock.elapsedRealtime()
        firstReplyAt = 0L; firstQueuedAt = 0L; firstAudioAt = 0L
        pendingFirstSpeech = null; firstSpeechFlushScheduled = false; handler.removeCallbacks(flushFirstSpeech)
        recordTiming("speech_final recognition_ms=${if (speechEndedAt > 0) responseStartedAt - speechEndedAt else -1} on_device=$onDevice")
        val id = threadId ?: run { steering = false; listen(); return }
        transcript.add(ChatLine("voice-user-${System.nanoTime()}", "user", text))
        scope.launch {
            inputLock.withLock {
                if (closed) return@withLock
                try {
                    val wasRunning = awaitingReply
                    if (wasRunning && client.steerVoice(threadId ?: id, text, callId)) {
                        steering = false
                        phase = "Agent is replying…"
                    } else {
                        steering = false
                        startReply(threadId ?: id, text)
                    }
                } catch (error: Exception) {
                    steering = false
                    if (error !is CancellationException) phase = error.message ?: "Your correction could not be sent."
                } finally { listen() }
            }
        }
    }
    fun submitAttachment(input: String) {
        if (closed || threadId == null) return
        scope.launch {
            inputLock.withLock {
                try {
                    val id = threadId ?: return@withLock
                    if (!client.steerVoice(id, input, callId)) startReply(id, input)
                } catch (error: Exception) { if (error !is CancellationException) phase = error.message ?: "File delivery failed." }
            }
        }
    }
    private fun startReply(id: String, text: String) {
        val epoch = ++replyEpoch
        steeringItems.clear()
        suppressedItems.clear(); spokenOffsets.clear()
        busy = true; awaitingReply = true; phase = "Agent is replying…"
        scope.launch {
            try {
                var sawItems = false
                val reply = client.sendStreaming(id, text, voice = true, callId = callId) { event ->
                    withContext(Dispatchers.Main) {
                        if (!closed && epoch == replyEpoch) when (event.optString("type")) {
                            "started" -> {
                                threadId = event.optString("threadId", id)
                                inferenceLabel = "${event.optString("model")} · ${event.optString("effort") }"
                                recordTiming("bridge_ready response_ms=${SystemClock.elapsedRealtime() - responseStartedAt} model=${event.optString("model")} effort=${event.optString("effort")} tier=${event.optString("serviceTierForTurn", "default")}")
                            }
                            "item" -> {
                                if (firstReplyAt == 0L && event.optString("text").isNotBlank()) {
                                    firstReplyAt = SystemClock.elapsedRealtime()
                                    recordTiming("reply_first_text response_ms=${firstReplyAt - responseStartedAt}")
                                }
                                sawItems = true
                                receiveSpeechItem(event.getString("itemId"), event.optString("text"), event.optBoolean("done"))
                            }
                        }
                    }
                }
                if (epoch != replyEpoch) return@launch
                awaitingReply = false
                if (!closed) {
                    threadId = reply.threadId
                    if (!sawItems) receiveSpeechItem("fallback-${System.nanoTime()}", reply.text, true)
                    playNextSpeech()
                }
            } catch (error: Exception) {
                if (epoch != replyEpoch) return@launch
                awaitingReply = false
                if (error !is CancellationException) {
                    pendingFirstSpeech = null; firstSpeechFlushScheduled = false; handler.removeCallbacks(flushFirstSpeech)
                    tts?.stop(); spokenText = null; lastUtterance = ""; nextSpokenText = null; nextUtterance = ""; speechQueue.clear()
                    busy = false; phase = error.message ?: "Reply failed. Tap Listen again."
                }
            }
        }
    }
    override fun onError(error: Int) {
        if (!listening) return
        listening = false
        recognitionRetryAt = SystemClock.elapsedRealtime() + 1000
        closeAudioSource(); abandonInterruption()
        recordTiming("recognizer_error code=$error external_audio=$externalAudio")
        if (closed || paused || muted) return
        if (externalAudio && error in listOf(SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT)) {
            externalAudio = false; scheduleRecognitionRestart(); return
        }
        if (onDevice && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) && SpeechRecognizer.isRecognitionAvailable(activity)) {
            // The installed offline recognizer may lack the selected language pack.
            recognizer?.destroy()
            onDevice = false
            recognizer = SpeechRecognizer.createSpeechRecognizer(activity).also { it.setRecognitionListener(this) }
            handler.postDelayed({ listen() }, 1000)
            return
        }
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) scheduleRecognitionRestart()
        else phase = "Speech recognition error $error. Tap Listen again, or check your Android speech service."
    }
    fun toggleMute() { muted = !muted; if (!callStarted) return; if (muted) { recognizer?.cancel(); closeAudioSource(); listening = false; userSpeaking = false; phase = "Microphone muted" } else listen() }
    fun retry() { recognitionRetryAt = 0L; muted = false; recognizer?.cancel(); closeAudioSource(); listening = false; userSpeaking = false; listen() }
    fun pause() {
        stopRingback()
        paused = true; recognizer?.cancel(); closeAudioSource(); listening = false
        userSpeaking = false
        nextSpokenText?.let { speechQueue.addFirst(it) }; nextSpokenText = null; nextUtterance = ""
        spokenText?.let { speechQueue.addFirst(it) }; spokenText = null; lastUtterance = ""; tts?.stop()
        if (!closed) phase = "Call paused. Return to this screen to talk."
    }
    fun resume() {
        paused = false
        if (closed || setupFailed) return
        if (!callStarted) {
            phase = if (outgoing) "Calling Agent…" else "Connecting…"
            startRingback()
            maybeStart()
        } else if (threadReady && audioReady) { playNextSpeech(); listen() }
    }
    fun approvalVoiceHint(): String = if (client.voiceLanguage() == "es-ES")
        "Di: Apruebo esta solicitud, o: Rechazo esta solicitud."
        else "Say: I approve this request, or: I decline this request."
    private fun voiceApprovalDecision(text: String): String? {
        val normalized = text.lowercase(java.util.Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().replace(Regex("\\s+"), " ")
        return when (normalized) {
            "i approve this request", "approve this request", "i approve", "i approve it", "i approved it", "yes i approve", "approve", "approved", "apruebo esta solicitud", "autorizo esta solicitud", "apruebo", "lo apruebo", "la apruebo" -> "accept"
            "i decline this request", "decline this request", "i decline", "i decline it", "decline", "deny", "i deny this request", "rechazo esta solicitud", "no autorizo esta solicitud", "rechazo", "lo rechazo", "la rechazo" -> "decline"
            else -> null
        }
    }
    fun decide(id: String, decision: String) {
        if (approvalInFlight != null) return
        approvalInFlight = id
        scope.launch {
            try {
                withContext(Dispatchers.IO) { client.decideApproval(id, decision) }
                approvals.removeAll { it.optString("id") == id }
                speak(if (client.voiceLanguage() == "es-ES") {
                    if (decision == "accept") "Permiso concedido para esta solicitud." else "Solicitud rechazada."
                } else if (decision == "accept") "Permission granted for this request." else "Request declined.")
            } catch (error: Exception) {
                if (error !is CancellationException) { phase = error.message ?: "Permission decision failed."; speak(phase) }
            } finally { approvalInFlight = null; listen() }
        }
    }
    fun close() {
        if (closed) return
        closed = true
        stopRingback()
        handler.removeCallbacksAndMessages(null)
        closeAudioSource(); recognizer?.destroy(); tts?.stop(); tts?.shutdown(); scope.cancel()
        CoroutineScope(Dispatchers.IO).launch {
            // Hanging up ends signaling and audio; the PC owns the submitted task.
            val id = callId ?: return@launch
            repeat(3) { attempt ->
                try { client.updateCall(id, "ended"); return@launch }
                catch (_: Exception) { if (attempt < 2) delay((attempt + 1) * 1000L) }
            }
        }
    }
    override fun onReadyForSpeech(params: Bundle?) {}
    private fun recordTiming(event: String) {
        // Only durations and model settings; never retain speech, tokens, or conversation contents.
        android.util.Log.i("AgentMessengerTiming", event)
        scope.launch(Dispatchers.IO) {
            try {
                val file = File(activity.filesDir, "call-timing.log")
                if (file.length() > 32_768) file.writeText("")
                file.appendText("${System.currentTimeMillis()} $event\n")
            } catch (_: Exception) { /* Diagnostics must not interrupt calls. */ }
        }
    }
    private fun playbackParams() = Bundle().apply {
        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
    }
    private fun rememberPlayback(text: String) {
        playbackTexts.addLast(text)
        while (playbackTexts.size > 6) playbackTexts.removeFirst()
        echoUntil = SystemClock.elapsedRealtime() + 1500
    }
    private fun speechWords(text: String): List<String> = text.lowercase(java.util.Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotBlank() }
    private fun similarWord(left: String, right: String): Boolean {
        if (left == right) return true
        if (left.length < 4 || right.length < 4 || kotlin.math.abs(left.length - right.length) > 2) return false
        var previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            val next = IntArray(right.length + 1); next[0] = i + 1
            for (j in right.indices) next[j + 1] = minOf(next[j] + 1, previous[j + 1] + 1, previous[j] + if (left[i] == right[j]) 0 else 1)
            previous = next
        }
        return previous.last() <= if (minOf(left.length, right.length) >= 7) 2 else 1
    }
    private fun isPlaybackEcho(text: String): Boolean {
        if (!recognitionHadPlayback && spokenText == null && SystemClock.elapsedRealtime() > echoUntil) return false
        val words = speechWords(text)
        if (words.isEmpty()) return true
        val reference = speechWords(playbackTexts.joinToString(" "))
        if (reference.isEmpty()) return false
        val matches = words.count { word -> reference.any { similarWord(word, it) } }
        // Partial recognizer transcripts often paraphrase punctuation or mishear a word.
        return matches.toDouble() / words.size >= 0.60
    }
    private fun isClearInterruption(text: String): Boolean {
        val words = speechWords(text)
        val command = words.joinToString(" ")
        return words.size >= 3 || command in setOf("stop", "wait", "hold on", "stop talking", "para", "espera", "un momento", "c�llate")
    }
    private fun stopForSpeech() {
        if (userSpeaking) return
        userSpeaking = true
        suppressedItems.addAll(spokenOffsets.keys)
        pendingFirstSpeech?.let { suppressedItems.add(it.first) }
        pendingFirstSpeech = null; firstSpeechFlushScheduled = false; handler.removeCallbacks(flushFirstSpeech)
        spokenText = null; lastUtterance = ""; nextSpokenText = null; nextUtterance = ""
        speechQueue.clear(); tts?.stop()
        echoUntil = SystemClock.elapsedRealtime() + 2200
        busy = awaitingReply
    }
    override fun onBeginningOfSpeech() {
        if (!listening || closed || paused || muted) return
        recognitionSpeechStartedAt = SystemClock.elapsedRealtime()
        recognitionHadPlayback = spokenText != null || SystemClock.elapsedRealtime() < echoUntil
        interruptionCandidateAt = 0L; interruptionCandidate = ""
    }
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() { speechEndedAt = SystemClock.elapsedRealtime(); phase = "Transcribing…" }
    override fun onSegmentResults(segmentResults: Bundle) {
        if (!listening || closed || paused || muted) return
        // A segment is a completed utterance, not the end of microphone capture.
        handleRecognition(segmentResults, false)
        recognitionSpeechStartedAt = 0L
        recognitionHadPlayback = spokenText != null || SystemClock.elapsedRealtime() < echoUntil
        interruptionCandidateAt = 0L; interruptionCandidate = ""
    }
    override fun onEndOfSegmentedSession() {
        if (listening) { listening = false; recognitionRetryAt = SystemClock.elapsedRealtime() + 1000; closeAudioSource(); abandonInterruption(); scheduleRecognitionRestart() }
    }
    private fun closeAudioSource() { audioSource?.close(); audioSource = null }
    private fun scheduleRecognitionRestart() {
        silentRestarts = (silentRestarts + 1).coerceAtMost(4)
        val delay = if (awaitingReply) (1500L * silentRestarts).coerceAtMost(6000) else 1000L
        recognitionRetryAt = SystemClock.elapsedRealtime() + delay
        handler.postDelayed({ listen() }, delay)
    }
    private fun abandonInterruption() {
        if (!userSpeaking) return
        userSpeaking = false
        val buffered = interruptedItems.toMap(); interruptedItems.clear()
        buffered.keys.forEach { suppressedItems.remove(it) }
        buffered.forEach { (item, value) -> receiveSpeechItem(item, value.first, value.second) }
        playNextSpeech()
    }
    override fun onPartialResults(partialResults: Bundle?) {
        if (!listening || closed || paused || muted || userSpeaking) return
        if (recognitionSpeechStartedAt == 0L) recognitionSpeechStartedAt = SystemClock.elapsedRealtime()
        val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (text.isBlank() || isPlaybackEcho(text) || !isClearInterruption(text)) {
            interruptionCandidateAt = 0L; interruptionCandidate = ""; return
        }
        val candidate = speechWords(text).joinToString(" ")
        val now = SystemClock.elapsedRealtime()
        if (interruptionCandidateAt == 0L || (!candidate.startsWith(interruptionCandidate) && !interruptionCandidate.startsWith(candidate))) {
            interruptionCandidateAt = now; interruptionCandidate = candidate; return
        }
        if (now - interruptionCandidateAt >= 350) stopForSpeech()
    }
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
