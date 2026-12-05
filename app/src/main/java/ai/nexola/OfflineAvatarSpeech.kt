package ai.nexola

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.widget.Toast
import java.util.Locale

/**
 * Explicit opt-in offline speech. The engine is never allowed to speak with its
 * default voice: a saved, named, offline Voice must be found and selected first.
 */
object OfflineAvatarSpeech {
    @Volatile private var generation = 0
    @Volatile private var activeEngine: TextToSpeech? = null

    @Synchronized
    fun stop() {
        generation++
        val engine = activeEngine
        activeEngine = null
        try { engine?.stop() } catch (_: Exception) {}
        try { engine?.shutdown() } catch (_: Exception) {}
    }

    fun speak(
        context: Context,
        avatar: Avatar,
        text: String,
        started: () -> Unit,
        completed: () -> Unit,
        failed: (String) -> Unit
    ) {
        stop()
        val token = generation
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("nexolaai", Context.MODE_PRIVATE)
        val name = prefs.getString("offline_voice_voice_name_${avatar.name}", null)
        val isSet = prefs.getBoolean("offline_voice_is_set_${avatar.name}", false)
        val isEnabled = prefs.getBoolean("offline_voice_offline_enabled_${avatar.name}", false)
        if (!isSet || !isEnabled || name.isNullOrBlank()) {
            Toast.makeText(context, "Offline voice अभी सेट नहीं है। Voice Studio में पहले आवाज़ चुनें।", Toast.LENGTH_SHORT).show()
            failed("Offline voice is not saved and enabled in Offline Avatar Voice Studio.")
            return
        }
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            val tts = engine ?: return@TextToSpeech
            if (token != generation) { tts.shutdown(); return@TextToSpeech }
            activeEngine = tts
            if (status != TextToSpeech.SUCCESS) {
                activeEngine = null
                tts.shutdown()
                failed("Offline Text-to-Speech engine शुरू नहीं हुआ।")
                return@TextToSpeech
            }
            val voice: Voice? = tts.voices?.firstOrNull {
                it.name == name && !it.isNetworkConnectionRequired
            }
            if (voice == null || tts.setVoice(voice) == TextToSpeech.ERROR) {
                tts.shutdown()
                failed("सेव की हुई offline आवाज़ इस फोन पर उपलब्ध नहीं है। Voice Studio में दोबारा चुनें।")
                return@TextToSpeech
            }
            tts.setPitch(prefs.getFloat("offline_voice_pitch_${avatar.name}", 1f))
            tts.setSpeechRate(prefs.getFloat("offline_voice_rate_${avatar.name}", 1f))
            tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { if (token == generation) started() }
                override fun onDone(utteranceId: String?) { if (token == generation) { activeEngine = null; tts.shutdown(); completed() } }
                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) { if (token == generation) { activeEngine = null; tts.shutdown(); failed("Offline voice playback failed.") } }
                override fun onError(utteranceId: String?, errorCode: Int) { if (token == generation) { activeEngine = null; tts.shutdown(); failed("Offline voice playback failed ($errorCode).") } }
            })
            val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "offline_${avatar.name}_${System.nanoTime()}")
            if (result == TextToSpeech.ERROR) {
                activeEngine = null
                tts.shutdown()
                failed("Offline voice playback शुरू नहीं हो सका।")
            }
        }
    }
}
