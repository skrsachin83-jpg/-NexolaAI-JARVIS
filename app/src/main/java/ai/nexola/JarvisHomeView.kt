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
import android.widget.Switch
import android.widget.TextView

/**
 * Stark-inspired, compact holographic command centre.
 * The shared Arc Reactor stays hidden at IDLE and animates only during an active persona session.
 */
class JarvisHomeView(context: Context) : FrameLayout(context) {

    interface Listener {
        fun onAction(action: String)
        fun onWakeWordChanged(enabled: Boolean)
        fun onNavigation(destination: String)
    }

    var listener: Listener? = null

    private val root = LinearLayout(context)
    private val cyan = NexulaTheme.CYAN
    private val white = NexulaTheme.TEXT_PRIMARY
    private val muted = NexulaTheme.TEXT_MUTED
    private val reactor = ai.nexola.jarvis.OrbView(context).apply { maxFps = 30 }
    private lateinit var avatarLabel: TextView
    private lateinit var systemStatus: TextView
    private val wakeSwitch = Switch(context)

    init {
        background = NexulaTheme.screenBackground()
        addView(NexulaTheme.HolographicGridView(context),
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(ai.nexola.jarvis.AmbientHudView(context),
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(18), dp(18), dp(20))
        root.clipChildren = false
        root.clipToPadding = false

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Color.TRANSPARENT)
            addView(root)
        }
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        ai.nexola.jarvis.OrbStateHolder.setHomeAmbient(false)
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
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(context).apply {
            text = "N E X U L A"
            textSize = 21f
            letterSpacing = 0.18f
            setTextColor(cyan)
            typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
        }
        val sub = TextView(context).apply {
            text = "STARK INTELLIGENCE"
            textSize = 8f
            letterSpacing = 0.14f
            setTextColor(muted)
            gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
        }
        top.addView(brand, LinearLayout.LayoutParams(0, dp(34), 1f))
        top.addView(sub, LinearLayout.LayoutParams(0, dp(34), 1f))
        root.addView(top, match())

        root.addView(View(context).apply {
            setBackgroundColor(Color.argb(120, 45, 183, 235))
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(7); bottomMargin = dp(10)
        })

