package ai.nexola

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Requests the selected avatar audio from the Cloudflare Worker. Strict Voice Lock:
 * this class never initializes or calls Android device TTS as a fallback.
 */
class HumanVoice(
    context: Context,
    private val workerUrl: String
) {
    private val appCtx = context.applicationContext
    private val voicePrefs = appCtx.getSharedPreferences("human_voice_cache", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val warmIo = Executors.newSingleThreadExecutor()
    private var player: MediaPlayer? = null
    @Volatile private var activeConnection: HttpURLConnection? = null
    @Volatile private var requestId = 0
    @Volatile private var lastFailure = "TTS request failed without a provider response."
    @Volatile private var quotaBlockedUntil = 0L

    init {
        val now = System.currentTimeMillis()
        appCtx.cacheDir.listFiles()?.forEach { file ->
            val name = file.name
            if (name.startsWith("quick_strict_v1_") ||
                (name.startsWith("nexola_tts_") && name.endsWith(".wav")) ||
                (name.startsWith("quick_strict_v2_") && now - file.lastModified() > QUICK_CACHE_MAX_AGE_MS)
            ) file.delete()
        }
    }

    var onSpeakStart: ((Avatar) -> Unit)? = null
    var onSpeakDone: ((Avatar) -> Unit)? = null
    var onSpeakError: ((Avatar, String) -> Unit)? = null

    /**
     * Strict voice lock: every spoken line must come from the Worker profile
     * assigned to this avatar. Network/provider failure is fail-closed; never
     * substitute Android's device-default TTS voice.
     */
    fun speak(text: String, avatar: Avatar) {
        if (text.isBlank()) return
        stop()
        val id = ++requestId
        io.execute {
            val file = fetchWav(text, avatar, requestToken = id)
            main.post {
                if (id != requestId) {
                    file?.delete()
                    return@post
                }
                if (file != null) play(file, text, avatar)
                else onSpeakError?.invoke(avatar, lastFailure)
            }
        }
    }

    fun speakQuick(text: String, avatar: Avatar) {
        if (text.isBlank()) return
        stop()
        val voiceId = latestVoiceId(avatar)
        val cached = voiceId?.let { quickFile(text, avatar, it) }
        if (cached != null && isFreshQuickFile(cached)) {
            play(cached, text, avatar, deleteAfter = false)
        } else {
            // A user-initiated utterance is always attempted, even during the
            // prefetch cooldown. It never substitutes another voice.
            speak(text, avatar)
        }
    }

    fun prefetchQuick(text: String, avatar: Avatar) {
        if (text.isBlank() || System.currentTimeMillis() < quotaBlockedUntil) return
        val cached = latestVoiceId(avatar)?.let { quickFile(text, avatar, it) }
        if (cached != null && isFreshQuickFile(cached)) return
        warmIo.execute {
            if (System.currentTimeMillis() >= quotaBlockedUntil) {
                val latest = latestVoiceId(avatar)?.let { quickFile(text, avatar, it) }
                if (latest == null || !isFreshQuickFile(latest)) fetchWav(text, avatar, quickCache = true)
            }
        }
    }

    private fun latestVoiceId(avatar: Avatar): String? =
        voicePrefs.getString("voice_id_${avatar.name}", null)?.takeIf { VOICE_ID_PATTERN.matches(it) }

    private fun quickFile(text: String, avatar: Avatar, voiceId: String): File =
        File(appCtx.cacheDir, "quick_strict_v2_${avatar.name}_${voiceId}_${text.hashCode()}.wav")

    private fun isFreshQuickFile(file: File): Boolean =
        file.exists() && file.length() > 1000L &&
            System.currentTimeMillis() - file.lastModified() <= QUICK_CACHE_MAX_AGE_MS

    fun stop() {
        requestId++
        player?.let {
            try { it.setOnPreparedListener(null); it.setOnCompletionListener(null); it.setOnErrorListener(null); it.stop() } catch (_: Exception) {}
            try { it.release() } catch (_: Exception) {}
        }
        player = null
        val connection = activeConnection
        activeConnection = null
        try { connection?.disconnect() } catch (_: Exception) {}
    }

    fun shutdown() {
        stop()
        io.shutdown()
        warmIo.shutdown()
    }

    private fun fetchWav(text: String, avatar: Avatar, dest: File? = null, quickCache: Boolean = false, requestToken: Int? = null): File? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(workerUrl.trimEnd('/') + "/tts-human/" + avatar.name.lowercase()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 65000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            activeConnection = connection
            if (requestToken != null && requestToken != requestId) {
                connection.disconnect()
                if (activeConnection === connection) activeConnection = null
                return null
            }
            val payload = JSONObject()
                .put("text", text.take(600))
                .put("avatar", avatar.name.lowercase())
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                val body = try { (connection.errorStream ?: connection.inputStream).bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
                if (status == 429) {
                    val detail = try {
                        val json = JSONObject(body)
                        json.optString("detail").ifBlank { json.optString("error") }.ifBlank { "Gemini voice quota reached" }
                    } catch (_: Exception) { body.take(320).ifBlank { "Gemini voice quota reached" } }
                    quotaBlockedUntil = System.currentTimeMillis() + QUOTA_PREFETCH_COOLDOWN_MS
                    lastFailure = "Gemini voice quota पूरी है (HTTP 429): ${detail}. करीब 13:30 IST पर reset होगी।"
                } else {
                    val json = try { JSONObject(body) } catch (_: Exception) { null }
                    val reason = json?.optString("detail")?.takeIf { it.isNotBlank() }
                        ?: json?.optString("error")?.takeIf { it.isNotBlank() }
                        ?: body.take(320)
                    lastFailure = "TTS provider HTTP " + status + if (reason.isBlank()) "" else ": " + reason
                }
                return null
            }
            val voiceId = connection.getHeaderField("X-NexolaAI-Voice")
                ?.trim()?.takeIf { VOICE_ID_PATTERN.matches(it) }
            if (voiceId != null) {
                voicePrefs.edit().putString("voice_id_${avatar.name}", voiceId).apply()
            }
            val contentType = connection.contentType ?: ""
            if (!contentType.contains("audio", ignoreCase = true)) {
                val detail = try { connection.inputStream.bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
                lastFailure = "TTS returned non-audio response (" + contentType + ")" + if (detail.isBlank()) "" else ": " + detail.take(240)
                return null
            }
            lastFailure = "TTS response received but audio could not be saved."

            val finalDest = when {
                quickCache -> voiceId?.let { quickFile(text, avatar, it) }
                dest != null -> dest
                else -> null
            }
            if (quickCache && finalDest == null) {
                lastFailure = "Quick voice cache requires the X-NexolaAI-Voice response header."
                return null
            }
            val file = if (finalDest != null) File(finalDest.path + ".part")
                else File(appCtx.cacheDir, "nexola_tts_${System.nanoTime()}.wav")
            connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            if (file.length() < 1000L) {
                file.delete()
                null
            } else if (finalDest != null) {
                if (file.renameTo(finalDest)) finalDest else { file.delete(); null }
            } else file
        } catch (e: Exception) {
            lastFailure = ("TTS network/read error: " + (e.message ?: e.javaClass.simpleName)).take(360)
            null
        } finally {
            if (activeConnection === connection) activeConnection = null
            connection?.disconnect()
        }
    }

    private fun play(file: File, text: String, avatar: Avatar, deleteAfter: Boolean = true) {
        try {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            media.setVolume(1f, 1f)
            media.setDataSource(file.absolutePath)
            media.setOnPreparedListener {
                if (player !== it) {
                    it.release()
                    if (deleteAfter) file.delete()
                    return@setOnPreparedListener
                }
                it.start()
                onSpeakStart?.invoke(avatar)
            }
            media.setOnCompletionListener {
                it.release()
                if (player === it) player = null
                if (deleteAfter) file.delete()
                onSpeakDone?.invoke(avatar)
            }
            media.setOnErrorListener { failed, what, extra ->
                try { failed.release() } catch (_: Exception) {}
                if (player === failed) player = null
                file.delete()
                onSpeakError?.invoke(avatar, "Locked avatar audio playback failed (MediaPlayer what=$what extra=$extra).")
                true
            }
            media.prepareAsync()
        } catch (_: Exception) {
            try { player?.release() } catch (_: Exception) {}
            player = null
            file.delete()
            onSpeakError?.invoke(avatar, "Locked voice playback could not start.")
        }
    }

    companion object {
        private const val QUICK_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
        private const val QUOTA_PREFETCH_COOLDOWN_MS = 10L * 60L * 1000L
        private val VOICE_ID_PATTERN = Regex("^voice_[A-Za-z0-9_-]{3,160}$")
    }
}
