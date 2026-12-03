package ai.nexola

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Plays only the avatar's assigned Google Custom Voice from the Nexola Worker.
 * No alternate voice provider or system voice fallback is used.
 */
class CustomVoicePlayer(
    private val context: Context,
    private val workerBaseUrl: String,
    private val origin: String
) {
    private val main = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var activeAudioFile: File? = null

    fun speak(
        text: String,
        avatar: String = "jarvis",
        onStart: () -> Unit,
        onComplete: (String?) -> Unit
    ) {
        val requestGeneration = generation.incrementAndGet()
        val file = File(context.cacheDir, "nexola_voice_${requestGeneration}.wav")

        main.post {
            if (generation.get() == requestGeneration) releaseCurrent()
        }

        thread(name = "nexola-custom-voice-${requestGeneration}") {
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
                if (generation.get() != requestGeneration) {
                    file.delete()
                    return@thread
                }
                if (bytes.size < 44 ||
                    String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) {
                    throw IllegalStateException("Worker ने valid WAV audio नहीं लौटाया।")
                }

                file.writeBytes(bytes)
                if (generation.get() != requestGeneration) {
                    file.delete()
                    return@thread
                }

                main.post {
                    if (generation.get() != requestGeneration) {
                        file.delete()
                        return@post
                    }

                    var mp: MediaPlayer? = null
                    try {
                        if (generation.get() != requestGeneration) {
                            file.delete()
                            return@post
                        }
                        releaseCurrent()
                        val created = MediaPlayer()
                        mp = created
                        player = created
                        activeAudioFile = file
                        created.setDataSource(file.absolutePath)
                        created.setOnPreparedListener { prepared ->
                            if (generation.get() != requestGeneration) {
                                releaseSpecific(prepared, file)
                                return@setOnPreparedListener
                            }
                            try {
                                onStart()
                                prepared.start()
                            } catch (e: Exception) {
                                releaseSpecific(prepared, file)
                                if (generation.get() == requestGeneration) {
                                    onComplete("Audio playback शुरू नहीं हो सका: ${e.message}")
                                }
                            }
                        }
                        created.setOnCompletionListener { completed ->
                            releaseSpecific(completed, file)
                            if (generation.get() == requestGeneration) onComplete(null)
                        }
                        created.setOnErrorListener { failed, what, extra ->
                            releaseSpecific(failed, file)
                            if (generation.get() == requestGeneration) {
                                onComplete("Audio playback error ($what/$extra)")
                            }
                            true
                        }
                        created.prepareAsync()
                    } catch (e: Exception) {
                        mp?.let { releaseSpecific(it, file) } ?: file.delete()
                        if (generation.get() == requestGeneration) {
                            onComplete("Audio player error: ${e.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                file.delete()
                val message = e.message ?: "Custom Voice request failed"
                if (generation.get() == requestGeneration) {
                    main.post {
                        if (generation.get() == requestGeneration) onComplete(message)
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    fun stop() {
        generation.incrementAndGet()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            releaseCurrent()
        } else {
            main.post { releaseCurrent() }
        }
    }

    private fun releaseSpecific(mp: MediaPlayer, file: File) {
        try {
            mp.setOnPreparedListener(null)
            mp.setOnCompletionListener(null)
            mp.setOnErrorListener(null)
            mp.release()
        } catch (_: Exception) {
        }
        if (player === mp) player = null
        if (activeAudioFile == file) activeAudioFile = null
        file.delete()
    }

    private fun releaseCurrent() {
        val current = player
        player = null
        try {
            current?.setOnPreparedListener(null)
            current?.setOnCompletionListener(null)
            current?.setOnErrorListener(null)
            current?.stop()
            current?.release()
        } catch (_: Exception) {
        }
        activeAudioFile?.delete()
        activeAudioFile = null
    }
}
