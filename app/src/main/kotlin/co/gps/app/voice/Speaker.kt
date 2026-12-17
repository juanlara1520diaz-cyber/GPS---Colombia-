package co.gps.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import co.gps.core.voice.Announcement
import co.gps.core.voice.Priority
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Voz de navegación con el motor TTS del teléfono (funciona sin Internet si la voz en
 * español está descargada). Baja el volumen de la música mientras habla y sale por el
 * mismo canal que la música, incluido el intercomunicador Bluetooth del casco.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs)
        .build()
    private val tts = TextToSpeech(context.applicationContext, this)
    private val pending = AtomicInteger(0)
    private var currentPriority: Priority? = null

    /** null mientras arranca; luego true si hay voz en español. */
    @Volatile var ready: Boolean? = null; private set
    var language: String = ""; private set

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) { ready = false; return }
        tts.setAudioAttributes(attrs)
        val candidates = listOf(Locale("es", "CO"), Locale("es", "US"), Locale("es", "419"), Locale("es", "MX"), Locale("es", "ES"), Locale("es"))
        val ok = candidates.firstOrNull {
            tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE && tts.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE
        }
        language = ok?.toLanguageTag() ?: ""
        ready = ok != null
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = release()
            @Deprecated("Requerido por la API") override fun onError(id: String?) = release()
        })
    }

    private fun release() {
        if (pending.decrementAndGet() <= 0) {
            pending.set(0)
            currentPriority = null
            audio.abandonAudioFocusRequest(focus)
        }
    }

    /** Volumen propio de la voz, 0..1. */
    var volume = 1.0f

    fun speak(a: Announcement) {
        if (ready != true) return
        // Un aviso más importante corta al que suena; uno igual o menor espera su turno.
        val flush = currentPriority?.let { a.priority > it } ?: false
        if (flush) pending.set(0)
        audio.requestAudioFocus(focus)
        pending.incrementAndGet()
        currentPriority = maxOf(currentPriority ?: a.priority, a.priority)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        tts.speak(a.text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, a.key)
    }

    fun say(text: String) = speak(Announcement(text, Priority.INFO, "say-${System.nanoTime()}"))

    fun shutdown() {
        tts.stop(); tts.shutdown(); audio.abandonAudioFocusRequest(focus)
    }
}
