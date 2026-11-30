package ai.nexola

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sqrt
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * NEXULA WAKE WORD SERVICE
 * ---------------------------------------------------------------
 * Foreground (microphone) service that listens for the wake word "Nexula".
 *
 *  ON  : WakeWordService.start(context)    (call only from a visible Activity, after RECORD_AUDIO is granted)
 *  OFF : WakeWordService.stop(context)     (or the "Stop listening" button in the notification)
 *  When the word is heard the service RELEASES the microphone, goes to PAUSED and sends
 *  the broadcast  ai.nexola.broadcast.WAKE_DETECTED . The app then talks / listens, and calls
 *  WakeWordService.resume(context) when the conversation is over.
 *  While TTS or SpeechRecognizer is using the mic, call WakeWordService.pause(context).
 *
 *  Real status at any time: WakeWordService.state  (OFF, LOADING, LISTENING, PAUSED, ERROR).
 */
class WakeWordService : Service() {

    companion object {
        private const val TAG = "NexolaWake"

        const val ACTION_START = "ai.nexola.action.WAKE_START"
        const val ACTION_STOP = "ai.nexola.action.WAKE_STOP"
        const val ACTION_PAUSE = "ai.nexola.action.WAKE_PAUSE"
        const val ACTION_RESUME = "ai.nexola.action.WAKE_RESUME"
        const val ACTION_SHAKE_CONFIG = "ai.nexola.action.SHAKE_CONFIG"

        const val BROADCAST_STATE = "ai.nexola.broadcast.WAKE_STATE"
        const val BROADCAST_WAKE = "ai.nexola.broadcast.WAKE_DETECTED"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_PROB = "prob"
        const val EXTRA_TRIGGER = "trigger"

        const val STATE_OFF = "OFF"
        const val STATE_LOADING = "LOADING"
        const val STATE_LISTENING = "LISTENING"
        const val STATE_PAUSED = "PAUSED"
        const val STATE_ERROR = "ERROR"

        const val PREFS = "nexola_wake"
        const val PREF_THRESHOLD = "threshold"

        private const val CHANNEL_ID = "nexola_wake_channel"
        private const val NOTIF_ID = 4101
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SAMPLES = 1600 // 100 ms

        /** Real service state. Resets to OFF automatically if the process dies. */
        @Volatile
        var state: String = STATE_OFF
            private set

        @Volatile
        var message: String = ""
            private set

        /** Number of wake words heard since the app process started. */
        @Volatile
        var wakeCount: Int = 0
            private set

        /** Live sensitivity override (0.2 .. 0.95). Negative = use the value from wake.json / prefs. */
        @Volatile
        var thresholdOverride: Float = -1f

        /** If > 0 the service resumes listening by itself this many ms after a wake word (used by the test screen). */
        @Volatile
        var autoResumeMs: Long = 0L

        /** Optional live callback (probability, gated). Called on the detector thread. */
        @Volatile
        var probListener: ((Float, Boolean) -> Unit)? = null

        fun isActive(): Boolean = state != STATE_OFF

        /** Turn listening ON. Returns false (and sets [message]) if it cannot start. */
        fun start(ctx: Context): Boolean {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                message = "Microphone permission is not granted"
                return false
            }
            return try {
                ctx.startForegroundService(Intent(ctx, WakeWordService::class.java).setAction(ACTION_START))
                true
            } catch (e: Exception) {
                message = "Could not start listening: " + e.javaClass.simpleName
                Log.e(TAG, "start failed", e)
                false
            }
        }

