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
 * Requests natural Gemini speech from the Cloudflare Worker, then falls back
 * automatically to the installed offline Android TTS voice.
 */
class HumanVoice(
    context: Context,
    private val workerUrl: String
) {
    private val appCtx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val local = AvatarVoice(appCtx)
    private var player: MediaPlayer? = null
    @Volatile private var requestId = 0

    var onSpeakStart: ((Avatar) -> Unit)? = null
    var onSpeakDone: ((Avatar) -> Unit)? = null

    init {
        local.onSpeakStart = { onSpeakStart?.invoke(it) }
        local.onSpeakDone = { onSpeakDone?.invoke(it) }
    }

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
                if (file != null) play(file, text, avatar) else local.speak(text, avatar)
            }
        }
    }

    fun stop() {
        requestId++
        player?.let {
            try { it.setOnPreparedListener(null); it.setOnCompletionListener(null); it.setOnErrorListener(null); it.stop() } catch (_: Exception) {}
            try { it.release() } catch (_: Exception) {}
        }
        player = null
        local.stop()
    }

    fun shutdown() {
        stop()
        local.shutdown()
        io.shutdown()
    }

    fun localVoice(): AvatarVoice = local

    private fun fetchWav(text: String, avatar: Avatar): File? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(workerUrl.trimEnd('/') + "/tts-human").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            val payload = JSONObject()
                .put("text", text.take(600))
                .put("avatar", avatar.name.lowercase())
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            if (!(connection.contentType ?: "").contains("audio", ignoreCase = true)) return null

            val file = File(appCtx.cacheDir, "nexola_tts_${System.nanoTime()}.wav")
            connection.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            if (file.length() < 1000L) {
                file.delete()
                null
            } else file
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun play(file: File, text: String, avatar: Avatar) {
        try {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            media.setDataSource(file.absolutePath)
            media.setOnPreparedListener {
                if (player !== it) {
                    it.release()
                    file.delete()
                    return@setOnPreparedListener
                }
                it.start()
                onSpeakStart?.invoke(avatar)
            }
            media.setOnCompletionListener {
                it.release()
                if (player === it) player = null
                file.delete()
                onSpeakDone?.invoke(avatar)
            }
            media.setOnErrorListener { failed, _, _ ->
                try { failed.release() } catch (_: Exception) {}
                if (player === failed) player = null
                file.delete()
                local.speak(text, avatar)
                true
            }
            media.prepareAsync()
        } catch (_: Exception) {
            try { player?.release() } catch (_: Exception) {}
            player = null
            file.delete()
            local.speak(text, avatar)
        }
    }
}
