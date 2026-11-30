
package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView

class JarvisVoiceView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onVoiceToggle()
        fun onEndConversation()
        fun onTextInputRequested()
    }

    var listener: Listener? = null

    private val navy = Color.rgb(7, 22, 40)
    private val panel = Color.rgb(15, 43, 68)
    private val cyan = Color.rgb(0, 220, 255)
    private val white = Color.rgb(225, 243, 255)
    private val muted = Color.rgb(135, 174, 200)
    private val purple = Color.rgb(133, 105, 255)

    private lateinit var statusText: TextView
    private lateinit var transcriptContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var voiceButton: Button
    private lateinit var voiceHud: OrbView
    private lateinit var orbStatusText: TextView
    private lateinit var hologramPanel: HologramPanelView

    private var listening = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(18), dp(16), dp(14))
        setBackgroundColor(navy)

        createHeader()
        createVoiceCore()
        createStatus()
        createTranscript()
        createControls()
    }

    private fun createHeader() {
        val brand = TextView(context).apply {
            text = NexulaTheme.BRAND_NAME
            textSize = 25f
            letterSpacing = 0.16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(context).apply {
            text = "J.A.R.V.I.S. LIVE VOICE INTERFACE"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }

        addView(
            brand,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            subtitle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(20)
            }
        )
    }

    private fun createVoiceCore() {
        voiceHud = OrbView(context).apply {
            setState(OrbView.OrbState.LISTENING)
            contentDescription = "Nexula Arc Reactor. Tap to toggle live voice."
            isClickable = true
            setOnClickListener { listener?.onVoiceToggle() }
        }

        val reactorStage = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        reactorStage.addView(
            voiceHud,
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
        addView(
            reactorStage,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(250)
            ).apply { bottomMargin = dp(4) }
        )

        orbStatusText = TextView(context).apply {
            text = "तैयार हूँ"
            textSize = 12f
            letterSpacing = 0.06f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(1), 0, dp(6))
        }
        addView(
            orbStatusText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val coreCaption = TextView(context).apply {
            text = "NEXULA VOICE CORE"
            textSize = 10f
            letterSpacing = 0.15f
            setTextColor(purple)
            gravity = Gravity.CENTER
        }

        addView(
            coreCaption,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createStatus() {
        statusText = TextView(context).apply {
            text = "VOICE SYSTEM STANDBY"
            textSize = 12f
            letterSpacing = 0.10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
        }

        addView(
            statusText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createTranscript() {
        val title = TextView(context).apply {
            text = "CONVERSATION"
            textSize = 10f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(muted)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }

        addView(
            title,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        scrollView = ScrollView(context).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            background = roundedBackground(panel, 14)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        transcriptContainer = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        scrollView.addView(
            transcriptContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                bottomMargin = dp(14)
            }
        )

        addTranscript(
            "NEXULA",
            "Welcome Sir, Nexula is online.",
            false
        )
    }

    private fun createControls() {
        voiceButton = Button(context).apply {
            text = "START LIVE VOICE"
            textSize = 12f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = roundedBackground(
                Color.rgb(0, 112, 165),
                14
            )
            stateListAnimator = null

            setOnClickListener {
                listener?.onVoiceToggle()
            }
        }

        addView(
            voiceButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(54)
            ).apply {
                bottomMargin = dp(8)
            }
        )

        val secondaryRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }

        val textButton = createSecondaryButton("TYPE MESSAGE") {
            listener?.onTextInputRequested()
        }

        val endButton = createSecondaryButton("END SESSION") {
            listener?.onEndConversation()
        }

        secondaryRow.addView(
            textButton,
            LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                rightMargin = dp(5)
            }
        )

        secondaryRow.addView(
            endButton,
            LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                leftMargin = dp(5)
            }
        )

        addView(
            secondaryRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createSecondaryButton(
        label: String,
        action: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            textSize = 10f
            isAllCaps = false
            setTextColor(cyan)
            background = roundedBackground(navy, 12)
            stateListAnimator = null
            setOnClickListener { action() }
        }
    }

    fun setVoiceStatus(status: String) {
        statusText.text = status.uppercase()
    }

    fun setHudState(state: JarvisHUD.State) {
        if (!::voiceHud.isInitialized) return
        val orbState = when (state) {
            JarvisHUD.State.THINKING -> OrbView.OrbState.THINKING
            JarvisHUD.State.SPEAKING -> OrbView.OrbState.SPEAKING
            JarvisHUD.State.LISTENING,
            JarvisHUD.State.IDLE -> OrbView.OrbState.LISTENING
        }
        voiceHud.setState(orbState)
        orbStatusText.text = when (state) {
            JarvisHUD.State.LISTENING -> "सुन रहा हूँ"
            JarvisHUD.State.THINKING -> "सोच रहा हूँ"
            JarvisHUD.State.SPEAKING -> "बोल रहा हूँ"
            JarvisHUD.State.IDLE -> if (listening) "सुन रहा हूँ" else "तैयार हूँ"
        }
    }

    fun setAudioLevel(level: Float) {
        if (::voiceHud.isInitialized) voiceHud.setLevel(level)
    }

    fun setMood(mood: OrbMood) {
        if (::voiceHud.isInitialized) voiceHud.setMood(mood)
    }

    fun showHologram(title: String, message: String) {
        if (::hologramPanel.isInitialized) hologramPanel.showPanel(title, message)
    }

    fun setListening(active: Boolean) {
        listening = active
        setHudState(if (active) JarvisHUD.State.LISTENING else JarvisHUD.State.IDLE)

        voiceButton.text = if (active) {
            "STOP LISTENING"
        } else {
            "START LIVE VOICE"
        }

        statusText.text = if (active) {
            "LISTENING FOR YOUR VOICE..."
        } else {
            "VOICE SYSTEM STANDBY"
        }
    }

    fun addTranscript(
        speaker: String,
        message: String,
        isUser: Boolean
    ) {
        val item = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }

        val name = TextView(context).apply {
            text = speaker.uppercase()
            textSize = 9f
            letterSpacing = 0.1f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (isUser) muted else cyan)
        }

        val content = TextView(context).apply {
            text = message
            textSize = 13f
            setTextColor(white)
            setPadding(0, dp(4), 0, 0)
            setTextIsSelectable(true)
        }

        item.addView(name)
        item.addView(content)

        transcriptContainer.addView(
            item,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        scrollView.post {
            scrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    fun clearTranscript() {
        transcriptContainer.removeAllViews()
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
