package com.anhemmadrid.hydratracker

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Vietnamese TTS from the phone. Each new sentence replaces the one being read (spec). */
class Speech(context: Context, private val onUnavailable: () -> Unit) {
    private var ready = false
    private var pending: String? = null
    private var available = true
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        available = status == TextToSpeech.SUCCESS && run {
            val result = tts.setLanguage(Locale.forLanguageTag("vi-VN"))
            result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        }
        ready = true
        if (available) tts.setSpeechRate(0.9f)
        pending?.let { pending = null; speak(it) }
    }

    fun speak(text: String) {
        if (!ready) { pending = text; return }
        if (!available) { onUnavailable(); return }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hydra")
    }

    fun stop() {
        pending = null
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()
}
