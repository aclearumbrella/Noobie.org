package org.noobie.app.alerts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Speaks alerts using the phone's built-in text-to-speech (works offline once the
 * voice is installed). Music and other audio get quieter ("ducked") while it talks.
 *
 * Urgent messages cut in front of anything being said; normal ones wait their turn.
 */
object Voice {

    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = mutableListOf<Pair<String, Boolean>>()
    private var audio: AudioManager? = null

    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusRequest: AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()

    fun init(context: Context) {
        if (tts != null) return
        val appContext = context.applicationContext
        audio = appContext.getSystemService(AudioManager::class.java)
        tts = TextToSpeech(appContext) { status -> onReady(status) }
    }

    private fun onReady(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) return
        engine.language = Locale.US
        engine.setAudioAttributes(attributes)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                if (!engine.isSpeaking) audio?.abandonAudioFocusRequest(focusRequest)
            }

            @Deprecated("Required by the older API")
            override fun onError(utteranceId: String?) {
                audio?.abandonAudioFocusRequest(focusRequest)
            }
        })
        ready = true
        pending.forEach { (text, urgent) -> speak(text, urgent) }
        pending.clear()
    }

    /** Say something. urgent = interrupt whatever is being said. */
    fun speak(text: String, urgent: Boolean = false) {
        val engine = tts
        if (!ready || engine == null) {
            if (pending.size < 5) pending.add(text to urgent)
            return
        }
        audio?.requestAudioFocus(focusRequest)
        engine.speak(
            text,
            if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
            null,
            "noobie-${System.nanoTime()}",
        )
    }
}
