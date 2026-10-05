package com.example.agentmessenger

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class Conversation(
    val id: String,
    val title: String,
    val preview: String,
    val updatedAt: Long,
    val archived: Boolean,
)

data class SharedFile(val id: String, val name: String, val mime: String, val size: Long, val role: String, val timestamp: Long)
data class ChatLine(val id: String, val role: String, val text: String, val callId: String? = null, val timestamp: Long = 0, val file: SharedFile? = null)

data class BridgeStatus(val paired: Boolean, val signedIn: Boolean, val email: String?)
data class ChatReply(val threadId: String, val text: String, val title: String?)
data class ModelOption(val id: String, val label: String, val efforts: List<String>, val defaultEffort: String, val fastCallTier: String? = null)
data class IncomingCall(val id: String, val threadId: String?, val name: String, val message: String, val expiresAt: Long)

class BridgeClient(private val context: Context) {
    private val prefs = context.getSharedPreferences("agent_messenger", Context.MODE_PRIVATE)

    fun baseAddress(): String = prefs.getString("base_address", "") ?: ""
    fun selectedModel(): String = prefs.getString("model", "gpt-6.1-sol") ?: "gpt-6.1-sol"
    fun selectedEffort(): String = prefs.getString("effort", "medium") ?: "medium"
    fun incomingCallsEnabled(): Boolean = prefs.getBoolean("incoming_calls", false)
    fun setIncomingCallsEnabled(enabled: Boolean) { prefs.edit().putBoolean("incoming_calls", enabled).apply() }
    fun fastCallsEnabled(): Boolean = prefs.getBoolean("fast_calls", true)
    fun setFastCallsEnabled(enabled: Boolean) { prefs.edit().putBoolean("fast_calls", enabled).apply() }
    fun callProcessingChoice(): String = prefs.getString("call_processing", null)
        ?: prefs.getString("priority_call_model", "").orEmpty().let { if (it.isBlank()) "" else "fast:$it" }
    fun saveCallProcessingChoice(choice: String) { prefs.edit().putString("call_processing", choice).remove("priority_call_model").apply() }
    fun selectedVoice(): String = prefs.getString("speech_voice_${voiceLanguage()}", null)
        ?: if (voiceLanguage() == "en") prefs.getString("speech_voice", "").orEmpty() else ""
    fun voiceLanguage(): String = if (prefs.getString("voice_language", "en") == "es-ES") "es-ES" else "en"
    fun saveVoiceLanguage(language: String) { prefs.edit().putString("voice_language", if (language == "es-ES") language else "en").apply() }
    fun selectedVoiceEngine(): String = prefs.getString("speech_engine", "") ?: ""
    fun saveVoice(voice: String) { prefs.edit().putString("speech_voice_${voiceLanguage()}", voice).remove("voice_style").apply() }
    fun saveVoiceEngine(engine: String) { prefs.edit().putString("speech_engine", engine).remove("speech_voice").remove("speech_voice_en").remove("speech_voice_es-ES").remove("voice_style").apply() }
    fun saveInferenceSettings(model: String, effort: String) {
        prefs.edit().putString("model", model).putString("effort", effort).apply()
    }
    private fun inferenceBody(voice: Boolean = false): JSONObject {
        val body = JSONObject().put("model", selectedModel()).put("effort", selectedEffort())
        if (voice) {
            body.put("voiceLanguage", voiceLanguage())
            val choice = callProcessingChoice()
            val callModel = choice.substringAfter(':', "")
            if (callModel.isNotBlank()) body.put("model", callModel)
            body.put("priorityVoice", choice.startsWith("fast:") && callModel.isNotBlank())
        }
        return body
    }
    fun models(): List<ModelOption> {
        val data = request(baseAddress(), "/api/models", null).getJSONArray("data")
        return (0 until data.length()).map { index ->
            val item = data.getJSONObject(index)
            val efforts = item.optJSONArray("supportedReasoningEfforts") ?: JSONArray()
            ModelOption(item.getString("model"), item.optString("displayName", item.getString("model")),
                (0 until efforts.length()).map { efforts.getJSONObject(it).getString("reasoningEffort") },
                item.optString("defaultReasoningEffort", "medium"), item.optString("fastCallTier").takeUnless { it.isBlank() || it == "null" })
        }
    }

    fun isPaired(): Boolean = !baseAddress().isBlank() && !SecretVault.read(context).isNullOrBlank()

