package ai.nexola.jarvis

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * The only thing your app must implement. Connect these four functions to what the app
 * already has (ElevenLabs / Android TTS, the chat AI, speech recognition).
 */
interface JarvisHost {
    /**
     * Speak [text] in the voice of [avatar]. Call onStart when audio really starts and
     * ALWAYS call onDone when it ends, also on failure, otherwise the orb never goes idle.
     */
    fun speak(text: String, avatar: Avatar, onStart: () -> Unit, onDone: () -> Unit)

    /** Send [userText] to the AI. Use avatar.personalityPrompt as the system prompt. */
    fun askAi(userText: String, avatar: Avatar, onReply: (String) -> Unit, onError: (String) -> Unit)

    /** Start listening for the next sentence. Result goes to [JarvisController.onTranscript]. */
    fun startListening()

    /** Stop the current spoken response when the user interrupts. */
    fun stopSpeaking() {}

    fun isAppInForeground(): Boolean
}

/**
 * Brain of the orb. Everything is automatic: wake word, shake, voice commands, moods,
 * avatar switching, battery alerts. No buttons.
 *
 * Calls you make:
 *   onAppStart()        when the app / service starts
 *   onWake()            when the wake word "Nexula" is heard
 *   onTranscript(text)  when speech recognition returns a final sentence ("" if nothing heard)
 *   onMicLevel(rmsDb)   from RecognitionListener.onRmsChanged
 *   stop()              when the service is destroyed
 */
class JarvisController(context: Context, private val host: JarvisHost) {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val prefs = app.getSharedPreferences("nexola_jarvis", Context.MODE_PRIVATE)
    private val overlay = OrbOverlay(app)
    private val shake = ShakeDetector(app) { onWake() }
    private var started = false
    private var lastWakeLine = -1
    private val timeout = Runnable { dismiss() }

    var bootEnabled: Boolean
        get() = prefs.getBoolean("boot", true)
        set(v) = prefs.edit().putBoolean("boot", v).apply()

    var shakeEnabled: Boolean
        get() = prefs.getBoolean("shake", true)
        set(v) {
            prefs.edit().putBoolean("shake", v).apply()
            if (started) if (v) shake.start() else shake.stop()
        }

    var avatar: Avatar
        get() = try {
            Avatar.valueOf(prefs.getString("avatar", Avatar.NEXULA.name) ?: Avatar.NEXULA.name)
        } catch (e: Exception) {
            Avatar.NEXULA
        }
        set(v) {
            prefs.edit().putString("avatar", v.name).apply()
            OrbStateHolder.setAvatar(v)
        }

