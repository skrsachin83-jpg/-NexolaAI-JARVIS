package ai.nexola

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.*

/**
 * Experimental Nexula wake-word detector.
 *
 * Model input: float32 "mel", [1, 40, 101].
 * This implements a conventional HTK log-mel frontend. The model README does not
 * include the exact reference preprocessing implementation, so verify on-device
 * before relying on it.
 *
 * Start this service from a visible Activity after RECORD_AUDIO permission has
 * been granted. It runs as a microphone foreground service.
 */
class WakeWordService : Service() {

    companion object {
        const val ACTION_WAKE_DETECTED = "ai.nexola.ACTION_WAKE_DETECTED"
        const val ACTION_PAUSE = "ai.nexola.ACTION_WAKE_PAUSE"
        const val ACTION_RESUME = "ai.nexola.ACTION_WAKE_RESUME"
        const val ACTION_STOP = "ai.nexola.ACTION_WAKE_STOP"
        private const val TAG = "NexulaWake"
        private const val CHANNEL_ID = "nexula_wake_channel"
        private const val NOTIFICATION_ID = 7101
        private const val MODEL_FILE = "wake.onnx"
        private const val SAMPLE_RATE = 16000
        private const val WINDOW = 16000
        private const val HOP = 1600
        private const val MEL_BINS = 40
        private const val FRAMES = 101
        private const val THRESHOLD = 0.658f
    }

