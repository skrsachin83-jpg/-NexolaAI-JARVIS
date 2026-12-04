package ai.nexola

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.Switch
import android.widget.LinearLayout
import android.widget.TextView

/** User-facing Wake Word status and Samsung background execution guidance. */
class WakeWordSettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.isHapticFeedbackEnabled = false
        val prefs = getSharedPreferences("nexolaai", MODE_PRIVATE)
        val enabled = prefs.getBoolean("wake_enabled", false)
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val unrestricted = power.isIgnoringBatteryOptimizations(packageName)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 36, 28, 28)
        }
        root.addView(TextView(this).apply {
            text = "WAKE WORD SETTINGS"
            textSize = 22f
            setPadding(0, 0, 0, 18)
        })
        root.addView(TextView(this).apply {
            text = if (enabled) "Wake Word is ON" else "Wake Word is OFF"
            textSize = 18f
            setPadding(0, 0, 0, 12)
        })
        root.addView(Switch(this).apply {
            text = "Startup greeting"
            isChecked = prefs.getBoolean("startup_greeting_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("startup_greeting_enabled", checked).apply()
            }
        })
        root.addView(Switch(this).apply {
            text = "Shake to wake"
            isChecked = prefs.getBoolean("shake_wake_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("shake_wake_enabled", checked).apply()
            }
        })
        root.addView(TextView(this).apply {
            text = "Wake Word microphone service starts only after you enable it from the Home screen. It is OFF by default and is not auto-started at boot."
            textSize = 14f
            setPadding(0, 0, 0, 18)
        })
        root.addView(TextView(this).apply {
            text = "Samsung battery guidance\n\n1. Open Settings → Battery → Background usage limits.\n2. Open Never sleeping apps.\n3. Add NexolaAI if you want Wake Word to keep working when the screen is off.\n4. In App info → Battery, choose Unrestricted if Samsung still suspends the service.\n\nBattery optimization exemption: " + if (unrestricted) "Allowed" else "Not allowed"
            textSize = 14f
            setPadding(0, 0, 0, 20)
        })
        root.addView(Button(this).apply {
            text = "Open Android battery settings"
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
        })
        root.addView(Button(this).apply {
            text = "Call Readiness — check all requirements"
            setOnClickListener { startActivity(Intent(this@WakeWordSettingsActivity, CallReadinessActivity::class.java)) }
        })
        root.addView(Button(this).apply {
            text = "Back to Wake Word control"
            setOnClickListener { finish() }
        })
        setContentView(root)
    }
}
