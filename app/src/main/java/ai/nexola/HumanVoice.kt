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
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val warmIo = Executors.newSingleThreadExecutor()
    private var player: MediaPlayer? = null
    @Volatile private var requestId = 0
    @Volatile private var lastFailure = "TTS request failed without a provider response."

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
            val file = fetchWav(text, avatar)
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
        val cached = quickFile(text, avatar)
        if (cached.exists() && cached.length() > 1000L) {
            play(cached, text, avatar, deleteAfter = false)
        } else {
            speak(text, avatar)
        }
    }

    fun prefetchQuick(text: String, avatar: Avatar) {
        if (text.isBlank()) return
        val target = quickFile(text, avatar)
        if (target.exists() && target.length() > 1000L) return
        warmIo.execute { if (!target.exists()) fetchWav(text, avatar, target) }
    }

    private fun quickFile(text: String, avatar: Avatar): File =
        File(appCtx.cacheDir, "quick_strict_v1_${avatar.name}_${text.hashCode()}.wav")

    fun stop() {
        requestId++
        player?.let {
            try { it.setOnPreparedListener(null); it.setOnCompletionListener(null); it.setOnErrorListener(null); it.stop() } catch (_: Exception) {}
            try { it.release() } catch (_: Exception) {}
        }
        player = null
    }

    fun shutdown() {
        stop()
        io.shutdown()
        warmIo.shutdown()
    }

    private fun fetchWav(text: String, avatar: Avatar, dest: File? = null): File? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(workerUrl.trimEnd('/') + "/tts-human").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 65000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject()
                .put("text", text.take(600))
                .put("avatar", avatar.name.lowercase())
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                val detail = try { (connection.errorStream ?: connection.inputStream).bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
                lastFailure = when (status) {
                    429 -> "Gemini TTS rate limit/quota rejected this avatar's request (HTTP 429)." +
                        if (detail.isBlank()) " Retry after the provider quota resets." else " " + detail.take(280)
                    503, 502, 504 -> "Gemini TTS is temporarily unavailable (HTTP $status)." +
                        if (detail.isBlank()) "" else " " + detail.take(280)
                    else -> "TTS provider HTTP " + status +
                        if (detail.isBlank()) "" else ": " + detail.take(320)
                }
                return null
            }
            val contentType = connection.contentType ?: ""
            if (!contentType.contains("audio", ignoreCase = true)) {
                val detail = try { connection.inputStream.bufferedReader().use { it.readText() } } catch (_: Exception) { "" }
                lastFailure = "TTS returned non-audio response (" + contentType + ")" + if (detail.isBlank()) "" else ": " + detail.take(240)
                return null
            }
            lastFailure = "TTS response received but audio could not be saved."

            val file = if (dest != null) File(dest.path + ".part") else File(appCtx.cacheDir, "nexola_tts_${System.nanoTime()}.wav")
            connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            if (file.length() < 1000L) {
                file.delete()
                null
            } else if (dest != null) {
                if (file.renameTo(dest)) dest else { file.delete(); null }
            } else file
        } catch (e: Exception) {
            lastFailure = ("TTS network/read error: " + (e.message ?: e.javaClass.simpleName)).take(360)
            null
        } finally {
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
}
