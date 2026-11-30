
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

class JarvisHomeView(context: Context) : ScrollView(context) {

    interface Listener {
        fun onAction(action: String)
        fun onWakeWordChanged(enabled: Boolean)
        fun onCoreTapped()
        fun onNavigation(destination: String)
    }

    var listener: Listener? = null

    private val root = LinearLayout(context)
    private val cyan = Color.rgb(46, 220, 255)
    private val muted = Color.rgb(139, 177, 202)
    private val panelColor = Color.rgb(15, 35, 58)

    private val hud = OrbView(context)
    private lateinit var hologramPanel: HologramPanelView
    private lateinit var orbStatusText: TextView
    private val wakeSwitch = Switch(context)
    private lateinit var systemStatus: TextView

    init {
        setBackgroundColor(Color.rgb(5, 15, 30))
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER

        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(28), dp(20), dp(24))
        addView(root)

        buildHeader()
        buildReactor()
        buildActions()
        buildWakeWord()
        buildNavigation()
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

        systemStatus = TextView(context).apply {
            text = "● SYSTEM READY"
            textSize = 11f
            letterSpacing = 0.12f
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(8))
        }
        root.addView(systemStatus, match())
    }

    private fun buildReactor() {
        val container = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(8))
        }

        hud.setState(OrbView.OrbState.LISTENING)
        hud.isClickable = true
        hud.contentDescription = "Nexula live voice reactor. Tap to start speaking."
        hud.setOnClickListener { listener?.onCoreTapped() }

        val reactorStage = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        reactorStage.addView(
            hud,
            FrameLayout.LayoutParams(dp(230), dp(230), Gravity.CENTER)
        )
        hologramPanel = HologramPanelView(context)
        reactorStage.addView(
            hologramPanel,
            FrameLayout.LayoutParams(dp(148), dp(66), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(2)
                marginEnd = dp(2)
            }
        )
        container.addView(reactorStage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(250)
        ))

        orbStatusText = TextView(context).apply {
            text = "तैयार हूँ"
            textSize = 12f
            letterSpacing = 0.06f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(1), 0, dp(6))
        }
        container.addView(orbStatusText, match())

        val label = TextView(context).apply {
            text = "NEXULA CORE"
            textSize = 12f
            letterSpacing = 0.2f
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }
        container.addView(label, match())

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

    fun setHudState(state: JarvisHUD.State) {
        val orbState = when (state) {
            JarvisHUD.State.THINKING -> OrbView.OrbState.THINKING
            JarvisHUD.State.SPEAKING -> OrbView.OrbState.SPEAKING
            JarvisHUD.State.LISTENING,
            JarvisHUD.State.IDLE -> OrbView.OrbState.LISTENING
        }
        hud.setState(orbState)
        orbStatusText.text = when (state) {
            JarvisHUD.State.LISTENING -> "सुन रहा हूँ"
            JarvisHUD.State.THINKING -> "सोच रहा हूँ"
            JarvisHUD.State.SPEAKING -> "बोल रहा हूँ"
            JarvisHUD.State.IDLE -> "तैयार हूँ"
        }
    }

    fun setAudioLevel(level: Float) {
        hud.setLevel(level)
    }

    fun setMood(mood: OrbMood) {
        hud.setMood(mood)
    }

    fun startBootSequence(onComplete: (() -> Unit)? = null) {
        hud.startBootSequence(onComplete)
    }

    fun cancelBootSequence() {
        hud.cancelBootSequence()
    }

    fun showHologram(title: String, message: String) {
        hologramPanel.showPanel(title, message)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        wakeSwitch.isChecked = enabled
        wakeSwitch.text = if (enabled) "ON" else "OFF"
    }

    fun setWakeStatus(state: String) {
        systemStatus.text = when (state) {
            WakeWordService.STATE_LISTENING -> "● WAKE WORD LISTENING"
            WakeWordService.STATE_LOADING -> "● WAKE WORD STARTING"
            WakeWordService.STATE_PAUSED -> "● WAKE WORD PAUSED — READY"
            WakeWordService.STATE_ERROR -> "● WAKE WORD ERROR"
            else -> "● SYSTEM READY"
        }
        systemStatus.setTextColor(if (state == WakeWordService.STATE_ERROR) Color.RED else cyan)
        if (state == WakeWordService.STATE_LISTENING) {
            setHudState(JarvisHUD.State.LISTENING)
        } else if (state == WakeWordService.STATE_OFF || state == WakeWordService.STATE_ERROR) {
            setHudState(JarvisHUD.State.IDLE)
        }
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