        val statusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        systemStatus = TextView(context).apply {
            text = "●  ASSISTANT CORE READY"
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(NexulaTheme.ONLINE)
        }
        val type = TextView(context).apply {
            text = "PERSONAL AI"
            textSize = 9f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.RIGHT
        }
        statusRow.addView(systemStatus, LinearLayout.LayoutParams(0, dp(26), 1f))
        statusRow.addView(type, LinearLayout.LayoutParams(0, dp(26), 1f))
        root.addView(statusRow, match())
    }

    private fun buildReactor() {
        val stage = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        stage.addView(reactor, FrameLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT
        ))
        root.addView(stage, LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, dp(196)
        ).apply { topMargin = dp(2) })

        avatarLabel = TextView(context).apply {
            text = "NEXULA CORE"
            textSize = 12f
            letterSpacing = 0.2f
            setTextColor(cyan)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(avatarLabel, match())

        root.addView(TextView(context).apply {
            text = "VOICE  •  VISION  •  INTELLIGENCE"
            textSize = 9f
            letterSpacing = 0.16f
            setTextColor(Color.rgb(117, 190, 221))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
            bottomMargin = dp(2)
        })
    }

    private fun buildActions() {
        root.addView(sectionTitle("COMMAND INTERFACE"), match())
        val actions = listOf(
            Triple("◉", "AI CHAT", "CHAT"),
            Triple("⌁", "LIVE VOICE", "VOICE"),
            Triple("◎", "VISION", "VISION"),
            Triple("⌘", "PHONE CONTROL", "PHONE")
        )
        for (i in actions.indices step 2) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            row.addView(actionPanel(actions[i].first, actions[i].second, actions[i].third), weightedParams())
            if (i + 1 < actions.size) {
                row.addView(actionPanel(actions[i + 1].first, actions[i + 1].second, actions[i + 1].third), weightedParams())
            }
            root.addView(row, match())
        }
    }

    private fun actionPanel(symbol: String, title: String, action: String): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = hudPanel(active = action == "VOICE")
            setPadding(dp(12), dp(10), dp(8), dp(10))
            isClickable = true
            isFocusable = true
            val glyph = TextView(context).apply {
                text = symbol
                textSize = 24f
                setTextColor(if (action == "PHONE") NexulaTheme.WARNING else cyan)
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            addView(glyph, LinearLayout.LayoutParams(dp(36), dp(42)))
            addView(TextView(context).apply {
                text = title
                textSize = 10f
                letterSpacing = 0.07f
                setTextColor(white)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { listener?.onAction(action) }
        }
    }

    private fun buildWakeWord() {
        root.addView(sectionTitle("VOICE ACTIVATION"), match())
        val panelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = hudPanel()
            setPadding(dp(14), dp(8), dp(12), dp(8))
        }
        val labels = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(context).apply {
            text = "WAKE WORD"
            textSize = 11f
            letterSpacing = 0.1f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
        })
        labels.addView(TextView(context).apply {
            text = "Say “Nexula” to activate"
            textSize = 9f
            setTextColor(muted)
            setPadding(0, dp(4), 0, 0)
        })
        panelRow.addView(labels, LinearLayout.LayoutParams(0, dp(44), 1f))
        wakeSwitch.text = "OFF"
        wakeSwitch.textSize = 10f
        wakeSwitch.setTextColor(cyan)
        wakeSwitch.isChecked = false
        wakeSwitch.setOnCheckedChangeListener { _, enabled ->
            wakeSwitch.text = if (enabled) "ON" else "OFF"
            listener?.onWakeWordChanged(enabled)
        }
        panelRow.addView(wakeSwitch)
        root.addView(panelRow, match())
    }

    private fun buildNavigation() {
        root.addView(sectionTitle("SYSTEM NAVIGATION"), match())
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = hudPanel()
        }
        listOf("HOME", "CHAT", "VOICE", "TOOLS", "MORE").forEach { destination ->
            row.addView(TextView(context).apply {
                text = destination
                textSize = 8f
                letterSpacing = 0.02f
                gravity = Gravity.CENTER
                setTextColor(if (destination == "HOME") cyan else muted)
                setPadding(dp(3), dp(14), dp(3), dp(14))
                setOnClickListener { listener?.onNavigation(destination) }
            }, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        root.addView(row, match())
    }

    fun setAvatar(avatar: ai.nexola.jarvis.Avatar) {
        ai.nexola.jarvis.OrbStateHolder.setAvatar(avatar)
        if (::avatarLabel.isInitialized) {
            avatarLabel.text = avatar.displayName.uppercase() + " CORE"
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
        if (::systemStatus.isInitialized) {
            val label = when (state) {
                JarvisHUD.State.IDLE -> "●  ASSISTANT CORE READY"
                JarvisHUD.State.LISTENING -> "◉  LISTENING"
                JarvisHUD.State.THINKING -> "◌  ANALYSING"
                JarvisHUD.State.SPEAKING -> "◉  SPEAKING"
            }
            systemStatus.text = label
            systemStatus.setTextColor(
                if (state == JarvisHUD.State.THINKING) NexulaTheme.WARNING else
                    if (state == JarvisHUD.State.IDLE) NexulaTheme.ONLINE else cyan
            )
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        wakeSwitch.isChecked = enabled
        wakeSwitch.text = if (enabled) "ON" else "OFF"
    }

    private fun sectionTitle(value: String): TextView = TextView(context).apply {
        text = value
        textSize = 9f
        letterSpacing = 0.16f
        setTextColor(muted)
        setPadding(dp(2), dp(15), 0, dp(8))
    }

    private fun hudPanel(active: Boolean = false): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                if (active) 0xD91A5276.toInt() else 0xB913304B.toInt(),
                0xA9092035.toInt()
            )
        ).apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), if (active) NexulaTheme.CYAN else 0xAA287DA5.toInt())
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun match(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    private fun weightedParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, dp(64), 1f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        }
}