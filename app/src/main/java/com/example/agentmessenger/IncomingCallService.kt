package com.example.agentmessenger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.*

class IncomingCallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var polling: Job? = null
    private var ringing: IncomingCall? = null
    private var ringtone: Ringtone? = null
    private val seen = LinkedHashSet<String>()
    private lateinit var client: BridgeClient
    private lateinit var notifications: NotificationManager
    private var listenerDismissed = false
    private var listenerStatus = "Listening for agent calls over Tailscale"

    override fun onCreate() {
        super.onCreate()
        client = BridgeClient(this)
        notifications = getSystemService(NotificationManager::class.java)
        val connection = NotificationChannel("call_listener", "Agent call connection", NotificationManager.IMPORTANCE_LOW)
        connection.description = "Connection status. You can hide this category and keep incoming call alerts enabled."
        connection.setBlockable(true)
        connection.setShowBadge(false)
        notifications.createNotificationChannel(connection)
        val incoming = NotificationChannel("agent_calls", "Incoming agent calls", NotificationManager.IMPORTANCE_HIGH)
        incoming.setSound(null, null)
        incoming.enableVibration(true)
        notifications.createNotificationChannel(incoming)
        startForeground(81, listenerNotification(listenerStatus), ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
    }

    private fun listenerNotification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, IncomingCallService::class.java).setAction("stop"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val dismissed = PendingIntent.getService(this, 3, Intent(this, IncomingCallService::class.java).setAction("dismiss_listener"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "call_listener").setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle("Agent Messenger").setContentText(text).setContentIntent(open).setOngoing(false)
            .setOnlyAlertOnce(true).setShowWhen(false).setDeleteIntent(dismissed)
            .addAction(Notification.Action.Builder(null, "Stop receiving calls", stop).build()).build()
    }

    private fun updateListener(text: String) {
        if (text == listenerStatus) return
        listenerStatus = text
        if (!listenerDismissed && ringing == null) notifications.notify(81, listenerNotification(text))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "dismiss_listener" -> listenerDismissed = true
            "stop" -> { client.setIncomingCallsEnabled(false); silence(restoreListener = false); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
            "silence", "decline" -> {
                val id = intent.getStringExtra("call_id")
                if (id != null) {
                    seen.add(id)
                    if (ringing?.id == id) silence()
                    if (intent.action == "decline") scope.launch { try { withContext(Dispatchers.IO) { client.updateCall(id, "declined") } } catch (_: Exception) {} }
                }
            }
        }
        if (!client.incomingCallsEnabled() || !client.isPaired()) { stopSelf(); return START_NOT_STICKY }
        if (polling == null) polling = scope.launch {
            while (isActive) {
                try {
                    val calls = withContext(Dispatchers.IO) { client.incomingCalls() }
                    if (ringing != null && calls.none { it.id == ringing?.id && it.expiresAt > System.currentTimeMillis() }) silence()
                    if (ringing == null) calls.firstOrNull { it.id !in seen && it.expiresAt > System.currentTimeMillis() }?.let { ring(it) }
                    updateListener("Listening for agent calls over Tailscale")
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Log.w("AgentMessengerCalls", "Incoming call receiver failed", error)
                    updateListener("PC unavailable · retrying connection")
                    if (ringing?.expiresAt?.let { it <= System.currentTimeMillis() } == true) silence()
                }
                delay(3000)
            }
        }
        return START_STICKY
    }

    private fun ring(call: IncomingCall) {
        val answerIntent = Intent(this, VoiceCallActivity::class.java).putExtra("call_id", call.id)
            .putExtra("thread_id", call.threadId).putExtra("name", call.name).putExtra("message", call.message)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val answer = PendingIntent.getActivity(this, call.id.hashCode(), answerIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val decline = PendingIntent.getService(this, call.id.hashCode(), Intent(this, IncomingCallService::class.java).setAction("decline").putExtra("call_id", call.id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val caller = Person.Builder().setName(call.name).setImportant(true).build()
        val builder = Notification.Builder(this, "agent_calls").setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(call.name).setContentText("Incoming call")
            .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setStyle(Notification.CallStyle.forIncomingCall(caller, decline, answer))
            .setContentIntent(answer).setOngoing(true).setTimeoutAfter((call.expiresAt - System.currentTimeMillis()).coerceAtLeast(1))
        // Preserve the existing unlocked heads-up alert. Only locked calls get
        // a full-screen pending intent; Android controls whether it may launch.
        if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            val ringIntent = Intent(this, IncomingCallActivity::class.java).putExtras(answerIntent)
                .putExtra("expires_at", call.expiresAt).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val fullscreen = PendingIntent.getActivity(this, call.id.hashCode(), ringIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.setFullScreenIntent(fullscreen, true)
        }
        val notification = builder.build()
        // Modern Android accepts CallStyle only when this notification is itself
        // attached to the foreground service (a separate listener notification isn't enough).
        startForeground(82, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
        notifications.cancel(81)
        ringing = call
        seen.add(call.id)
        if (seen.size > 100) seen.remove(seen.first())
        try {
            ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            ringtone?.isLooping = true
            ringtone?.play()
        } catch (_: Exception) {}
    }

    private fun silence(restoreListener: Boolean = true) {
        val oldCallId = ringing?.id
        val wasRinging = ringing != null
        ringtone?.stop(); ringtone = null; ringing = null
        if (wasRinging && restoreListener && client.incomingCallsEnabled()) {
            startForeground(81, listenerNotification(listenerStatus), ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING)
        }
        notifications.cancel(82)
        if (oldCallId != null) sendBroadcast(Intent("com.example.agentmessenger.CALL_RING_ENDED")
            .setPackage(packageName).putExtra("call_id", oldCallId))
    }
    override fun onDestroy() { silence(restoreListener = false); scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