    fun clearPairing() {
        SecretVault.clear(context)
    }

    fun pair(address: String, code: String) {
        val normalized = normalizeAndValidateAddress(address)
        val reply = request(normalized, "/api/pair", JSONObject().put("code", code.trim().uppercase()), null)
        SecretVault.write(context, reply.getString("deviceToken"))
        prefs.edit().putString("base_address", "http://${reply.getString("host")}:${reply.getInt("port")}").apply()
    }

    fun status(): BridgeStatus {
        val body = request(baseAddress(), "/api/status", null)
        return BridgeStatus(true, body.optBoolean("chatgptPlan"), body.optString("email").takeIf { it.isNotBlank() && it != "null" })
    }

    fun startSignIn() {
        request(baseAddress(), "/api/auth/start", JSONObject())
    }

    fun conversations(includeArchived: Boolean): List<Conversation> {
        val all = ArrayList<Conversation>()
        for (archived in listOf(false, true)) {
            if (archived && !includeArchived) continue
            var cursor: String? = null
            var pageCount = 0
            do {
                val suffix = buildString {
                    append("?limit=100&sort=updated&archived=$archived")
                    if (cursor != null) append("&cursor=").append(enc(cursor!!))
                }
                val page = request(baseAddress(), "/api/threads$suffix", null)
                val data = page.optJSONArray("data") ?: JSONArray()
                for (index in 0 until data.length()) {
                    val item = data.optJSONObject(index) ?: continue
                    all.add(
                        Conversation(
                            id = item.optString("id"),
                            title = item.optString("name").takeUnless { it.isBlank() || it == "null" } ?: "New conversation",
                            preview = item.optString("preview"),
                            updatedAt = item.optLong("updatedAt", item.optLong("createdAt")),
                            archived = archived,
                        )
                    )
                }
                cursor = page.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
                pageCount++
            } while (cursor != null && pageCount < 100)
        }
        return all.sortedByDescending { it.updatedAt }
    }

