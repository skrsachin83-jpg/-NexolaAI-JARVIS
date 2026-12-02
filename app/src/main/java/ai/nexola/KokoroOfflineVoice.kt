package ai.nexola

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.mediapipe.tasks.audio.texttospeech.SynthesisOptions
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeech
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeechOptions
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional, fully on-device Kokoro TTS engine.
 *
 * This class is intentionally separate from HumanVoice: the existing five cloud voice
 * assignments remain untouched until the user auditions and explicitly assigns local voices.
 * Model files live under app-private filesDir and are removed by Android on app uninstall.
 */
class KokoroOfflineVoice(context: Context) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val modelFile = File(appContext.filesDir, MODEL_FILE_NAME)
    @Volatile private var engine: TextToSpeech? = null
    @Volatile private var activeTrack: AudioTrack? = null
    @Volatile private var stopped = AtomicBoolean(false)

    var onReady: (() -> Unit)? = null
    var onProgress: ((Long, Long) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onSpeakStart: ((String) -> Unit)? = null
    var onSpeakDone: ((String) -> Unit)? = null

    val isModelInstalled: Boolean
        get() = modelFile.isFile && modelFile.length() >= MIN_MODEL_BYTES

    val isReady: Boolean
        get() = engine != null

    fun availableVoiceIds(): List<String> = engine?.listVoices()?.map { it.voiceId } ?: emptyList()

    /** Download once to app-private storage. Existing complete models are reused. */
    fun downloadModel() {
        if (isModelInstalled) {
            main.post { onProgress?.invoke(modelFile.length(), modelFile.length()) }
            return
        }
        worker.execute {
            var connection: HttpURLConnection? = null
            val partial = File(appContext.filesDir, "$MODEL_FILE_NAME.part")
            try {
                connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 120000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "NexulaAI-Android")
                }
                val status = connection.responseCode
                check(status in 200..299) { "Model download failed: HTTP $status" }
                val expected = connection.contentLengthLong
                check(expected <= 0L || expected >= MIN_MODEL_BYTES) {
                    "Downloaded model is unexpectedly small ($expected bytes)."
                }
                partial.outputStream().buffered().use { output ->
                    connection.inputStream.buffered().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            total += count
                            val done = total
                            main.post { onProgress?.invoke(done, expected) }
                        }
                        output.flush()
                        check(total >= MIN_MODEL_BYTES) { "Model download was incomplete ($total bytes)." }
                        check(expected <= 0L || total == expected) {
                            "Model download size mismatch: expected $expected bytes, received $total."
                        }
                    }
                }
                if (modelFile.exists()) modelFile.delete()
                check(partial.renameTo(modelFile)) { "Could not move downloaded model into app storage." }
                main.post { onProgress?.invoke(modelFile.length(), modelFile.length()) }
            } catch (e: Exception) {
                partial.delete()
                main.post { onError?.invoke(e.message ?: "Kokoro model download failed.") }
            } finally {
                connection?.disconnect()
            }
        }
    }

    /** Load the installed model. GPU is attempted first, with CPU as a runtime fallback. */
    fun initialize(defaultVoiceId: String = DEFAULT_VOICE) {
        if (!isModelInstalled) {
            main.post { onError?.invoke("Kokoro model is not installed. Download it first.") }
            return
        }
        worker.execute {
            try {
                engine?.close()
                engine = null
                val createOptions: (Delegate) -> TextToSpeechOptions = { delegate ->
                    TextToSpeechOptions(
                        baseOptions = BaseOptions.builder()
                            .setModelAssetPath(modelFile.absolutePath)
                            .setDelegate(delegate)
                            .build(),
                        defaultVoiceId = defaultVoiceId,
                        speakingRate = 1.0f,
                        targetBucket = 64,
                        cacheDirectory = appContext.cacheDir.absolutePath
                    )
                }
                val loaded = try {
                    TextToSpeech.create(createOptions(Delegate.GPU))
                } catch (_: Exception) {
                    TextToSpeech.create(createOptions(Delegate.CPU))
                }
                check(loaded.listVoices().isNotEmpty()) { "Kokoro model did not expose any voices." }
                engine = loaded
                main.post { onReady?.invoke() }
            } catch (e: Exception) {
                main.post { onError?.invoke(e.message ?: "Kokoro engine initialization failed.") }
            }
        }
    }

    /** Voice IDs are supplied explicitly; no avatar silently inherits another avatar's voice. */
    fun speak(text: String, voiceId: String, requestTag: String = voiceId) {
        if (text.isBlank()) return
        val current = engine
        if (current == null) {
            main.post { onError?.invoke("Kokoro is not ready. Install and initialize the model first.") }
            return
        }
        stop()
        stopped = AtomicBoolean(false)
        val stopFlag = stopped
        worker.execute {
            var track: AudioTrack? = null
            try {
                val audio = current.synthesize(text, SynthesisOptions(voiceId = voiceId))
                check(audio.samples.isNotEmpty()) { "Kokoro returned empty audio." }
                // Convert Kokoro float PCM to broadly supported signed 16-bit PCM.
                val pcm16 = ShortArray(audio.samples.size) { index ->
                    (audio.samples[index].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort()
                }
                val minBytes = AudioTrack.getMinBufferSize(
                    audio.sampleRateHz,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                check(minBytes > 0) { "This device rejected PCM 16-bit audio (code $minBytes)." }
                val streamBufferBytes = maxOf(minBytes, 16 * 1024)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(audio.sampleRateHz)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(streamBufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                check(track.state == AudioTrack.STATE_INITIALIZED) {
                    "AudioTrack PCM16 streaming initialization failed (state ${track.state})."
                }
                activeTrack = track
                if (!stopFlag.get()) {
                    track.play()
                    main.post { onSpeakStart?.invoke(requestTag) }
                    var offset = 0
                    while (offset < pcm16.size && !stopFlag.get()) {
                        val count = minOf(4096, pcm16.size - offset)
                        val written = track.write(pcm16, offset, count, AudioTrack.WRITE_BLOCKING)
                        check(written > 0) { "Audio output write failed (code $written)." }
                        offset += written
                    }
                    val deadline = SystemClock.elapsedRealtime() +
                        (pcm16.size * 1000L / audio.sampleRateHz) + 3000L
                    while (!stopFlag.get() &&
                        track.playbackHeadPosition < pcm16.size &&
                        SystemClock.elapsedRealtime() < deadline
                    ) {
                        SystemClock.sleep(20)
                    }
                    if (!stopFlag.get()) main.post { onSpeakDone?.invoke(requestTag) }
                }
            } catch (e: Exception) {
                if (!stopFlag.get()) main.post { onError?.invoke(e.message ?: "Kokoro synthesis failed.") }
            } finally {
                try { track?.pause() } catch (_: Exception) {}
                try { track?.flush() } catch (_: Exception) {}
                try { track?.release() } catch (_: Exception) {}
                if (activeTrack === track) activeTrack = null
            }
        }
    }

    fun stop() {
        stopped.set(true)
        try { activeTrack?.pause() } catch (_: Exception) {}
        try { activeTrack?.flush() } catch (_: Exception) {}
    }

    fun close() {
        stop()
        worker.execute {
            try { engine?.close() } catch (_: Exception) {}
            engine = null
        }
    }

    companion object {
        const val MODEL_FILE_NAME = "kokoro_int8_fp16.litertlm"
        const val DEFAULT_VOICE = "af_heart"
        const val MODEL_URL =
            "https://huggingface.co/litert-community/Kokoro-82M/resolve/main/kokoro_int8_fp16.litertlm?download=true"
        private const val MIN_MODEL_BYTES = 100L * 1024L * 1024L

        // The four Kokoro Hindi voice IDs; character assignments are deliberately not preset.
        val HINDI_VOICES = listOf("hf_alpha", "hf_beta", "hm_omega", "hm_psi")
    }
}
