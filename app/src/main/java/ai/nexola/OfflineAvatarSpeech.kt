package ai.nexola

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice

/**
 * Same-avatar free device TTS. A user's explicitly saved+enabled offline voice
 * is preferred; otherwise a language/gender-hint matcher chooses an offline
 * voice and the avatar's pitch/rate preserve its speaking character.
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
        val savedName = prefs.getString("offline_voice_voice_name_${avatar.name}", null)
        val savedAndEnabled = prefs.getBoolean("offline_voice_is_set_${avatar.name}", false) &&
            prefs.getBoolean("offline_voice_offline_enabled_${avatar.name}", false) &&
            !savedName.isNullOrBlank()
        val profile = FreeVoiceMatcher.profile(avatar)

        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            val tts = engine ?: return@TextToSpeech
            if (token != generation) { tts.shutdown(); return@TextToSpeech }
            activeEngine = tts
            if (status != TextToSpeech.SUCCESS) {
                activeEngine = null
                tts.shutdown()
                failed("Free device TTS engine शुरू नहीं हुआ।")
                return@TextToSpeech
            }

            val available = tts.voices.orEmpty().filterNot { it.isNetworkConnectionRequired }
            val candidates = available.map { voice ->
                FreeVoiceCandidate(
                    name = voice.name,
                    localeTag = voice.locale.toLanguageTag(),
                    features = voice.features.orEmpty(),
                    quality = voice.quality,
                    requiresNetwork = voice.isNetworkConnectionRequired
                )
            }
            val rankedNames = FreeVoiceMatcher.rank(candidates, avatar, text).map { it.name }
            val byName = available.associateBy { it.name }
            val ordered = mutableListOf<Voice>()
            if (savedAndEnabled) savedName?.let(byName::get)?.let { ordered.add(it) }
            rankedNames.forEach { name -> byName[name]?.let { ordered.add(it) } }
            val uniqueOrdered = ordered.distinctBy { it.name }

            var selected: Voice? = null
            for (candidate in uniqueOrdered) {
                if (tts.setVoice(candidate) != TextToSpeech.ERROR) {
                    selected = candidate
                    break
                }
            }
            if (selected == null) {
                activeEngine = null
                tts.shutdown()
                failed("इस फोन में इस character के लिए कोई usable offline TTS voice उपलब्ध नहीं है।")
                return@TextToSpeech
            }

            val pitch = if (savedAndEnabled) prefs.getFloat("offline_voice_pitch_${avatar.name}", profile.pitch) else profile.pitch
            val rate = if (savedAndEnabled) prefs.getFloat("offline_voice_rate_${avatar.name}", profile.rate) else profile.rate
            tts.setPitch(pitch)
            tts.setSpeechRate(rate)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (token == generation) started()
                }
                override fun onDone(utteranceId: String?) {
                    if (token == generation) {
                        activeEngine = null
                        tts.shutdown()
                        completed()
                    }
                }
                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) {
                    if (token == generation) {
                        activeEngine = null
                        tts.shutdown()
                        failed("Free device TTS playback failed.")
                    }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (token == generation) {
                        activeEngine = null
                        tts.shutdown()
                        failed("Free device TTS playback failed ($errorCode).")
                    }
                }
            })
            val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "free_${avatar.name}_${System.nanoTime()}")
            if (result == TextToSpeech.ERROR) {
                activeEngine = null
                tts.shutdown()
                failed("Free device TTS playback शुरू नहीं हो सका।")
            }
        }
    }
}
