package com.offlinemaps.phone.nav

import android.content.Context
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline Russian voice navigator backed by Android's on-device TextToSpeech engine.
 */
@Singleton
class VoiceNavigator @Inject constructor(
    @ApplicationContext private val context: Context
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready: Boolean = false
    @Volatile
    var isMuted: Boolean = false
    private var lastSpokenText: String = ""
    private var lastSpokenAtMs: Long = 0L

    init {
        runCatching {
            tts = TextToSpeech(context, this)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val ruResult = engine.setLanguage(Locale("ru", "RU"))
            ready = ruResult != TextToSpeech.LANG_MISSING_DATA &&
                ruResult != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    fun speak(text: String, force: Boolean = false) {
        if (isMuted || !ready || text.isBlank()) return
        val now = System.currentTimeMillis()
        if (!force && text == lastSpokenText && now - lastSpokenAtMs < REPEAT_COOLDOWN_MS) return
        lastSpokenText = text
        lastSpokenAtMs = now
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav_${now}")
    }

    fun toggleMute(): Boolean {
        isMuted = !isMuted
        if (isMuted) tts?.stop()
        return isMuted
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
    }

    companion object {
        private const val REPEAT_COOLDOWN_MS = 18_000L
    }
}