    @Volatile private var running = false
    @Volatile private var paused = false
    private var worker: Thread? = null
    private var recorder: AudioRecord? = null
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var lastTriggerMs = 0L
    private var consecutive = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        try {
            env = OrtEnvironment.getEnvironment()
            val modelBytes = assets.open(MODEL_FILE).use { it.readBytes() }
            session = env!!.createSession(modelBytes, OrtSession.SessionOptions())
            Log.i(TAG, "ONNX session ready")
        } catch (e: Exception) {
            Log.e(TAG, "Model initialization failed", e)
            stopSelf()
            return
        }
        running = true
        worker = Thread({ audioLoop() }, "NexulaWakeAudio").also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> paused = true
            ACTION_RESUME -> { paused = false; synchronized(this) { (this as java.lang.Object).notifyAll() } }
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    private fun audioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) {
            Log.e(TAG, "AudioRecord buffer size unavailable")
            stopSelf()
            return
        }

        val audio = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            max(minBytes, SAMPLE_RATE * 2)
        )
        recorder = audio
        if (audio.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord initialization failed")
            stopSelf()
            return
        }

        val readBuffer = ShortArray(2048)
        val ring = FloatArray(WINDOW)
        var writeAt = 0
        var filled = 0
        var sinceInference = 0

        try {
            audio.startRecording()
            while (running) {
                if (paused) {
                    try { Thread.sleep(100) } catch (_: InterruptedException) {}
                    continue
                }
                val count = audio.read(readBuffer, 0, readBuffer.size)
                if (count <= 0) continue

                for (i in 0 until count) {
                    ring[writeAt] = readBuffer[i] / 32768.0f
                    writeAt = (writeAt + 1) % WINDOW
                    if (filled < WINDOW) filled++
                }
                sinceInference += count
                if (filled == WINDOW && sinceInference >= HOP) {
                    sinceInference %= HOP
                    val frame = FloatArray(WINDOW)
                    for (i in 0 until WINDOW) frame[i] = ring[(writeAt + i) % WINDOW]
                    if (passesEnergyGate(frame)) runInference(frame)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Audio loop failed", e)
        } finally {
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
        }
    }

    private fun passesEnergyGate(x: FloatArray): Boolean {
        var sum = 0.0
        for (v in x) sum += v * v
        val rms = sqrt(sum / x.size)
        val dbfs = 20.0 * log10(max(rms, 1e-9))
        return dbfs >= -55.0
    }

    private fun runInference(raw: FloatArray) {
        try {
            val features = makeLogMel(raw)
            val input = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(features), longArrayOf(1, MEL_BINS.toLong(), FRAMES.toLong())
            )
            input.use {
                session!!.run(mapOf("mel" to input)).use { result ->
                    val logit = firstFloat(result[0].value)
                    val probability = (1.0 / (1.0 + exp(-logit.toDouble()))).toFloat()
                    Log.d(TAG, "wake probability=$probability")
                    if (probability >= THRESHOLD) consecutive++ else consecutive = 0
                    val now = System.currentTimeMillis()
                    if (consecutive >= 2 && now - lastTriggerMs >= 700L) {
                        lastTriggerMs = now
                        consecutive = 0
                        paused = true
                        sendBroadcast(Intent(ACTION_WAKE_DETECTED).setPackage(packageName))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Inference failed", e)
        }
    }

    private fun firstFloat(value: Any?): Float = when (value) {
        is FloatArray -> value.first()
        is Array<*> -> firstFloat(value.firstOrNull())
        is Number -> value.toFloat()
        else -> throw IllegalStateException("Unexpected ONNX output: ${value?.javaClass}")
    }

    /**
     * Experimental frontend:
     * - peak normalize to -3 dBFS
     * - centered STFT, 400-sample Hann, 512 FFT, 160 hop
     * - 40 HTK mel filters, log(power), per-bin CMN
     *
     * The exact Heed frontend source was not included in the supplied archive;
     * filter-bank convention / log epsilon may differ from training.
     */
    private fun makeLogMel(input: FloatArray): FloatArray {
        val x = input.copyOf()
        var peak = 0f
        for (v in x) peak = max(peak, abs(v))
        if (peak > 1e-7f) {
            val gain = 0.70710678f / peak
            for (i in x.indices) x[i] *= gain
        }

        val fftSize = 512
        val win = 400
        val hop = 160
        val leftPad = win / 2
        val melFilters = buildMelFilters(fftSize, SAMPLE_RATE, MEL_BINS)
        val output = FloatArray(MEL_BINS * FRAMES)
        val re = DoubleArray(fftSize)
        val im = DoubleArray(fftSize)
        val power = DoubleArray(fftSize / 2 + 1)

        for (frame in 0 until FRAMES) {
            val center = frame * hop
            re.fill(0.0); im.fill(0.0)
            for (n in 0 until win) {
                val src = center + n - leftPad
                val sample = if (src in x.indices) x[src].toDouble() else 0.0
                val hann = 0.5 - 0.5 * cos(2.0 * Math.PI * n / (win - 1))
                re[n] = sample * hann
            }
            fft(re, im)
            for (k in power.indices) power[k] = re[k] * re[k] + im[k] * im[k]
            for (m in 0 until MEL_BINS) {
                var energy = 0.0
                val weights = melFilters[m]
                for (k in weights.indices) energy += power[k] * weights[k]
                output[m * FRAMES + frame] = ln(max(energy, 1e-10)).toFloat()
            }
        }

        // Cepstral/feature mean normalization over time, independently per mel bin.
        for (m in 0 until MEL_BINS) {
            var mean = 0.0
            for (t in 0 until FRAMES) mean += output[m * FRAMES + t]
            mean /= FRAMES
            for (t in 0 until FRAMES) output[m * FRAMES + t] =
                (output[m * FRAMES + t] - mean).toFloat()
        }
        return output
    }

    private fun buildMelFilters(nfft: Int, sr: Int, bins: Int): Array<DoubleArray> {
        fun hzToMel(hz: Double) = 2595.0 * log10(1.0 + hz / 700.0)
        fun melToHz(mel: Double) = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)
        val low = hzToMel(0.0)
        val high = hzToMel(sr / 2.0)
        val points = DoubleArray(bins + 2) { i ->
            melToHz(low + (high - low) * i / (bins + 1))
        }
        val filters = Array(bins) { DoubleArray(nfft / 2 + 1) }
        for (m in 0 until bins) {
            val l = points[m]; val c = points[m + 1]; val r = points[m + 2]
            for (k in filters[m].indices) {
                val hz = k.toDouble() * sr / nfft
                val w = when {
                    hz < l || hz > r -> 0.0
                    hz <= c -> (hz - l) / max(c - l, 1e-12)
                    else -> (r - hz) / max(r - c, 1e-12)
                }
                filters[m][k] = max(0.0, w)
            }
        }
        return filters
    }

    private fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2.0 * Math.PI / len
            val wLenR = cos(angle); val wLenI = sin(angle)
            var i = 0
            while (i < n) {
                var wr = 1.0; var wi = 0.0
                for (k in 0 until len / 2) {
                    val uR = real[i + k]; val uI = imag[i + k]
                    val vR = real[i + k + len / 2] * wr - imag[i + k + len / 2] * wi
                    val vI = real[i + k + len / 2] * wi + imag[i + k + len / 2] * wr
                    real[i + k] = uR + vR; imag[i + k] = uI + vI
                    real[i + k + len / 2] = uR - vR; imag[i + k + len / 2] = uI - vI
                    val nextWr = wr * wLenR - wi * wLenI
                    wi = wr * wLenI + wi * wLenR
                    wr = nextWr
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Nexula Wake Word", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Microphone listening for the Nexula wake word" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setContentTitle("Nexula is listening")
            .setContentText("Wake word detection is active")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        try { recorder?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        try { session?.close() } catch (_: Exception) {}
        try { env?.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
