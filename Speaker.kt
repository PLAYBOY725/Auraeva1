package com.friday.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Text-to-speech voice of EVA. */
class Speaker(private val ctx: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx.applicationContext, this)
    @Volatile private var ready = false
    @Volatile var speaking = false
        private set
    /** Called (on a background thread) when EVA finishes speaking. */
    var whenDone: (() -> Unit)? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                speaking = true
            }

            override fun onDone(utteranceId: String?) {
                speaking = false
                whenDone?.invoke()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking = false
                whenDone?.invoke()
            }
        })
        ready = true
    }

    fun speak(text: String) {
        if (!ready || !Prefs.ttsOn(ctx)) {
            whenDone?.invoke()
            return
        }
        tts.setLanguage(Locale.forLanguageTag(Prefs.ttsLang(ctx)))
        tts.setSpeechRate(Prefs.ttsRate(ctx))
        val clean = text.replace(Regex("[*#`_>]"), "").take(3000)
        speaking = true
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "eva" + System.nanoTime())
    }

    fun stop() {
        if (ready) tts.stop()
        speaking = false
    }

    fun shutdown() {
        tts.shutdown()
    }
}