    fun history(threadId: String): List<ChatLine> {
        val result = request(baseAddress(), "/api/threads/${enc(threadId)}", null)
        val items = result.optJSONArray("messages") ?: JSONArray()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val text = item.optString("text")
            val file = item.optJSONObject("file")?.let { parseFile(it) }
            if (text.isBlank() && file == null) null else ChatLine(item.optString("id", index.toString()), item.optString("role"), text,
                item.optString("callId").takeUnless { it.isBlank() || it == "null" }, item.optLong("timestamp"), file)
        }.distinctBy { it.id }
    }

    fun createConversation(): Conversation {
        val result = request(baseAddress(), "/api/threads", inferenceBody())
        val thread = result.optJSONObject("thread") ?: JSONObject()
        val title = thread.optString("name").takeUnless { it.isBlank() || it == "null" } ?: "New conversation"
        return Conversation(thread.optString("id"), title, "", System.currentTimeMillis() / 1000, false)
    }

    fun send(threadId: String, text: String, voice: Boolean = false): ChatReply {
        val result = request(baseAddress(), "/api/threads/${enc(threadId)}/messages", inferenceBody(voice).put("text", text).put("voice", voice), timeoutMs = 330_000)
        return ChatReply(result.optString("threadId", threadId), result.optString("text"), result.optString("name").takeUnless { it.isBlank() || it == "null" })
    }

    // Streaming is never retried automatically: a disconnected request may already be saved on the PC.
    suspend fun sendStreaming(threadId: String, text: String, voice: Boolean = false, callId: String? = null,
                              onEvent: suspend (JSONObject) -> Unit): ChatReply = withContext(Dispatchers.IO) {
        val address = normalizeAndValidateAddress(baseAddress())
        val connection = URL("$address/api/threads/${enc(threadId)}/messages").openConnection() as HttpURLConnection
        try {
            val requestBody = inferenceBody(voice).put("text", text).put("voice", voice).put("fastVoice", fastCallsEnabled())
            val payload = requestBody
                .put("callId", callId).put("stream", true).toString().toByteArray(Charsets.UTF_8)
            connection.requestMethod = "POST"
            connection.connectTimeout = 8_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(payload.size)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/x-ndjson")
            SecretVault.read(context)?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            connection.outputStream.use { it.write(payload) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val error = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val message = try { JSONObject(error).optString("error") } catch (_: Exception) { "" }
                throw IllegalStateException(message.ifBlank { "PC bridge returned HTTP $status." })
            }
            check(connection.contentType.orEmpty().contains("ndjson")) { "Update the PC bridge to enable streamed replies." }
            var reply: ChatReply? = null
            val itemTexts = linkedMapOf<String, String>()
            val finishedItems = mutableSetOf<String>()
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val event = JSONObject(line)
                    if (event.optString("type") == "error") throw IllegalStateException(event.optString("error", "Reply failed."))
                    if (event.optString("type") == "delta") {
                        val id = event.getString("itemId")
                        val text = (itemTexts[id] ?: "") + event.optString("delta")
                        itemTexts[id] = text
                        event.put("type", "item").put("text", text)
                    } else if (event.optString("type") == "item") {
                        val id = event.getString("itemId")
                        itemTexts[id] = event.optString("text")
                        if (event.optBoolean("done")) finishedItems.add(id)
                    } else if (event.optString("type") == "completed") {
                        for ((id, text) in itemTexts) if (id !in finishedItems) {
                            onEvent(JSONObject().put("type", "item").put("itemId", id).put("text", text).put("done", true))
                        }
                    }
                    onEvent(event)
                    if (event.optString("type") == "completed") {
                        reply = ChatReply(event.optString("threadId", threadId), event.optString("text"),
                            event.optString("name").takeUnless { it.isBlank() || it == "null" })
                        break
                    }
                }
            }
            reply ?: throw IllegalStateException("The reply connection ended early. Check the conversation before resending.")
        } finally { connection.disconnect() }
    }

    fun incomingCalls(): List<IncomingCall> {
        val data = request(baseAddress(), "/api/calls", null).getJSONArray("data")
        return (0 until data.length()).map { index ->
            val item = data.getJSONObject(index)
            IncomingCall(item.getString("id"), item.optString("threadId").takeUnless { it.isBlank() || it == "null" }, item.optString("name", "Agent"), item.optString("message"), item.getLong("expiresAt"))
        }
    }
    fun updateCall(id: String, state: String) { request(baseAddress(), "/api/calls/${enc(id)}", JSONObject().put("state", state)) }
    fun callState(id: String): String = request(baseAddress(), "/api/calls/${enc(id)}", null).getJSONObject("call").getString("state")
    fun callHeartbeat(id: String): String = request(baseAddress(), "/api/calls/${enc(id)}", JSONObject().put("state", "heartbeat")).getJSONObject("call").getString("state")
    fun registerOutgoingCall(threadId: String?): String = request(baseAddress(), "/api/calls/outgoing", JSONObject().put("threadId", threadId).put("name", "Agent")).getJSONObject("call").getString("id")
    fun createCallConversation(callId: String): Pair<String, String?> {
        val result = request(baseAddress(), "/api/calls/${enc(callId)}/chat", JSONObject())
        return result.getString("threadId") to result.optString("permissionThreadId").takeUnless { it.isBlank() || it == "null" }
    }
    fun interrupt(threadId: String) { request(baseAddress(), "/api/threads/${enc(threadId)}/interrupt", JSONObject()) }
    suspend fun steerVoice(threadId: String, text: String, callId: String?): Boolean = withContext(Dispatchers.IO) {
        request(baseAddress(), "/api/threads/${enc(threadId)}/steer",
            JSONObject().put("text", text).put("callId", callId).put("voiceLanguage", voiceLanguage())).optBoolean("steered")
    }

    fun renameConversation(threadId: String, name: String) {
        request(baseAddress(), "/api/threads/${enc(threadId)}/name", JSONObject().put("name", name.trim()))
    }

    fun pendingApprovals(): List<JSONObject> {
        val array = request(baseAddress(), "/api/requests", null).optJSONArray("requests") ?: JSONArray()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    fun decideApproval(id: String, decision: String) {
        request(baseAddress(), "/api/requests/${enc(id)}", JSONObject().put("decision", decision))
    }

    private fun parseFile(item: JSONObject) = SharedFile(item.getString("id"), item.getString("name"), item.optString("mime", "application/octet-stream"), item.optLong("size"), item.optString("role"), item.optLong("timestamp"))
    fun sharedFiles(threadId: String): List<SharedFile> {
        val items = request(baseAddress(), "/api/threads/${enc(threadId)}/files", null).optJSONArray("files") ?: JSONArray()
        return (0 until items.length()).map { parseFile(items.getJSONObject(it)) }
    }
    fun uploadFile(threadId: String, uri: android.net.Uri): String {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else "file"
        } ?: "file"
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val count = stream.read(buffer); if (count < 0) break; require(output.size() + count <= 20 * 1024 * 1024) { "Files must be 20 MB or smaller." }; output.write(buffer, 0, count) }
            output.toByteArray()
        } ?: error("Could not open this file.")
        val connection = URL("${normalizeAndValidateAddress(baseAddress())}/api/threads/${enc(threadId)}/files?name=${enc(name)}").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"; connection.connectTimeout = 8000; connection.readTimeout = 60000; connection.doOutput = true
            connection.setRequestProperty("Content-Type", resolver.getType(uri) ?: "application/octet-stream")
            SecretVault.read(context)?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            connection.setFixedLengthStreamingMode(bytes.size); connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val result = JSONObject((if (status in 200..299) connection.inputStream else connection.errorStream).bufferedReader().use { it.readText() })
            check(status in 200..299) { result.optString("error", "Upload failed.") }
            return result.getString("input")
        } finally { connection.disconnect() }
    }
    fun previewFile(file: SharedFile): ByteArray {
        val limit = 20 * 1024 * 1024
        require(file.size <= limit) { "This file is too large to preview." }
        val connection = URL("${normalizeAndValidateAddress(baseAddress())}/api/files/${enc(file.id)}").openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8000
            connection.readTimeout = 60000
            SecretVault.read(context)?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            check(connection.responseCode == 200) { "The file could not be opened. Check your PC connection." }
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(output.size() + count <= limit) { "This file is too large to preview." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally { connection.disconnect() }
    }
    fun saveFile(file: SharedFile, destination: android.net.Uri) {
        val connection = URL("${normalizeAndValidateAddress(baseAddress())}/api/files/${enc(file.id)}").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000; connection.readTimeout = 60000
            SecretVault.read(context)?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            check(connection.responseCode == 200) { "The file could not be downloaded." }
            val output = context.contentResolver.openOutputStream(destination) ?: error("Could not save the file.")
            output.use { sink -> connection.inputStream.use { it.copyTo(sink) } }
        } finally { connection.disconnect() }
    }

    private fun request(
        base: String,
        path: String,
        body: JSONObject?,
        token: String? = SecretVault.read(context),
        timeoutMs: Int = 20_000,
    ): JSONObject {
        val address = normalizeAndValidateAddress(base)
        val connection = URL("$address$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.connectTimeout = 8_000
            connection.readTimeout = timeoutMs
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val contentType = connection.contentType.orEmpty()
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val payload = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (!contentType.contains("json", ignoreCase = true)) {
                throw IllegalStateException("The PC bridge returned a web page instead of JSON. Keep start-bridge.cmd running on the PC, then retry.")
            }
            val json = if (payload.isBlank()) JSONObject() else JSONObject(payload)
            if (status !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "PC bridge returned HTTP $status." })
            return json
        } finally {
            connection.disconnect()
        }
    }

    private fun normalizeAndValidateAddress(value: String): String {
        val input = value.trim().removeSuffix("/")
        val url = URL(if (input.contains("://")) input else "http://$input")
        require(url.protocol == "http" && url.port in 1..65535) { "Use the bridge address shown on the PC, such as http://100.x.x.x:8765." }
        require(url.host.matches(Regex("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}"))) { "Enter the numeric Tailscale IPv4 address printed by the PC bridge." }
        val addresses = InetAddress.getAllByName(url.host)
        require(addresses.isNotEmpty() && addresses.all { address ->
            val bytes = address.address
            address is Inet4Address && (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xc0) == 0x40
        }) { "The bridge address must resolve only to a Tailscale 100.64.0.0/10 IPv4 address." }
        return "http://${url.host}:${url.port}"
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}

private object SecretVault {
    private const val PREFS = "agent_messenger"
    private const val KEY_ALIAS = "agent_messenger_bridge_key"

    fun read(context: Context): String? {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("secret", null) ?: return null
        return try {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val ivSize = bytes[0].toInt()
            val iv = bytes.copyOfRange(1, ivSize + 1)
            val encrypted = bytes.copyOfRange(ivSize + 1, bytes.size)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun write(context: Context, value: String) {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = byteArrayOf(iv.size.toByte()) + iv + encrypted
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("secret", Base64.encodeToString(packed, Base64.NO_WRAP))
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("secret").apply()
    }

    private fun key(): java.security.Key {
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing != null) return existing
        val generator = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }
}
