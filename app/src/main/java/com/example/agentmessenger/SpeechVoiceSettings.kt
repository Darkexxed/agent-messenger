package com.example.agentmessenger

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

internal object SpeechVoiceSettings {
    fun locale(client: BridgeClient): Locale = if (client.voiceLanguage() == "es-ES") Locale.forLanguageTag("es-ES")
        else Locale.getDefault().takeIf { it.language == "en" } ?: Locale.US

    private fun matches(locale: Locale, language: String): Boolean = if (language == "es-ES") locale.language == "es" && locale.country == "ES" else locale.language == "en"

    fun available(engine: TextToSpeech, language: String = "en"): List<Voice> = engine.voices.orEmpty()
        .filter { matches(it.locale, language) && it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }
        .sortedWith(compareBy<Voice> { it.locale.language != Locale.getDefault().language }
            .thenBy { it.isNetworkConnectionRequired }.thenBy { it.locale.toLanguageTag() }.thenBy { it.name })

    fun apply(engine: TextToSpeech, client: BridgeClient): Voice? {
        val voices = available(engine, client.voiceLanguage())
        val local = locale(client)
        engine.setLanguage(local)
        val explicitlyMale = Regex("(?:^|[^a-z])(male|masculine)(?:$|[^a-z])", RegexOption.IGNORE_CASE)
        val matching = voices.filter { it.locale.language == local.language }
        val automatic = matching.sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }
            .thenBy { !explicitlyMale.containsMatchIn(it.name) }
            .thenBy { it.locale.country != local.country }
            .thenBy { it.name != engine.defaultVoice?.name }.thenByDescending { it.quality }.thenBy { it.latency }.thenBy { it.name })
            .firstOrNull()
        val selected = voices.firstOrNull { it.name == client.selectedVoice() } ?: automatic
        if (selected != null && engine.setVoice(selected) == TextToSpeech.ERROR) return null
        // Use the actual voice at its native pitch and normal rate, without styling.
        engine.setPitch(1.0f)
        engine.setSpeechRate(1.0f)
        return selected ?: engine.voice?.takeIf { matches(it.locale, client.voiceLanguage()) && it.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }
    }
}