        /** Turn listening OFF: microphone, model, notification and service are all released. */
        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, WakeWordService::class.java))
            } catch (e: Exception) {
                Log.e(TAG, "stop failed", e)
            }
        }

        /** Release the microphone but keep the service (use while TTS / SpeechRecognizer talk). */
        fun pause(ctx: Context) = sendAction(ctx, ACTION_PAUSE)

        /** Start listening for the wake word again after a conversation. */
        fun resume(ctx: Context) = sendAction(ctx, ACTION_RESUME)

        /** Apply the user's shake-wake preference without restarting the microphone service. */
        fun configureShakeWake(ctx: Context, enabled: Boolean) {
            if (!isActive()) return
            try { ctx.startService(Intent(ctx, WakeWordService::class.java).setAction(ACTION_SHAKE_CONFIG)) }
            catch (e: Exception) { Log.w(TAG, "shake config failed", e) }
        }

        private fun sendAction(ctx: Context, action: String) {
            if (!isActive()) return
            try {
                ctx.startService(Intent(ctx, WakeWordService::class.java).setAction(action))
            } catch (e: Exception) {
                Log.e(TAG, "action $action failed", e)
            }
        }
    }

    private val lock = Any()
    private val modelLock = Any()
    private var worker: Thread? = null
    private var runFlag: AtomicBoolean? = null
    private var detector: WakeWordDetector? = null
    private var scorer: WakeScorer? = null
    private var config: WakeConfig? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var sensorManager: SensorManager? = null
    private var shakeSensor: Sensor? = null
    private var shakeSensorRegistered = false
    private var firstShakeAtMs = 0L
    private var lastShakePeakAtMs = 0L
    private val wakeDispatching = AtomicBoolean(false)

    private val shakeListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: SensorEvent) {
            if (!getSharedPreferences("nexolaai", Context.MODE_PRIVATE).getBoolean("shake_wake_enabled", false)) return
            if (state != STATE_LISTENING || event.values.size < 3) return
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val magnitude = sqrt(x * x + y * y + z * z)
            val force = if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) magnitude
                else abs(magnitude - SensorManager.GRAVITY_EARTH)
            val level = getSharedPreferences("nexolaai", Context.MODE_PRIVATE).getInt("shake_sensitivity", 3).coerceIn(1, 5)
            val threshold = 2.0f + (level - 1) * 0.8f
            val now = SystemClock.elapsedRealtime()
            if (firstShakeAtMs > 0L && now - firstShakeAtMs > 1200L) firstShakeAtMs = 0L
            if (force >= threshold && now - lastShakePeakAtMs >= 450L) {
                lastShakePeakAtMs = now
                if (firstShakeAtMs > 0L && now - firstShakeAtMs <= 1200L) {
                    firstShakeAtMs = 0L
                    dispatchWake("shake", 1.0f)
                } else {
                    firstShakeAtMs = now
                }
            }
        }
    }

    @Volatile
    private var foregroundActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdown()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> pauseDetector("Paused")
            ACTION_RESUME -> resumeDetector()
            ACTION_SHAKE_CONFIG -> updateShakeSensorRegistration()
            else -> handleStart()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopDetector()
        unregisterShakeSensor()
        releaseWakeLock()
        synchronized(modelLock) {
            try {
                scorer?.close()
            } catch (ignored: Exception) {
            }
            scorer = null
            detector = null
            config = null
        }
        foregroundActive = false
        setState(STATE_OFF, "")
        super.onDestroy()
    }

    // ---------------------------------------------------------------- commands

    private fun handleStart() {
        createChannel()
        if (!foregroundActive) {
            try {
                val n = buildNotification("Starting...")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } else {
                    startForeground(NOTIF_ID, n)
                }
                foregroundActive = true
            } catch (e: Exception) {
                // Android 14+: needs RECORD_AUDIO granted and the app visible when starting.
                Log.e(TAG, "startForeground failed", e)
                setState(STATE_ERROR, "Android did not allow microphone service: " + e.javaClass.simpleName)
                stopSelf()
                return
            }
        }
        acquireWakeLock()
        startDetector()
        updateShakeSensorRegistration()
    }

    private fun pauseDetector(text: String) {
        if (!foregroundActive) {
            stopSelf()
            return
        }
        stopDetector()
        releaseWakeLock()
        setState(STATE_PAUSED, text)
    }

    private fun resumeDetector() {
        if (!foregroundActive) {
            stopSelf()
            return
        }
        wakeDispatching.set(false)
        firstShakeAtMs = 0L
        acquireWakeLock()
        startDetector()
        updateShakeSensorRegistration()
    }

    private fun shutdown() {
        stopDetector()
        releaseWakeLock()
        foregroundActive = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (ignored: Exception) {
        }
        stopSelf()
    }

    private fun updateShakeSensorRegistration() {
        val enabled = foregroundActive && getSharedPreferences("nexolaai", Context.MODE_PRIVATE)
            .getBoolean("shake_wake_enabled", false)
        if (!enabled) { unregisterShakeSensor(); return }
        try {
            val manager = sensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as SensorManager).also { sensorManager = it }
            val sensor = shakeSensor ?: manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
                ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            shakeSensor = sensor
            if (sensor == null) { Log.w(TAG, "No accelerometer available for shake wake"); return }
            if (!shakeSensorRegistered) {
                shakeSensorRegistered = manager.registerListener(shakeListener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
        } catch (e: Exception) { Log.w(TAG, "Could not register shake sensor", e) }
    }

    private fun unregisterShakeSensor() {
        try { if (shakeSensorRegistered) sensorManager?.unregisterListener(shakeListener) } catch (_: Exception) {}
        shakeSensorRegistered = false
        firstShakeAtMs = 0L
        lastShakePeakAtMs = 0L
    }

    /** Shared dispatch path: both the acoustic wake word and double-shake hand off identically. */
    private fun dispatchWake(trigger: String, probability: Float) {
        if (!wakeDispatching.compareAndSet(false, true)) return
        stopDetector()
        releaseWakeLock()
        getSharedPreferences("nexolaai", Context.MODE_PRIVATE).edit()
            .putBoolean("pending_wake_activation", true).apply()
        acquireWakeLock(10_000L)
        val statusText = if (trigger == "shake") "Two shakes detected — open Nexula to talk"
            else "Nexula heard you — unlock and tap notification to talk"
        setState(STATE_PAUSED, statusText)
        val intent = Intent(BROADCAST_WAKE).setPackage(packageName)
            .putExtra(EXTRA_PROB, probability).putExtra(EXTRA_TRIGGER, trigger)
        sendBroadcast(intent)
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIF_ID, buildNotification(statusText))
        } catch (_: Exception) {}
        val delay = autoResumeMs
        if (delay > 0L) Handler(Looper.getMainLooper()).postDelayed({
            if (foregroundActive && state == STATE_PAUSED) resumeDetector()
        }, delay)
    }

    // ---------------------------------------------------------------- detector thread

    private fun startDetector() {
        synchronized(lock) {
            val alive = worker?.isAlive == true && runFlag?.get() == true
            if (alive) return
            stopDetectorLocked()
            val flag = AtomicBoolean(true)
            runFlag = flag
            val t = Thread({ detectorLoop(flag) }, "nexula-wake")
            worker = t
            t.start()
        }
    }

    private fun stopDetector() {
        synchronized(lock) { stopDetectorLocked() }
    }

    private fun stopDetectorLocked() {
        runFlag?.set(false)
        val t = worker
        if (t != null && t.isAlive && t !== Thread.currentThread()) {
            try {
                t.join(1500)
            } catch (ignored: InterruptedException) {
            }
        }
        worker = null
        runFlag = null
    }

    private fun detectorLoop(run: AtomicBoolean) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        var rec: AudioRecord? = null
        var woke = false
        var wakeProb = 0f
        try {
            val det = prepareDetector() ?: return
            if (!run.get()) return
            det.reset()

            // Microphone ownership can briefly change while Android is waking the device.
            // Retry before declaring the wake service broken.
            var attempts = 0
            while (run.get() && rec == null && attempts < 10) {
                rec = openRecorder()
                if (rec == null) {
                    attempts++
                    setState(STATE_LOADING, "Waiting for microphone ($attempts/10)...")
                    try { Thread.sleep(500L) } catch (_: InterruptedException) { break }
                }
            }
            if (rec == null) {
                setState(STATE_ERROR, "Could not open microphone after 10 attempts. Check microphone access and other apps.")
                return
            }
            if (!run.get()) return
            setState(STATE_LISTENING, "")

            val cfg = config
            val shorts = ShortArray(CHUNK_SAMPLES)
            val floats = FloatArray(CHUNK_SAMPLES)
            while (run.get()) {
                val n = rec.read(shorts, 0, CHUNK_SAMPLES)
                if (n < 0) {
                    setState(STATE_ERROR, "Microphone read error ($n)")
                    return
                }
                if (n == 0) continue
                for (i in 0 until n) floats[i] = shorts[i] / 32768f

                val ov = thresholdOverride
                if (cfg != null && ov > 0f) cfg.threshold = ov

                val r = det.step(floats, n, System.nanoTime() / 1.0e9)
                probListener?.invoke(r.prob, r.gated)
                if (r.triggered && run.get()) {
                    woke = true
                    wakeProb = r.prob
                    break
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "detector crashed", t)
            setState(STATE_ERROR, "Wake word error: " + t.javaClass.simpleName)
        } finally {
            run.set(false) // lets resume() start a fresh loop even if this thread is still finishing
            val r = rec
            if (r != null) {
                try {
                    r.stop()
                } catch (ignored: Exception) {
                }
                try {
                    r.release()
                } catch (ignored: Exception) {
                }
            }
        }

        if (woke) dispatchWake("wake_word", wakeProb)
    }

    private fun openRecorder(): AudioRecord? {
        return try {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return null
            val bufBytes = maxOf(minBuf, CHUNK_SAMPLES * 2 * 4)
            val r = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release()
                return null
            }
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                r.release()
                return null
            }
            r
        } catch (e: Exception) {
            Log.e(TAG, "openRecorder failed", e)
            null
        }
    }

    /** Loads wake.json + wake.onnx from assets (once) and builds the detector. */
    private fun prepareDetector(): WakeWordDetector? {
        return synchronized(modelLock) { loadDetectorLocked() }
    }

    private fun loadDetectorLocked(): WakeWordDetector? {
        val existing = detector
        if (existing != null) return existing
        setState(STATE_LOADING, "Loading wake word model...")
        try {
            val json = JSONObject(assets.open("wake.json").bufferedReader().use { it.readText() })
            check(json.optInt("sample_rate", 16000) == 16000) { "wake.json sample_rate is not 16000" }
            check(json.optInt("n_fft", 512) == WakeDsp.N_FFT) { "wake.json n_fft is not 512" }
            check(json.optInt("n_mels", 40) == WakeDsp.N_MELS) { "wake.json n_mels is not 40" }
            check(json.optInt("hop_length", 160) == WakeDsp.HOP) { "wake.json hop_length is not 160" }
            check(json.optInt("win_length", 400) == WakeDsp.WIN_LENGTH) { "wake.json win_length is not 400" }

            val trig = json.optJSONObject("trigger")
            val gate = json.optJSONObject("energy_gate")
            var threshold = json.getDouble("threshold").toFloat()
            val saved = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(PREF_THRESHOLD, -1f)
            if (saved > 0f) threshold = saved

            val cfg = WakeConfig(
                threshold = threshold,
                consecutiveFrames = trig?.optInt("consecutive_frames", 2) ?: 2,
                refractorySeconds = trig?.optDouble("refractory_seconds", 0.7) ?: 0.7,
                rmsThresholdDbfs = gate?.optDouble("rms_threshold_dbfs", -55.0) ?: -55.0,
                voiceBandMinFraction = gate?.optDouble("voice_band_min_fraction", 0.15) ?: 0.15
            )

            val bytes = try {
                assets.open("wake.onnx").use { it.readBytes() }
            } catch (e: Exception) {
                Log.w(TAG, "wake.onnx missing, trying wake.int8.onnx")
                assets.open("wake.int8.onnx").use { it.readBytes() }
            }
            val sc = OnnxWakeScorer(bytes)
            val det = WakeWordDetector(cfg, sc)
            scorer = sc
            config = cfg
            detector = det
            return det
        } catch (e: Throwable) {
            Log.e(TAG, "model load failed", e)
            setState(STATE_ERROR, "Model load failed: " + (e.message ?: e.javaClass.simpleName))
            return null
        }
    }

    // ---------------------------------------------------------------- state / notification

    private fun setState(newState: String, msg: String) {
        state = newState
        message = msg
        try {
            val i = Intent(BROADCAST_STATE)
            i.setPackage(packageName)
            i.putExtra(EXTRA_STATE, newState)
            i.putExtra(EXTRA_MESSAGE, msg)
            sendBroadcast(i)
        } catch (ignored: Exception) {
        }
        if (foregroundActive) {
            try {
                val text = when (newState) {
                    STATE_LISTENING -> "Listening for \"Nexula\""
                    STATE_LOADING -> "Loading wake word model..."
                    STATE_PAUSED -> if (msg.isNotEmpty()) msg else "Paused"
                    STATE_ERROR -> if (msg.isNotEmpty()) msg else "Error"
                    else -> "Nexula"
                }
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildNotification(text))
            } catch (ignored: Exception) {
            }
        }
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "Nexula wake word", NotificationManager.IMPORTANCE_LOW)
        ch.description = "Shown while Nexula is listening for its wake word"
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        val stopIntent = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(this, 1, stopIntent, flags)
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Stop listening",
            stopPi
        ).build()

        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nexula")
            .setContentText(text)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(stopAction)

        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 2, launch, flags))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return b.build()
    }

    // ---------------------------------------------------------------- wake lock

    private fun acquireWakeLock(timeoutMs: Long = 0L) {
        try {
            var wl = wakeLock
            if (wl == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nexola:wakeword")
                wl.setReferenceCounted(false)
                wakeLock = wl
            }
            if (!wl.isHeld) {
                if (timeoutMs > 0L) wl.acquire(timeoutMs) else wl.acquire()
            }
        } catch (e: Exception) {
            // WAKE_LOCK permission missing: listening still works with the screen on.
            Log.w(TAG, "wake lock not available: " + e.javaClass.simpleName)
        }
    }

    private fun releaseWakeLock() {
        try {
            val wl = wakeLock
            if (wl != null && wl.isHeld) wl.release()
        } catch (ignored: Exception) {
        }
    }
}
