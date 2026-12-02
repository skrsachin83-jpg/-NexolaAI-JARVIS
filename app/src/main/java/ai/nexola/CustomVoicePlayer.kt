package ai.nexola

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Plays only the avatar's assigned Google Custom Voice from the Nexola Worker.
 * No Android TextToSpeech or alternate voice fallback is used.
 */
class CustomVoicePlayer(
    private val context: Context,
    private val workerBaseUrl: String,
    private val origin: String
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var audioFile: File? = null

    fun speak(
        text: String,
        avatar: String = "jarvis",
        onStart: () -> Unit,
        onComplete: (String?) -> Unit
    ) {
        stop()
        thread(name = "nexola-custom-voice") {
            var connection: HttpURLConnection? = null
            try {
                val payload = JSONObject()
                    .put("avatar", avatar)
                    .put("text", text)

                connection = (URL("$workerBaseUrl/tts-human/$avatar")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 65000
                    doOutput = true
                    setRequestProperty("Origin", origin)
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                connection.outputStream.use {
                    it.write(payload.toString().toByteArray(Charsets.UTF_8))
                }

                val code = connection.responseCode
                if (code !in 200..299) {
                    val body = (connection.errorStream ?: connection.inputStream)
                        .bufferedReader().use { it.readText() }
                    val detail = try {
                        val json = JSONObject(body)
                        json.optString("error").ifBlank { body.take(240) } +
                            json.optString("detail").takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    } catch (_: Exception) {
                        body.take(300)
                    }
                    throw IllegalStateException("Custom Voice HTTP $code: $detail")
                }

                val bytes = connection.inputStream.use { it.readBytes() }
                if (bytes.size < 44 ||
                    String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) {
                    throw IllegalStateException("Worker ने valid WAV audio नहीं लौटाया।")
                }

                val file = File(context.cacheDir, "nexola_custom_voice.wav")
                file.writeBytes(bytes)
                audioFile = file

                main.post {
                    try {
                        val mp = MediaPlayer()
                        player = mp
                        mp.setDataSource(file.absolutePath)
                        mp.setOnPreparedListener {
                            try {
                                onStart()
                                it.start()
                            } catch (e: Exception) {
                                release()
                                onComplete("Audio playback शुरू नहीं हो सका: ${e.message}")
                            }
                        }
                        mp.setOnCompletionListener {
                            release()
                            onComplete(null)
                        }
                        mp.setOnErrorListener { _, what, extra ->
                            release()
                            onComplete("Audio playback error ($what/$extra)")
                            true
                        }
                        mp.prepareAsync()
                    } catch (e: Exception) {
                        release()
                        onComplete("Audio player error: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                val message = e.message ?: "Custom Voice request failed"
                main.post { onComplete(message) }
            } finally {
                connection?.disconnect()
            }
        }
    }

    fun stop() {
        main.post { release() }
    }

    private fun release() {
        try { player?.setOnCompletionListener(null); player?.setOnErrorListener(null); player?.release() } catch (_: Exception) {}
        player = null
        try { audioFile?.delete() } catch (_: Exception) {}
        audioFile = null
    }
}
