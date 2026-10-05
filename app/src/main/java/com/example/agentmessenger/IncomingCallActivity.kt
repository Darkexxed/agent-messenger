package com.example.agentmessenger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import com.example.agentmessenger.ui.theme.AgentMessengerTheme
import kotlinx.coroutines.*

/** A ringing screen, not an answered call. Showing it never starts the microphone. */
class IncomingCallActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var handled = false
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, event: Intent?) {
            if (event?.getStringExtra("call_id") == intent.getStringExtra("call_id")) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("call_id") ?: run { finish(); return }
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        registerReceiver(receiver, IntentFilter("com.example.agentmessenger.CALL_RING_ENDED"), Context.RECEIVER_NOT_EXPORTED)
        registered = true
        setContent {
            AgentMessengerTheme {
                BackHandler { decline(id) }
                IncomingAgentCallScreen(intent.getStringExtra("name") ?: "Agent", onAnswer = {
                    if (!handled) {
                        handled = true
                        startActivity(Intent(this, VoiceCallActivity::class.java).putExtras(intent))
                        finish()
                    }
                }, onDecline = { decline(id) })
            }
        }
        // The local deadline also closes a missed call if the PC connection drops.
        val deadline = intent.getLongExtra("expires_at", System.currentTimeMillis() + 60_000)
        scope.launch {
            launch { delay((deadline - System.currentTimeMillis()).coerceAtLeast(0)); if (!handled) finish() }
            while (isActive && !handled) {
                try {
                    val state = withContext(Dispatchers.IO) { BridgeClient(applicationContext).callState(id) }
                    if (state != "ringing") { finish(); break }
                } catch (_: Exception) { /* The local expiry still removes the screen. */ }
                delay(1200)
            }
        }
    }

    private fun decline(id: String) {
        if (handled) return
        handled = true
        startService(Intent(this, IncomingCallService::class.java).setAction("decline").putExtra("call_id", id))
        finish()
    }

    override fun onDestroy() {
        if (registered) unregisterReceiver(receiver)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(false); setTurnScreenOn(false)
        scope.cancel()
        super.onDestroy()
    }
}
