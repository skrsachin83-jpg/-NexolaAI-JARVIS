package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Full-screen, touch-to-dismiss charging desk. It owns no sensors or network access. */
class ChargingDeskView(context: Context) : FrameLayout(context) {
    private val cyan = Color.rgb(56, 214, 245)
    private val muted = Color.rgb(132, 170, 196)
    private val white = Color.rgb(226, 243, 255)
    private val clock = TextView(context)
    private val date = TextView(context)
    private val battery = TextView(context)
    private val weatherTitle = TextView(context)
    private val weather = TextView(context)
    private val orb = OrbView(context)
    private val handler = Handler(Looper.getMainLooper())
    private var exitAction: (() -> Unit)? = null
    private val clockTick = object : Runnable {
        override fun run() {
            clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            date.text = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 1000L)
        }
    }

    init {
        setBackgroundColor(Color.rgb(2, 9, 20))
        isClickable = true
        setOnClickListener { exitAction?.invoke() }
        val wide = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
        val content = LinearLayout(context).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(20), dp(22), dp(20))
        }
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val clockPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = panelBackground()
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }
        clock.apply { textSize = if (wide) 48f else 56f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); setTextColor(cyan); gravity = Gravity.CENTER; includeFontPadding = false }
        date.apply { textSize = 12f; setTextColor(muted); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        clockPanel.addView(clock, match())
        clockPanel.addView(date, match())

        val reactorPanel = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            gravity = Gravity.CENTER
        }
        orb.setMood(OrbMood.NIGHT)
        reactorPanel.addView(orb, LayoutParams(dp(210), dp(210), Gravity.CENTER))

        val infoPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = panelBackground()
            setPadding(dp(16), dp(18), dp(16), dp(18))
        }
        battery.apply { textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(white); gravity = Gravity.CENTER }
        weatherTitle.apply { textSize = 10f; letterSpacing = 0.12f; typeface = Typeface.DEFAULT_BOLD; setTextColor(cyan); gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(6)) }
        weather.apply { textSize = 12f; setTextColor(muted); gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }
        infoPanel.addView(battery, match())
        infoPanel.addView(weatherTitle, match())
        infoPanel.addView(weather, match())

        if (wide) {
            content.addView(clockPanel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            content.addView(reactorPanel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.2f))
            content.addView(infoPanel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            content.addView(clockPanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            content.addView(reactorPanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            content.addView(infoPanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val hint = TextView(context).apply {
            text = "NEXULA CHARGING DESK  •  TAP ANYWHERE TO EXIT"
            textSize = 9f
            letterSpacing = 0.10f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
            isClickable = false
        }
        val hintParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        addView(hint, hintParams)
        clockTick.run()
    }

    fun setOnExit(action: () -> Unit) { exitAction = action }
    fun setMood(mood: OrbMood) { orb.setMood(mood) }
    fun updateBattery(percent: Int, charging: Boolean) {
        battery.text = if (percent >= 0) "BATTERY  $percent%  •  ${if (charging) "CHARGING" else "CONNECTED"}" else "BATTERY STATUS UNAVAILABLE"
    }
    fun updateWeather(title: String, value: String) { weatherTitle.text = title; weather.text = value }
    fun stopClock() { handler.removeCallbacksAndMessages(null) }

    private fun panelBackground() = GradientDrawable().apply {
        setColor(Color.argb(125, 10, 30, 52))
        cornerRadius = dp(20).toFloat()
        setStroke(dp(1), Color.argb(85, 56, 214, 245))
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun match() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
}