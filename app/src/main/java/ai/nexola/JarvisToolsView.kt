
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

class JarvisToolsView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onOptionSelected(option: String)
    }

    var listener: Listener? = null

    private val navy = NexulaTheme.BACKGROUND
    private val panel = NexulaTheme.PANEL
    private val cyan = NexulaTheme.CYAN
    private val white = NexulaTheme.TEXT_PRIMARY
    private val muted = NexulaTheme.TEXT_MUTED

    init {
        orientation = VERTICAL
        background = NexulaTheme.screenBackground()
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
            text = "HOLOGRAPHIC SYSTEM CONSOLE"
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

        addSection(list, "PHONE & APP CONTROL")

        addOption(list, "INSTALLED APPS",
            "Browse and launch apps installed on this phone", "APP_LAUNCHER")

        addOption(list, "PHONE / DIALER",
            "Open the phone dialer; calls are never placed automatically", "PHONE")

        addOption(list, "CAMERA",
            "Open the device camera", "CAMERA")

        addOption(list, "DEVICE SETTINGS",
            "Open Android settings", "SETTINGS")

        addSection(list, "AI & PRODUCTIVITY")

        addOption(list, "WEB SEARCH",
            "Search the web using Nexula", "WEB_SEARCH")

        addOption(list, "FILE PICKER",
            "Choose a file for supported analysis", "FILE_ANALYSIS")

        addOption(list, "AI VISION",
            "Open image analysis", "VISION")

        addOption(list, "AI CHAT",
            "Open the Nexula AI conversation", "AI_CHAT")

        addSection(list, "VOICE")

        addOption(list, "WAKE WORD",
            "Enable or disable background listening", "WAKE_WORD")

        addOption(list, "VOICE SETTINGS",
            "Open speech and voice preferences", "VOICE_SETTINGS")

        addOption(list, "VOICE TRAINING STUDIO",
            "Record 4 voice datasets (20 samples each), review recordings and export the ZIP for model training", "VOICE_TRAINING")

        addOption(list, "WAKE WORD TEST",
            "Test Nexula wake-word detection and microphone behavior", "WAKE_TEST")

        addSection(list, "MEETING NOTES")

        addOption(list, "MEETING NOTES",
            "Start recording only after confirmation, stop from the persistent notification, and review or delete summaries saved on this device", "MEETING_NOTES")
    }

    private fun addSection(
        parent: LinearLayout,
        title: String
    ) {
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

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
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
