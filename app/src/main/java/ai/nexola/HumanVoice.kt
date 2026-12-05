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
    private val quotaGate = CloudVoiceQuotaGate({ clockMillis() }, voicePrefs.getLong(QUOTA_BLOCKED_UNTIL_KEY, 0L))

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
    var onCloudStatus: ((String) -> Unit)? = null
    fun cloudVoiceStatus(): String = if (quotaGate.hasBlockHistory) LIMIT_STATUS else CLOUD_ON_STATUS
    private fun clockMillis(): Long = System.currentTimeMillis()
    private fun publishCloudStatus(status: String) { main.post { onCloudStatus?.invoke(status) } }
    private fun persistQuotaState() { voicePrefs.edit().putLong(QUOTA_BLOCKED_UNTIL_KEY, quotaGate.blockedUntilMillis).apply() }

    /**
     * Strict voice lock: every spoken line must come from the Worker profile
     * assigned to this avatar. Network/provider failure is fail-closed; never
     * substitute Android's device-default TTS voice.
     */
    fun speak(text: String, avatar: Avatar) {
        if (text.isBlank()) return
        stop()
        val id = ++requestId
        if (quotaGate.shouldUseOffline()) {
            lastFailure = "Gemini voice limit reached; using this character's saved offline voice."
            publishCloudStatus(LIMIT_STATUS)
            main.post { if (id == requestId) onSpeakError?.invoke(avatar, lastFailure) }
            return
        }
        io.execute {
            val file = fetchWav(text, avatar, requestToken = id)
            main.post {
                if (id != requestId) { file?.delete(); return@post }
                if (file != null) play(file, text, avatar) else onSpeakError?.invoke(avatar, lastFailure)
            }
        }
    }

    fun speakQuick(text: String, avatar: Avatar) {
        if (text.isBlank()) return
        stop()
        if (quotaGate.hasBlockHistory) { speak(text, avatar); return }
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
        if (text.isBlank() || quotaGate.hasBlockHistory) return
        val cached = latestVoiceId(avatar)?.let { quickFile(text, avatar, it) }
        if (cached != null && isFreshQuickFile(cached)) return
        warmIo.execute {
            if (!quotaGate.hasBlockHistory) {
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
                quotaGate.onCloudFailure()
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
                val responseJson = try { JSONObject(body) } catch (_: Exception) { null }
                val code = responseJson?.optString("code").orEmpty()
                if (status == 429 && code in QUOTA_ERROR_CODES) {
                    val detail = responseJson?.optString("error")?.ifBlank { "Gemini voice quota reached" }
                        ?: body.take(320).ifBlank { "Gemini voice quota reached" }
                    quotaGate.onQuotaReached(); persistQuotaState(); publishCloudStatus(LIMIT_STATUS)
                    lastFailure = "Gemini voice limit reached (HTTP 429): $detail"
                } else {
                    quotaGate.onCloudFailure()
                    val reason = responseJson?.optString("detail")?.takeIf { it.isNotBlank() }
                        ?: responseJson?.optString("error")?.takeIf { it.isNotBlank() }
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
                quotaGate.onCloudFailure()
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
                quotaGate.onCloudFailure()
                lastFailure = "Quick voice cache requires the X-NexolaAI-Voice response header."
                return null
            }
            val file = if (finalDest != null) File(finalDest.path + ".part")
                else File(appCtx.cacheDir, "nexola_tts_${System.nanoTime()}.wav")
            connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            if (file.length() < 1000L) {
                file.delete()
                quotaGate.onCloudFailure()
                null
            } else if (finalDest != null) {
                if (file.renameTo(finalDest)) finalDest else { file.delete(); quotaGate.onCloudFailure(); null }
            } else {
                quotaGate.onCloudSuccess(); persistQuotaState(); publishCloudStatus(CLOUD_ON_STATUS)
                file
            }
        } catch (e: Exception) {
            quotaGate.onCloudFailure()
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
        private const val QUICK_CACHE_MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L
        private const val QUOTA_BLOCKED_UNTIL_KEY = "cloud_voice_blocked_until"
        private const val CLOUD_ON_STATUS = "Cloud voice ON"
        private const val LIMIT_STATUS = "Limit reached - offline voice"
        private val QUOTA_ERROR_CODES = setOf("GEMINI_QUOTA", "TTS_DAILY_CAP")
        private val VOICE_ID_PATTERN = Regex("^voice_[A-Za-z0-9_-]{3,160}$")
    }
}
