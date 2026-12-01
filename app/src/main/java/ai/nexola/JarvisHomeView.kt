
package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class JarvisHomeView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onAction(action: String)
        fun onWakeWordChanged(enabled: Boolean)
        fun onNavigation(destination: String)
    }

    var listener: Listener? = null

    private val root = LinearLayout(context)
    private val cyan = Color.rgb(46, 220, 255)
    private val muted = Color.rgb(139, 177, 202)
    private val panelColor = Color.rgb(15, 35, 58)

    private val ambientOrb = ai.nexola.jarvis.OrbView(context).apply { maxFps = 24 }
    private lateinit var avatarLabel: TextView
    private val wakeSwitch = Switch(context)

    init {
        setBackgroundColor(Color.rgb(5, 15, 30))

        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(28), dp(20), dp(24))

        // Full-screen ambient energy stays behind the existing Home UI and is visible
        // only while OrbStateHolder is LISTENING / THINKING / SPEAKING.
        addView(
            ai.nexola.jarvis.AmbientHudView(context),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        // The Arc Reactor is rendered only during an explicitly activated character session.
        ai.nexola.jarvis.OrbStateHolder.setHomeAmbient(false)
        addView(
            ambientOrb,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Color.TRANSPARENT)
            addView(root)
        }
        addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        buildHeader()
        buildReactor()
        buildActions()
        buildWakeWord()
        buildNavigation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ai.nexola.jarvis.OrbStateHolder.setHomeAmbient(false)
    }

    override fun onDetachedFromWindow() {
        ai.nexola.jarvis.OrbStateHolder.setHomeAmbient(false)
        super.onDetachedFromWindow()
    }

    private fun buildHeader() {
        val brand = TextView(context).apply {
            text = "N·E·X·U·L·A"
            textSize = 27f
            letterSpacing = 0.12f
            setTextColor(cyan)
            typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(brand, match())

        val subtitle = TextView(context).apply {
            text = "J.A.R.V.I.S. INTERFACE"
            textSize = 10f
            letterSpacing = 0.28f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, match())

        val status = TextView(context).apply {
            text = "● SYSTEM READY"
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(8))
        }
        root.addView(status, match())
    }

    private fun buildReactor() {
        val container = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(8))
        }

        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)

        avatarLabel = TextView(context).apply {
            text = "JARVIS CORE"
            textSize = 12f
            letterSpacing = 0.2f
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }
        container.addView(avatarLabel, match())

        val sub = TextView(context).apply {
            text = "PERSONAL AI ASSISTANT"
            textSize = 9f
            letterSpacing = 0.15f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(10))
        }
        container.addView(sub, match())

        root.addView(container, match())
    }

    private fun buildActions() {
        val heading = sectionTitle("COMMAND CENTER")
        root.addView(heading, match())

        val actions = listOf(
            Pair("AI CHAT", "CHAT"),
            Pair("LIVE VOICE", "VOICE"),
            Pair("VISION", "VISION"),
            Pair("PHONE CONTROL", "PHONE")
        )

        for (i in actions.indices step 2) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }

            row.addView(
                actionButton(actions[i].first, actions[i].second),
                weightedParams()
            )

            if (i + 1 < actions.size) {
                row.addView(
                    actionButton(actions[i + 1].first, actions[i + 1].second),
                    weightedParams()
                )
            }

            root.addView(row, match())
        }
    }

    private fun actionButton(title: String, action: String): TextView {
        return TextView(context).apply {
            text = title
            textSize = 12f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(cyan)
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBackground(panelColor, cyan)
            setPadding(dp(8), dp(22), dp(8), dp(22))
            setOnClickListener {
                listener?.onAction(action)
            }
        }
    }

    private fun buildWakeWord() {
        root.addView(
            sectionTitle("VOICE ACTIVATION"),
            match()
        )

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBackground(panelColor, Color.rgb(35, 85, 115))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = TextView(context).apply {
            text = "WAKE WORD"
            textSize = 13f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }

        val description = TextView(context).apply {
            text = "Say \"Nexula\" to activate"
            textSize = 10f
            setTextColor(muted)
            setPadding(0, dp(5), 0, 0)
        }

        labels.addView(title, match())
        labels.addView(description, match())

        panel.addView(
            labels,
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )

        wakeSwitch.text = "OFF"
        wakeSwitch.textSize = 11f
        wakeSwitch.setTextColor(cyan)
        wakeSwitch.isChecked = false

        wakeSwitch.setOnCheckedChangeListener { _, enabled ->
            wakeSwitch.text = if (enabled) "ON" else "OFF"
            listener?.onWakeWordChanged(enabled)
        }

        panel.addView(wakeSwitch)

        root.addView(panel, match())
    }

    private fun buildNavigation() {
        root.addView(
            sectionTitle("NAVIGATION"),
            match()
        )

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundedBackground(panelColor, Color.rgb(35, 85, 115))
        }

        val destinations = listOf(
            "HOME", "CHAT", "VOICE", "TOOLS", "MORE"
        )

        destinations.forEach { destination ->
            val item = TextView(context).apply {
                text = destination
                textSize = 9f
                letterSpacing = 0.03f
                gravity = Gravity.CENTER
                setTextColor(if (destination == "HOME") cyan else muted)
                setPadding(dp(5), dp(17), dp(5), dp(17))
                setOnClickListener {
                    listener?.onNavigation(destination)
                }
            }

            row.addView(
                item,
                LinearLayout.LayoutParams(0, dp(48), 1f)
            )
        }

        root.addView(row, match())
    }

    fun setAvatar(avatar: ai.nexola.jarvis.Avatar) {
        ai.nexola.jarvis.OrbStateHolder.setAvatar(avatar)
        if (::avatarLabel.isInitialized) {
            avatarLabel.text = "${avatar.displayName.uppercase()} CORE"
            avatarLabel.setTextColor(avatar.baseColor)
        }
    }

    fun setHudState(state: JarvisHUD.State) {
        val orbState = when (state) {
            JarvisHUD.State.IDLE -> ai.nexola.jarvis.OrbState.IDLE
            JarvisHUD.State.LISTENING -> ai.nexola.jarvis.OrbState.LISTENING
            JarvisHUD.State.THINKING -> ai.nexola.jarvis.OrbState.THINKING
            JarvisHUD.State.SPEAKING -> ai.nexola.jarvis.OrbState.SPEAKING
        }
        ai.nexola.jarvis.OrbStateHolder.setState(orbState)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        wakeSwitch.isChecked = enabled
        wakeSwitch.text = if (enabled) "ON" else "OFF"
    }

    private fun sectionTitle(value: String): TextView {
        return TextView(context).apply {
            text = value
            textSize = 10f
            letterSpacing = 0.18f
            setTextColor(muted)
            setPadding(0, dp(20), 0, dp(12))
        }
    }

    private fun roundedBackground(
        color: Int,
        strokeColor: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), strokeColor)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun match(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

    private fun weightedParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, dp(68), 1f).apply {
            setMargins(dp(5), dp(5), dp(5), dp(5))
        }
}
