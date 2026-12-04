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
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import java.util.Locale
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
        const val ACTION_START_PAUSED = "ai.nexola.action.WAKE_START_PAUSED"
        const val ACTION_STOP = "ai.nexola.action.WAKE_STOP"
        const val ACTION_PAUSE = "ai.nexola.action.WAKE_PAUSE"
        const val ACTION_RESUME = "ai.nexola.action.WAKE_RESUME"
        const val ACTION_SET_THRESHOLD = "ai.nexola.action.WAKE_SET_THRESHOLD"

        const val BROADCAST_STATE = "ai.nexola.broadcast.WAKE_STATE"
        const val BROADCAST_WAKE = "ai.nexola.broadcast.WAKE_DETECTED"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_PROB = "prob"
        const val EXTRA_AVATAR_ID = "avatar_id"
        const val EXTRA_THRESHOLD_NAME = "threshold_name"
        const val EXTRA_THRESHOLD_VALUE = "threshold_value"
        const val PREF_THRESHOLD_PREFIX = "threshold_"
        const val EXTRA_WAKE_LAUNCH = "ai.nexola.extra.WAKE_LAUNCH"

        const val STATE_OFF = "OFF"
        const val STATE_LOADING = "LOADING"
        const val STATE_LISTENING = "LISTENING"
        const val STATE_PAUSED = "PAUSED"
        const val STATE_ERROR = "ERROR"

        const val PREFS = "nexola_wake"
        const val PREF_THRESHOLD = "threshold"
        private const val PREF_SERVICE_WAKE_ENABLED = "service_wake_enabled"

        private const val CHANNEL_ID = "nexula_wake_silent_v2"
        private val OLD_CHANNEL_IDS = listOf("nexola_wake_channel", "nexula_wake_channel")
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

        @Volatile
        var uiAttached: Boolean = false

        /** Number of wake words heard since the app process started. */
        @Volatile
        var wakeCount: Int = 0
            private set

        /** Live sensitivity override (0.2 .. 0.95). Negative = use the value from wake.json / prefs. */
        @Volatile
        var thresholdOverride: Float = -1f

        @Volatile
        var armedWakeNames: Set<String> = emptySet()
            private set

        /** If > 0 the service resumes listening by itself this many ms after a wake word (used by the test screen). */
        @Volatile
        var autoResumeMs: Long = 0L

        /** Optional live callback (probability, gated). Called on the detector thread. */
        @Volatile
        var probListener: ((Float, Boolean) -> Unit)? = null

        fun isActive(): Boolean = state != STATE_OFF

        fun setThreshold(ctx: Context, id: String, value: Float) {
            val key = PREF_THRESHOLD_PREFIX + id.lowercase(Locale.US)
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(key, value).apply()
            if (isActive()) {
                try {
                    ctx.startService(Intent(ctx, WakeWordService::class.java)
                        .setAction(ACTION_SET_THRESHOLD)
                        .putExtra(EXTRA_THRESHOLD_NAME, id.uppercase(Locale.US))
                        .putExtra(EXTRA_THRESHOLD_VALUE, value))
                } catch (_: Exception) {}
            }
        }

        /**
         * Starts the microphone foreground-service host for an explicitly started Live Voice
         * session without starting the Nexula wake-word detector.
         */
        fun startPaused(ctx: Context): Boolean {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                message = "Microphone permission is not granted"
                return false
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_SERVICE_WAKE_ENABLED, false).apply()
            return try {
                ctx.startForegroundService(Intent(ctx, WakeWordService::class.java).setAction(ACTION_START_PAUSED))
                true
            } catch (e: Exception) {
                message = "Could not start voice foreground service: " + e.javaClass.simpleName
                Log.e(TAG, "startPaused failed", e)
                false
            }
        }

        /** Turn listening ON. Returns false (and sets [message]) if it cannot start. */
        fun start(ctx: Context): Boolean {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                message = "Microphone permission is not granted"
                return false
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_SERVICE_WAKE_ENABLED, true).apply()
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
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_SERVICE_WAKE_ENABLED, false).apply()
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
    private var detector: MultiWakeWordDetector? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var foregroundActive = false

    @Volatile
    private var activeAudioSessionId: Int = 0

    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val callback = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                        val own = activeAudioSessionId
                        val silenced = own != 0 && configs?.any { it.clientAudioSessionId == own && it.isClientSilenced() } == true
                        if (silenced && foregroundActive && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_SERVICE_WAKE_ENABLED, false)) {
                            setState(STATE_PAUSED, "Mic busy — another app is using the microphone")
                            stopDetector()
                            Handler(Looper.getMainLooper()).postDelayed({
                                val enabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_SERVICE_WAKE_ENABLED, false)
                                if (foregroundActive && enabled && state == STATE_PAUSED) resumeDetector()
                            }, 2200L)
                        }
                    }
                }
                audio.registerAudioRecordingCallback(callback, Handler(Looper.getMainLooper()))
                recordingCallback = callback
            } catch (e: Exception) { Log.w(TAG, "recording callback unavailable", e) }
        }
    }

    @Volatile
    private var pendingWakeAvatarId: String = "NEXULA"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> shutdown()
            ACTION_START_PAUSED -> handleStartPaused()
            ACTION_PAUSE -> pauseDetector("Paused")
            ACTION_RESUME -> resumeDetector()
            ACTION_SET_THRESHOLD -> {
                val id = intent.getStringExtra(EXTRA_THRESHOLD_NAME) ?: ""
                val value = intent.getFloatExtra(EXTRA_THRESHOLD_VALUE, -1f)
                if (id.isNotBlank() && value > 0f) detector?.setThreshold(id, value)
            }
            ACTION_START -> handleStart()
            // START_STICKY restarts with a null intent. Restore the last explicitly
            // requested mode; never turn a Live Voice-only host into a wake listener.
            null -> if (getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(PREF_SERVICE_WAKE_ENABLED, false)
            ) handleStart() else handleStartPaused()
            else -> handleStart()
        }
        // Keep the explicitly enabled foreground wake service alive if Android reclaims
        // the process. A null restart intent follows the default branch and reloads detector.
        return START_STICKY
    }

    override fun onDestroy() {
        stopDetector()
        releaseWakeLock()
        synchronized(modelLock) {
            try { detector?.close() } catch (_: Exception) {}
            detector = null
            armedWakeNames = emptySet()
        }
        foregroundActive = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { recordingCallback?.let { (getSystemService(Context.AUDIO_SERVICE) as AudioManager).unregisterAudioRecordingCallback(it) } } catch (_: Exception) {}
        }
        recordingCallback = null
        activeAudioSessionId = 0
        val wakeStillEnabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_SERVICE_WAKE_ENABLED, false)
        if (wakeStillEnabled) {
            state = STATE_OFF
            message = "Wake Word stopped"
            postRecoveryNotification("Wake Word stopped, tap to resume")
        } else setState(STATE_OFF, "")
        super.onDestroy()
    }

    // ---------------------------------------------------------------- commands

    private fun handleStartPaused() {
        // Live Voice owns the speech recognizer/TTS microphone path; make sure a
        // previously running keyword AudioRecord is fully released first.
        stopDetector()
        createChannel()
        if (!foregroundActive) {
            try {
                val n = buildNotification("Live Voice active - microphone ready")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } else {
                    startForeground(NOTIF_ID, n)
                }
                foregroundActive = true
            } catch (e: Exception) {
                Log.e(TAG, "startPaused foreground failed", e)
                setState(STATE_ERROR, "Android did not allow microphone service: " + e.javaClass.simpleName)
                stopSelf()
                return
            }
        }
        acquireWakeLock()
        setState(STATE_PAUSED, "Live Voice active")
    }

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
    }

    private fun pauseDetector(text: String) {
        if (!foregroundActive) {
            stopSelf()
            return
        }
        stopDetector()
        // Keep CPU awake while SpeechRecognizer/TTS is handling a background conversation.
        acquireWakeLock()
        setState(STATE_PAUSED, text)
    }

    private fun resumeDetector() {
        if (!foregroundActive) {
            stopSelf()
            return
        }
        acquireWakeLock()
        startDetector()
    }

    private fun shutdown() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(PREF_SERVICE_WAKE_ENABLED, false).apply()
        stopDetector()
        releaseWakeLock()
        foregroundActive = false
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (ignored: Exception) {
        }
        stopSelf()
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
        var wakeAvatarId = "NEXULA"
        try {
            val det = prepareDetector() ?: return
            if (!run.get()) return
            det.reset(preserveRefractory = true)

            rec = openRecorder()
            if (rec == null) {
                setState(STATE_PAUSED, "Mic busy — detection will resume automatically")
                Handler(Looper.getMainLooper()).postDelayed({
                    val enabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_SERVICE_WAKE_ENABLED, false)
                    if (foregroundActive && enabled && state == STATE_PAUSED) resumeDetector()
                }, 2200L)
                return
            }
            if (!run.get()) return
            setState(STATE_LISTENING, "")

            val shorts = ShortArray(CHUNK_SAMPLES)
            val floats = FloatArray(CHUNK_SAMPLES)
            while (run.get()) {
                val n = rec.read(shorts, 0, CHUNK_SAMPLES)
                if (n < 0) {
                    setState(STATE_PAUSED, "Mic busy — detection will resume automatically")
                    Handler(Looper.getMainLooper()).postDelayed({
                        val enabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_SERVICE_WAKE_ENABLED, false)
                        if (foregroundActive && enabled && state == STATE_PAUSED) resumeDetector()
                    }, 2200L)
                    return
                }
                if (n == 0) continue
                for (i in 0 until n) floats[i] = shorts[i] / 32768f

                val trigger = det.step(floats, n, System.nanoTime() / 1.0e9)
                probListener?.invoke(trigger?.probability ?: 0f, trigger == null)
                if (trigger != null && run.get()) {
                    woke = true
                    wakeProb = trigger.probability
                    wakeAvatarId = trigger.id
                    pendingWakeAvatarId = wakeAvatarId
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
                activeAudioSessionId = 0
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

        if (woke) {
            // Microphone is already released here, so SpeechRecognizer / TTS can use it.
            wakeCount++
            releaseWakeLock()
            setState(STATE_PAUSED, "$wakeAvatarId heard you")
            val i = Intent(BROADCAST_WAKE)
            i.setPackage(packageName)
            i.putExtra(EXTRA_PROB, wakeProb)
            i.putExtra(EXTRA_AVATAR_ID, wakeAvatarId)
            sendBroadcast(i)
            if (!uiAttached) recoverWakeWithoutUi()

            val delay = autoResumeMs
            if (delay > 0L) {
                Handler(Looper.getMainLooper()).postDelayed({
                    if (foregroundActive && state == STATE_PAUSED) resumeDetector()
                }, delay)
            }
        }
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
            activeAudioSessionId = r.audioSessionId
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

    private fun recoverWakeWithoutUi() {
        // The wake word itself is an allowed entry point. If overlay permission is
        // absent, open the app so the in-app orb can serve as the visible fallback.
        try {
            val launch = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(EXTRA_WAKE_LAUNCH, true)
                .putExtra(EXTRA_AVATAR_ID, pendingWakeAvatarId)
            startActivity(launch)
            return
        } catch (e: Exception) {
            Log.w(TAG, "could not reopen app after wake: " + e.javaClass.simpleName)
        }
        Handler(Looper.getMainLooper()).postDelayed({
            if (foregroundActive && state == STATE_PAUSED && !uiAttached) resumeDetector()
        }, 1500L)
    }

    /** Loads every available per-name model. Missing optional models simply remain unarmed. */
    private fun prepareDetector(): MultiWakeWordDetector? = synchronized(modelLock) { loadDetectorLocked() }

    private fun loadDetectorLocked(): MultiWakeWordDetector? {
        detector?.let { return it }
        setState(STATE_LOADING, "Loading available character wake models...")
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val models = mutableListOf<Pair<WakeModelConfig, WakeScorer>>()
        val missing = mutableListOf<String>()
        val ids = listOf("nexula", "jarvis", "ultron", "friday", "riya")
        try {
            for (id in ids) {
                val jsonName = if (id == "nexula") "wake.json" else "wake_${id}.json"
                val modelNames = if (id == "nexula") listOf("wake.onnx", "wake.int8.onnx") else listOf("wake_${id}.onnx", "wake_${id}.int8.onnx")
                try {
                    val json = JSONObject(assets.open(jsonName).bufferedReader().use { it.readText() })
                    val bytes = modelNames.firstNotNullOfOrNull { name -> try { assets.open(name).use { it.readBytes() } } catch (_: Exception) { null } }
                    if (bytes == null) { missing += id; continue }
                    check(json.optInt("sample_rate", 16000) == 16000) { "$jsonName sample_rate must be 16000" }
                    check(json.optInt("n_fft", 512) == WakeDsp.N_FFT) { "$jsonName n_fft must be 512" }
                    check(json.optInt("n_mels", 40) == WakeDsp.N_MELS) { "$jsonName n_mels must be 40" }
                    check(json.optInt("hop_length", 160) == WakeDsp.HOP) { "$jsonName hop_length must be 160" }
                    check(json.optInt("win_length", 400) == WakeDsp.WIN_LENGTH) { "$jsonName win_length must be 400" }
                    val trigger = json.optJSONObject("trigger")
                    val threshold = prefs.getFloat(PREF_THRESHOLD_PREFIX + id, json.optDouble("threshold", 0.65).toFloat())
                    val cfg = WakeModelConfig(id.uppercase(Locale.US), threshold.coerceIn(0.05f, 0.99f), (trigger?.optInt("consecutive_frames", 2) ?: 2).coerceAtLeast(1), (trigger?.optDouble("refractory_seconds", 0.7) ?: 0.7).coerceAtLeast(0.0))
                    models += cfg to OnnxWakeScorer(bytes)
                } catch (modelError: Exception) {
                    // One malformed or incompatible optional model must not disable other names.
                    missing += "$id (invalid)"
                    Log.w(TAG, "Skipping unavailable $id wake model", modelError)
                }
            }
            if (models.isEmpty()) { setState(STATE_ERROR, "No wake models installed. Nexula model is required."); return null }
            val ready = MultiWakeWordDetector(models)
            detector = ready
            armedWakeNames = ready.armedNames().toSet()
            val names = ready.armedNames().joinToString { it.lowercase(Locale.US) }
            setState(STATE_LOADING, "Armed: $names" + if (missing.isEmpty()) "" else " • Missing: ${missing.joinToString()}")
            return ready
        } catch (e: Throwable) {
            models.forEach { try { it.second.close() } catch (_: Exception) {} }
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
                    STATE_LISTENING -> if (armedWakeNames.isEmpty()) "No wake names armed" else "Listening for " + armedWakeNames.joinToString()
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
        OLD_CHANNEL_IDS.forEach { old ->
            try { nm.deleteNotificationChannel(old) } catch (_: Exception) {}
        }
        val ch = NotificationChannel(CHANNEL_ID, "Nexula wake word", NotificationManager.IMPORTANCE_LOW)
        ch.description = "Shown while Nexula is listening for its wake word"
        ch.setSound(null, null)
        ch.enableVibration(false)
        ch.enableLights(false)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun postRecoveryNotification(text: String) {
        try {
            createChannel()
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val resume = PendingIntent.getForegroundService(this, 8, Intent(this, WakeWordService::class.java).setAction(ACTION_START), flags)
            val n = Notification.Builder(this, CHANNEL_ID).setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Nexola Wake Word").setContentText(text).setAutoCancel(true).setOngoing(false)
                .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_play), "Resume", resume).build()).build()
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID + 1, n)
        } catch (e: Exception) { Log.w(TAG, "recovery notification unavailable", e) }
    }

    private fun buildNotification(text: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        val stopIntent = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(this, 1, stopIntent, flags)
        val callIntent = Intent(this, CallPickerActivity::class.java).putExtra(CallPickerActivity.EXTRA_CALL_SOURCE, "NOTIFICATION")
        val callPi = PendingIntent.getActivity(this, 4, callIntent, flags)
        val callAction = Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_btn_speak_now), "Call character", callPi).build()

        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Stop listening",
            stopPi
        ).build()

        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nexula")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(stopAction)
            .addAction(callAction)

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

    private fun acquireWakeLock() {
        try {
            var wl = wakeLock
            if (wl == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nexola:wakeword")
                wl.setReferenceCounted(false)
                wakeLock = wl
            }
            if (!wl.isHeld) wl.acquire()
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
