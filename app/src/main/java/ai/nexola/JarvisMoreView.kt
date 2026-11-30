
package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class JarvisMoreView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onOptionSelected(option: String)
    }

    var listener: Listener? = null

    private val navy = Color.rgb(7, 22, 40)
    private val panel = Color.rgb(15, 43, 68)
    private val cyan = Color.rgb(0, 220, 255)
    private val white = Color.rgb(225, 243, 255)
    private val muted = Color.rgb(135, 174, 200)

    init {
        orientation = VERTICAL
        setBackgroundColor(navy)
        setPadding(dp(16), dp(16), dp(16), dp(16))

        createHeader()
        createOptions()
        createFooter()
    }

    private fun createHeader() {
        val title = TextView(context).apply {
            text = NexulaTheme.BRAND_NAME
            textSize = 24f
            letterSpacing = 0.14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(context).apply {
            text = "SYSTEM CONFIGURATION & INFORMATION"
            textSize = 9f
            letterSpacing = 0.10f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(20))
        }

        addView(title)
        addView(subtitle)
    }

    private fun createOptions() {
        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        val list = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        scroll.addView(
            list,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        addSection(list, "ASSISTANT SETTINGS")

        addOption(list, "WAKE WORD",
            "Enable or disable Nexula background listening", "WAKE_WORD")

        addOption(list, "WAKE WORD TEST",
            "Test microphone, wake detection and sensitivity on this phone", "WAKE_TEST")

        addOption(list, "BACKGROUND RELIABILITY",
            "Review Android battery restrictions that can stop wake listening when locked", "BACKGROUND_RELIABILITY")

        addOption(list, "VOICE & SPEECH",
            "Speech language and voice preferences", "VOICE_SETTINGS")

        addOption(list, "BOOT-UP SEQUENCE",
            "Toggle the 4.5-second reactor startup animation and spoken system greeting", "BOOT_UP")

        addOption(list, "WEATHER LOCATION",
            "Set the city used by the free Open-Meteo weather service", "WEATHER_LOCATION")

        addOption(list, "CHARGING DESK MODE",
            "Full-screen clock, NIGHT reactor, weather and battery while charging", "CHARGING_DESK")

        addOption(list, "SHAKE TO WAKE",
            "Two firm shakes within 1.2 seconds activate Nexula; requires Wake Word ON", "SHAKE_WAKE")

        addOption(list, "SHAKE SENSITIVITY",
            "Adjust how firmly the phone must be shaken", "SHAKE_SENSITIVITY")
        addOption(list, "ASSISTANT PERSONALITY",
            "Choose Nexula’s response style: JARVIS, professional, friendly, witty or concise", "PERSONALITY")

        addOption(list, "RECOGNITION START SOUND",
            "Understand the Android speech-recognition beep and voice options", "SOUND_SETTINGS")

        addSection(list, "AI & MEMORY")

        addOption(list, "AI PROVIDER STATUS",
            "Check available AI services", "PROVIDER_STATUS")

        addOption(list, "CHAT HISTORY",
            "View or clear saved conversations", "CHAT_HISTORY")

        addOption(list, "SCHEDULED TASKS",
            "View and cancel pending reminders and WhatsApp message tasks", "SCHEDULED_TASKS")

        addOption(list, "PRECISE REMINDER TIMING",
            "Allow exact alarms so reminders can fire at the selected time", "EXACT_ALARM_SETTINGS")

        addOption(list, "MEMORY SETTINGS",
            "Manage conversation memory", "MEMORY_SETTINGS")

        addSection(list, "DEVICE & PRIVACY")

        addOption(list, "APP PERMISSIONS",
            "Review microphone, camera and file permissions", "APP_PERMISSIONS")

        addOption(list, "PRIVACY",
            "Review privacy and data controls", "PRIVACY")

        addOption(list, "ABOUT NEXULA",
            "Assistant information and version", "ABOUT")
    }

    private fun addSection(parent: LinearLayout, title: String) {
        val heading = TextView(context).apply {
            text = title
            textSize = 10f
            letterSpacing = 0.13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            setPadding(dp(4), dp(17), dp(4), dp(9))
        }
        parent.addView(heading)
    }

    private fun addOption(
        parent: LinearLayout,
        title: String,
        description: String,
        option: String
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = roundedBackground(panel, 14)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                listener?.onOptionSelected(option)
            }
        }

        val heading = TextView(context).apply {
            text = title
            textSize = 13f
            letterSpacing = 0.05f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
        }

        val detail = TextView(context).apply {
            text = description
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(5), 0, 0)
        }

        card.addView(heading)
        card.addView(detail)

        parent.addView(
            card,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(9)
            }
        )
    }

    private fun createFooter() {
        val footer = TextView(context).apply {
            text = "N·E·X·U·L·A  •  PERSONAL AI ASSISTANT"
            textSize = 9f
            letterSpacing = 0.08f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }

        addView(
            footer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun roundedBackground(color: Int, radius: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), Color.argb(75, 0, 220, 255))
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
