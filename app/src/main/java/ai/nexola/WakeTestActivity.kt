package ai.nexola

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

/**
 * NEXULA WAKE WORD - TEST SCREEN (Phase 1)
 * Big ON/OFF button, real service status, live probability bar, sensitivity slider.
 * It is a separate launcher icon ("Nexula Wake Test") so the main chat screen is not touched.
 */
class WakeTestActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var detailView: TextView
    private lateinit var toggle: Button
    private lateinit var probBar: ProgressBar
    private lateinit var probText: TextView
    private lateinit var sensText: TextView
    private lateinit var countText: TextView
    private lateinit var lastWakeText: TextView
    private lateinit var armedView: TextView
    private lateinit var debugView: TextView
    private val debugEvents = mutableListOf<String>()

    private val ui = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private var lastWakeInfo = ""

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                WakeWordService.BROADCAST_STATE -> refresh()
                WakeWordService.BROADCAST_WAKE -> {
                    val p = intent.getFloatExtra(WakeWordService.EXTRA_PROB, 0f)
                    val id = intent.getStringExtra(WakeWordService.EXTRA_AVATAR_ID) ?: "NEXULA"
                    val t = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
                    lastWakeInfo = "Last wake: $id at $t (probability " + String.format(Locale.US, "%.2f", p) + ")"
                    debugEvents.add(0, "$t  $id  p=" + String.format(Locale.US, "%.3f", p))
                    while (debugEvents.size > 20) debugEvents.removeAt(debugEvents.lastIndex)
                    getSharedPreferences(WakeWordService.PREFS, Context.MODE_PRIVATE).edit()
                        .putString("wake_debug_log", debugEvents.joinToString("\n")).apply()
                    refresh()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val savedDebug = getSharedPreferences(WakeWordService.PREFS, Context.MODE_PRIVATE)
            .getString("wake_debug_log", "") ?: ""
        debugEvents.addAll(savedDebug.split("\n").filter { it.isNotBlank() }.take(20))

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(24), dp(20), dp(24))
        root.setBackgroundColor(Color.parseColor("#F5F7FB"))

        fun text(size: Float, color: String, bold: Boolean): TextView {
            val t = TextView(this)
            t.textSize = size
            t.setTextColor(Color.parseColor(color))
            if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(10)
            t.layoutParams = lp
            return t
        }

        val title = text(22f, "#14243A", true)
        title.text = "Nexula Wake Word - Test"
        root.addView(title)

        statusView = text(20f, "#14243A", true)
        root.addView(statusView)

        detailView = text(14f, "#5B6676", false)
        root.addView(detailView)

        toggle = Button(this)
        val tlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64))
        tlp.topMargin = dp(16)
        toggle.layoutParams = tlp
        toggle.textSize = 18f
        toggle.setOnClickListener { onToggle() }
        root.addView(toggle)

        val batteryButton = Button(this).apply {
            text = "ALLOW BACKGROUND LISTENING"
            textSize = 12f
            setOnClickListener {
                try {
                    val pm = getSystemService(POWER_SERVICE) as PowerManager
                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                        !pm.isIgnoringBatteryOptimizations(packageName)
                    ) {
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:$packageName"))
                    } else {
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")))
                    } catch (_: Exception) {
                        detailView.text = "Battery settings इस फोन पर उपलब्ध नहीं हैं।"
                    }
                }
            }
        }
        root.addView(batteryButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(8) })

        val probLabel = text(14f, "#5B6676", false)
        probLabel.text = "Live wake probability (should jump high when you say Nexula)"
        root.addView(probLabel)

        probBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        probBar.max = 100
        val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18))
        plp.topMargin = dp(6)
        probBar.layoutParams = plp
        root.addView(probBar)

        probText = text(14f, "#14243A", false)
        root.addView(probText)

        sensText = text(14f, "#14243A", true)
        root.addView(sensText)

        val seek = SeekBar(this)
        seek.max = 70 // 0.25 .. 0.95
        val saved = getSharedPreferences(WakeWordService.PREFS, Context.MODE_PRIVATE)
            .getFloat(WakeWordService.PREF_THRESHOLD_PREFIX + "nexula", -1f)
        val startProgress = if (saved > 0f) Math.round(saved * 100f) - 25 else 41
        seek.progress = startProgress.coerceIn(0, 70)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        seek.layoutParams = slp
        sensText.text = if (saved > 0f) sensLabel(saved) else "Threshold: model default (move the slider to change)"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val th = (progress + 25) / 100f
                WakeWordService.setThreshold(this@WakeTestActivity, "NEXULA", th)
                sensText.text = sensLabel(th)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val th = ((seekBar?.progress ?: 41) + 25) / 100f
                WakeWordService.setThreshold(this@WakeTestActivity, "NEXULA", th)
            }
        })
        root.addView(seek)
        listOf("JARVIS", "ULTRON", "FRIDAY", "RIYA").forEach { addSensitivityControl(root, it) }

        armedView = text(14f, "#1B8A3C", true)
        root.addView(armedView)
        debugView = text(12f, "#5B6676", false)
        root.addView(debugView)

        countText = text(16f, "#14243A", true)
        root.addView(countText)

        lastWakeText = text(14f, "#5B6676", false)
        root.addView(lastWakeText)

        val help = text(13f, "#5B6676", false)
        help.text = "How to test:\\n" +
            "1. Press TURN ON and allow microphone permission.\\n" +
            "2. ARMED lists only names with a valid ONNX file and matching JSON. Missing files do not crash and cannot wake.\\n" +
            "3. Say each armed name from idle with screen off, while locked, and after swiping the app away.\\n" +
            "4. Read 20 normal sentences containing Friday/Jarvis/day names; count any false wake in the local trigger log. No audio is stored in this log.\\n" +
            "5. Tune each character's own sensitivity slider. Lower threshold is more sensitive; higher threshold is stricter.\\n" +
            "6. Samsung: Settings > Apps > NexolaAI > Battery > Unrestricted for background listening." 
        root.addView(help)

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        // The test screen keeps listening by itself after each wake word.
        WakeWordService.autoResumeMs = 1500L
        refresh()
    }

    override fun onStart() {
        super.onStart()
        val f = IntentFilter()
        f.addAction(WakeWordService.BROADCAST_STATE)
        f.addAction(WakeWordService.BROADCAST_WAKE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, f)
        }
        receiverRegistered = true
        WakeWordService.probListener = { p, gated ->
            runOnUiThread {
                probBar.progress = Math.round(p * 100f)
                probText.text = if (gated) "Quiet / no speech (model idle)"
                else "probability " + String.format(Locale.US, "%.2f", p)
            }
        }
        refresh()
    }

    override fun onStop() {
        WakeWordService.probListener = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(receiver)
            } catch (ignored: Exception) {
            }
            receiverRegistered = false
        }
        super.onStop()
    }

    private fun addSensitivityControl(root: LinearLayout, id: String) {
        val prefs = getSharedPreferences(WakeWordService.PREFS, Context.MODE_PRIVATE)
        val key = WakeWordService.PREF_THRESHOLD_PREFIX + id.lowercase(Locale.US)
        val saved = prefs.getFloat(key, 0.85f)
        val label = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#14243A"))
            text = "$id sensitivity: " + String.format(Locale.US, "%.2f", saved)
        }
        root.addView(label)
        val seek = SeekBar(this).apply {
            max = 70
            progress = (saved * 100f).toInt().minus(25).coerceIn(0, 70)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val threshold = (progress + 25) / 100f
                    label.text = "$id sensitivity: " + String.format(Locale.US, "%.2f", threshold)
                    WakeWordService.setThreshold(this@WakeTestActivity, id, threshold)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        root.addView(seek)
    }

    private fun sensLabel(th: Float): String =
        "Threshold: " + String.format(Locale.US, "%.2f", th) + "   (lower = triggers easier)"

    private fun refresh() {
        runOnUiThread {
            val s = WakeWordService.state
            val on = s != WakeWordService.STATE_OFF
            statusView.text = when (s) {
                WakeWordService.STATE_LISTENING -> "LISTENING - say \"Nexula\""
                WakeWordService.STATE_LOADING -> "Loading model..."
                WakeWordService.STATE_PAUSED -> "Paused / heard you"
                WakeWordService.STATE_ERROR -> "ERROR"
                else -> "OFF - not listening"
            }
            statusView.setTextColor(
                Color.parseColor(
                    when (s) {
                        WakeWordService.STATE_LISTENING -> "#1B8A3C"
                        WakeWordService.STATE_ERROR -> "#B00020"
                        WakeWordService.STATE_OFF -> "#5B6676"
                        else -> "#8A6A2C"
                    }
                )
            )
            detailView.text = WakeWordService.message
            toggle.text = if (s == WakeWordService.STATE_ERROR) "RETRY" else if (on) "TURN OFF" else "TURN ON"
            toggle.setTextColor(Color.WHITE)
            toggle.setBackgroundColor(Color.parseColor(if (on) "#B00020" else "#14243A"))
            countText.text = "Wake calls heard: " + WakeWordService.wakeCount
            lastWakeText.text = lastWakeInfo
            armedView.text = "ARMED: " + (WakeWordService.armedWakeNames.ifEmpty { setOf("loading / none") }.joinToString())
            debugView.text = "LOCAL TRIGGERS (no audio saved):\n" + debugEvents.joinToString("\n")
            if (!on) {
                probBar.progress = 0
                probText.text = ""
            }
        }
    }

    private fun onToggle() {
        if (WakeWordService.state == WakeWordService.STATE_ERROR) {
            WakeWordService.stop(this)
            ui.postDelayed({ onToggle() }, 500)
            return
        }
        if (WakeWordService.isActive()) {
            WakeWordService.stop(this)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val perms = if (Build.VERSION.SDK_INT >= 33) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                arrayOf(Manifest.permission.RECORD_AUDIO)
            }
            requestPermissions(perms, REQ_PERMS)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            return
        }
        if (!WakeWordService.start(this)) detailView.text = WakeWordService.message
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMS && requestCode != REQ_NOTIF) return
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notificationGranted = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (micGranted && notificationGranted) {
            if (!WakeWordService.isActive() && !WakeWordService.start(this)) {
                detailView.text = WakeWordService.message
            }
        } else if (!micGranted) {
            detailView.text = "Microphone permission denied. Open Settings > Apps > NexolaAI > Permissions > Microphone."
        } else {
            detailView.text = "Notification permission is required to show the active microphone listening notification."
        }
    }

    override fun onDestroy() {
        WakeWordService.autoResumeMs = 0L
        super.onDestroy()
    }

    companion object {
        private const val REQ_PERMS = 77
        private const val REQ_NOTIF = 78
    }
}
