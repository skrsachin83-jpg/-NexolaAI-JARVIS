package ai.nexola

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID

/** Offline fallback voice profiles for all selectable spoken personas. */
enum class Avatar(
    val displayName: String,
    val pitch: Float,
    val speed: Float,
    val preferMale: Boolean,
    val voiceSlot: Int
) {
    JARVIS("Jarvis", 0.85f, 0.95f, true, 0),
    FRIDAY("Friday", 1.20f, 1.05f, false, 0),
    ULTRON("Ultron", 0.82f, 0.94f, true, 0),
    NEXULA("Nexula", 0.98f, 1.0f, true, 0),
    RIYA("Riya", 1.18f, 1.02f, false, 0)
}

class AvatarVoice(
    context: Context,
    private val onReady: (() -> Unit)? = null
) {
    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences("nexola_voice", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var current = Avatar.JARVIS
    private var pendingSpeech: Pair<String, Avatar>? = null

    var locale: Locale = Locale("hi", "IN")
    var onSpeakStart: ((Avatar) -> Unit)? = null
    var onSpeakDone: ((Avatar) -> Unit)? = null

    init {
        tts = TextToSpeech(appCtx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        main.post { onSpeakStart?.invoke(current) }
                    }
                    override fun onDone(utteranceId: String?) {
                        main.post { onSpeakDone?.invoke(current) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        main.post { onSpeakDone?.invoke(current) }
                    }
                })
                ready = true
                main.post {
                    onReady?.invoke()
                    val pending = pendingSpeech
                    pendingSpeech = null
                    pending?.let { speak(it.first, it.second) }
                }
            }
        }
    }

    fun speak(text: String, avatar: Avatar) {
        if (text.isBlank()) return
        current = avatar
        if (!ready) {
            pendingSpeech = text to avatar
            return
        }
        val engine = tts ?: return
        applyProfile(engine, avatar)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), UUID.randomUUID().toString())
    }

    fun stop() {
        pendingSpeech = null
        try { tts?.stop() } catch (_: Exception) {}
    }

    fun shutdown() {
        stop()
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ready = false
    }

    fun availableVoices(): List<String> = voicesForLocale().map { it.name }

    fun chooseVoice(avatar: Avatar, voiceName: String) {
        prefs.edit().putString("voice_${avatar.name}", voiceName).apply()
    }

    fun preview(avatar: Avatar) {
        val line = when (avatar) {
            Avatar.JARVIS -> "Sir, main Jarvis hoon. Boliye, main kya kar sakta hoon?"
            Avatar.FRIDAY -> "Namaste, main Friday hoon. Aapka kaam shuru karein?"
            Avatar.ULTRON -> "मैं ULTRON हूँ। मेरी आवाज़ ध्यान से सुनिए — अब बताइए, किस चुनौती का विश्लेषण करना है?"
            Avatar.NEXULA -> "Welcome Sir, Nexula is online."
            Avatar.RIYA -> "हाय जान, मैं रिया हूँ। बताइए ना, आज आपका दिन कैसा रहा?"
        }
        speak(line, avatar)
    }

    private fun applyProfile(engine: TextToSpeech, avatar: Avatar) {
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale("en", "IN"))
        }
        pickVoice(avatar)?.let { engine.voice = it }
        val rate = prefs.getFloat("tts_rate", 1f)
        val pitch = prefs.getFloat("tts_pitch", 1f)
        engine.setPitch((avatar.pitch * pitch).coerceIn(0.5f, 2f))
        engine.setSpeechRate((avatar.speed * rate).coerceIn(0.5f, 2f))
    }

    private fun voicesForLocale(): List<Voice> {
        val all = tts?.voices ?: return emptyList()
        return all.filter { it.locale.language.equals(locale.language, true) }
            .filter { !it.features.contains("notInstalled") }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.name }))
    }

    private fun pickVoice(avatar: Avatar): Voice? {
        val list = voicesForLocale()
        if (list.isEmpty()) return null

        prefs.getString("voice_${avatar.name}", null)?.let { saved ->
            list.firstOrNull { it.name == saved }?.let { return it }
        }

        val wanted = list.filter {
            val name = it.name.lowercase(Locale.ROOT)
            if (avatar.preferMale) name.contains("male") && !name.contains("female")
            else name.contains("female")
        }
        if (wanted.isNotEmpty()) return wanted[avatar.voiceSlot % wanted.size]

        return if (avatar.preferMale) list[avatar.voiceSlot % list.size]
        else list[list.size - 1 - (avatar.voiceSlot % list.size)]
    }
}
