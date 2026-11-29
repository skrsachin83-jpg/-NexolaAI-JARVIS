
package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class JarvisToolsView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onToolSelected(tool: String)
    }

    var listener: Listener? = null

    private val navy = Color.rgb(7, 22, 40)
    private val panel = Color.rgb(15, 43, 68)
    private val cyan = Color.rgb(0, 220, 255)
    private val white = Color.rgb(225, 243, 255)
    private val muted = Color.rgb(135, 174, 200)

    private lateinit var toolsContainer: LinearLayout

    init {
        orientation = VERTICAL
        setBackgroundColor(navy)
        setPadding(dp(16), dp(16), dp(16), dp(16))

        createHeader()
        createToolsList()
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
            text = "J.A.R.V.I.S. CONTROL CENTER"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(20))
        }

        addView(title)
        addView(subtitle)
    }

    private fun createToolsList() {
        val scrollView = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        toolsContainer = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        scrollView.addView(
            toolsContainer,
            ScrollView.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            scrollView,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        addSection("PHONE CONTROL")

        addTool(
            "APP LAUNCHER",
            "Open installed applications",
            "APP_LAUNCHER"
        )

        addTool(
            "PHONE & DIALER",
            "Open phone and dialer",
            "PHONE"
        )

        addTool(
            "CAMERA",
            "Open device camera",
            "CAMERA"
        )

        addTool(
            "DEVICE SETTINGS",
            "Manage Android settings",
            "SETTINGS"
        )

        addSection("AI & INTELLIGENCE")

        addTool(
            "WEB RESEARCH",
            "Search the web and gather information",
            "WEB_SEARCH"
        )

        addTool(
            "FILE ANALYSIS",
            "Analyze documents and PDF files",
            "FILE_ANALYSIS"
        )

        addTool(
            "VISION ANALYSIS",
            "Understand images using AI vision",
            "VISION"
        )

        addTool(
            "AI CHAT",
            "Start a conversation with Nexula",
            "AI_CHAT"
        )

        addSection("SYSTEM")

        addTool(
            "WAKE WORD",
            "Manage Nexula background listening",
            "WAKE_WORD"
        )

        addTool(
            "VOICE SETTINGS",
            "Manage voice and speech preferences",
            "VOICE_SETTINGS"
        )
    }

    private fun addSection(title: String) {
        val section = TextView(context).apply {
            text = title
            textSize = 10f
            letterSpacing = 0.13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            setPadding(dp(4), dp(18), dp(4), dp(9))
        }

        toolsContainer.addView(
            section,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun addTool(
        title: String,
        description: String,
        action: String
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = roundedBackground(panel, 14)
            isClickable = true
            isFocusable = true

            setOnClickListener {
                listener?.onToolSelected(action)
            }
        }

        val titleView = TextView(context).apply {
            text = title
            textSize = 13f
            letterSpacing = 0.06f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
        }

        val descriptionView = TextView(context).apply {
            text = description
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(5), 0, 0)
        }

        card.addView(titleView)
        card.addView(descriptionView)

        toolsContainer.addView(
            card,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(9)
            }
        )
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(
                dp(1),
                Color.argb(75, 0, 220, 255)
            )
        }
    }

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }
}