    private val batteryRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BATTERY_LOW) onBatteryLow()
        }
    }

    // ---------- lifecycle ----------

    fun start() {
        if (started) return
        started = true
        OrbStateHolder.setAvatar(avatar)
        OrbStateHolder.setMood(AutoMood.baseMood(app))
        app.registerReceiver(batteryRx, IntentFilter(Intent.ACTION_BATTERY_LOW))
        if (shakeEnabled) shake.start()
    }

    fun stop() {
        if (!started) return
        started = false
        shake.stop()
        try {
            app.unregisterReceiver(batteryRx)
        } catch (e: Exception) {
        }
        main.removeCallbacks(timeout)
        OrbStateHolder.setState(OrbState.IDLE)
        overlay.hide(0)
    }

    /** Iron Man boot-up: rings assemble, then "System online" with a time-aware greeting. */
    fun onAppStart() {
        start()
        if (!bootEnabled) return
        OrbStateHolder.requestBoot()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        say(avatar.bootLine + " " + Lines.greeting(avatar, hour), AutoMood.baseMood(app), follow = false)
    }

    // ---------- wake ----------

    fun onWake() {
        start()
        main.removeCallbacks(timeout)
        showSurface()
        OrbStateHolder.setMood(AutoMood.baseMood(app))
        OrbStateHolder.setState(OrbState.LISTENING)
        host.speak(wakeLine(), avatar, {
            OrbStateHolder.setState(OrbState.SPEAKING)
        }, {
            OrbStateHolder.setState(OrbState.LISTENING)
            OrbStateHolder.setLevel(0f)
            host.startListening()
            main.postDelayed(timeout, 9000)
        })
    }

    /** Call from RecognitionListener.onRmsChanged (about -2..10 dB). */
    fun onMicLevel(rmsDb: Float) {
        if (OrbStateHolder.snap.state == OrbState.LISTENING) {
            OrbStateHolder.setLevel(((rmsDb + 2f) / 12f).coerceIn(0f, 1f))
        }
    }

    /** Optional: real audio level (0..1) while speaking. If you skip it the orb pulses by itself. */
    fun onSpeechLevel(level: Float) {
        if (OrbStateHolder.snap.state == OrbState.SPEAKING) OrbStateHolder.setLevel(level)
    }

    // ---------- what the user said ----------

    fun onTranscript(raw: String) {
        main.removeCallbacks(timeout)
        val text = raw.trim()
        if (text.isEmpty()) {
            dismiss()
            return
        }
        OrbStateHolder.setLevel(0f)
        OrbStateHolder.setState(OrbState.THINKING)

        when (val intent = VoiceIntentRouter.route(text)) {
            is VoiceIntent.SwitchAvatar -> {
                avatar = intent.avatar
                OrbStateHolder.requestBoot()
                say(avatar.bootLine, AutoMood.baseMood(app))
            }
            VoiceIntent.Silence -> {
                main.removeCallbacks(timeout)
                host.stopSpeaking()
                OrbStateHolder.setState(OrbState.LISTENING)
                host.startListening()
                main.postDelayed(timeout, 9000)
            }
            VoiceIntent.EndSession -> {
                host.stopSpeaking()
                dismiss()
            }
            VoiceIntent.Dismiss -> dismiss()
            VoiceIntent.Time -> {
                val now = Date()
                val tm = SimpleDateFormat("h:mm", Locale.ENGLISH).format(now)
                val dt = SimpleDateFormat("EEEE, d MMMM", Locale("hi", "IN")).format(now)
                say(Lines.time(avatar, tm, dt), OrbMood.CALM, HoloData("समय", tm, dt))
            }
            VoiceIntent.Weather -> Online.weather(app) { w ->
                if (w == null) {
                    say(Lines.weatherFail(avatar), OrbMood.SERIOUS)
                } else {
                    say(Lines.weather(avatar, w.tempC, w.desc), AutoMood.baseMood(app).takeIf { it == OrbMood.NIGHT } ?: OrbMood.CALM,
                        HoloData("मौसम", "${w.tempC}°C", w.desc))
                }
            }
            VoiceIntent.News -> Online.news { titles ->
                if (titles.isEmpty()) {
                    say(Lines.newsFail(avatar), OrbMood.SERIOUS)
                } else {
                    say(Lines.news(avatar, titles), OrbMood.CALM,
                        HoloData("खबर", null, titles.joinToString("\n") { "• $it" }, wide = true))
                }
            }
            VoiceIntent.SystemCheck -> {
                val r = SystemCheck.read(app)
                val mood = when {
                    r.lowBattery -> OrbMood.ALERT
                    r.hot -> OrbMood.SERIOUS
                    r.healthy -> OrbMood.HAPPY
                    else -> OrbMood.SERIOUS
                }
                say(Lines.system(avatar, r), mood,
                    HoloData("सिस्टम चेक", "${r.tempC}°C",
                        "बैटरी ${r.battery}% · रैम ${r.ramPct}% · स्टोरेज ${r.storagePct}%"))
            }
            is VoiceIntent.Chat -> host.askAi(intent.text, avatar, { reply ->
                val (mood, clean) = AutoMood.parse(app, reply)
                val holo = if (isLocked()) HoloData(avatar.displayName, null, clean, wide = true) else null
                say(clean, mood, holo)
            }, {
                say(Lines.error(avatar), OrbMood.SERIOUS)
            })
        }
    }

    // ---------- automatic events ----------

    private fun onBatteryLow() {
        val r = SystemCheck.read(app)
        showSurface()
        say(Lines.batteryLow(avatar, r.battery), OrbMood.ALERT,
            HoloData("बैटरी कम", "${r.battery}%", "चार्जर लगाइए"), follow = false)
    }

    // ---------- helpers ----------

    private fun say(text: String, mood: OrbMood, holo: HoloData? = null, follow: Boolean = true) {
        main.removeCallbacks(timeout)
        OrbStateHolder.setMood(mood)
        if (holo != null) OrbStateHolder.postHolo(holo)
        host.speak(text, avatar, {
            OrbStateHolder.setState(OrbState.SPEAKING)
        }, {
            OrbStateHolder.setLevel(0f)
            if (follow) {
                OrbStateHolder.setState(OrbState.LISTENING)
                host.startListening()
                main.postDelayed(timeout, 9000)
            } else {
                OrbStateHolder.setState(OrbState.LISTENING)
                main.postDelayed(timeout, 2500)
            }
        })
    }

    fun dismiss() {
        main.removeCallbacks(timeout)
        OrbStateHolder.setState(OrbState.IDLE)
        OrbStateHolder.setLevel(0f)
        OrbStateHolder.setMood(AutoMood.baseMood(app))
        overlay.hide(1200)
        LockScreenLauncher.close(app)
    }

    private fun isLocked(): Boolean =
        (app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    /** Locked: lock screen activity. In another app or home: touch-through overlay. In our app: nothing, the in-app orb shows. */
    private fun showSurface() {
        when {
            isLocked() -> LockScreenLauncher.launch(app)
            host.isAppInForeground() -> {}
            overlay.canShow() -> overlay.show()
        }
    }

    private fun wakeLine(): String {
        val lines = avatar.wakeLines
        var i = Random.nextInt(lines.size)
        if (lines.size > 1 && i == lastWakeLine) i = (i + 1) % lines.size
        lastWakeLine = i
        return lines[i]
    }
}
