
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
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.TextView

class JarvisVoiceView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onVoiceToggle()
        fun onEndConversation()
        fun onTextInputRequested()
        fun onVoiceModeChanged(mode: VoiceEngineMode)
    }

    var listener: Listener? = null

    private val navy = NexulaTheme.BACKGROUND
    private val panel = NexulaTheme.PANEL
    private val cyan = NexulaTheme.CYAN
    private val white = NexulaTheme.TEXT_PRIMARY
    private val muted = NexulaTheme.TEXT_MUTED
    private val purple = Color.rgb(133, 105, 255)

    private lateinit var statusText: TextView
    private lateinit var cloudStatusText: TextView
    private lateinit var voiceModeSpinner: Spinner
    private var updatingVoiceMode = false
    private lateinit var transcriptContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var voiceButton: Button

    private var listening = false
    private lateinit var coreCaption: TextView
    private lateinit var brandTitle: TextView
    private lateinit var subtitleText: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(18), dp(16), dp(14))
        background = NexulaTheme.screenBackground()

        createHeader()
        createVoiceCore()
        createStatus()
        createTranscript()
        createControls()
    }

    private fun createHeader() {
        brandTitle = TextView(context).apply {
            text = NexulaTheme.BRAND_NAME
            textSize = 25f
            letterSpacing = 0.16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }

        subtitleText = TextView(context).apply {
            text = "NATURAL VOICE • REAL-TIME INTELLIGENCE"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }

        addView(
            brandTitle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            subtitleText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(20)
            }
        )
    }

    private fun createVoiceCore() {
        // Shared avatar-aware reactor, matching Home, ambient and lock-screen visuals.
        val reactor = ai.nexola.jarvis.OrbView(context).apply { maxFps = 30 }
        addView(reactor, LinearLayout.LayoutParams(dp(250), dp(250)).apply { bottomMargin = dp(8) })
        coreCaption = TextView(context).apply {
            text = "JARVIS CORE"
            textSize = 10f
            letterSpacing = 0.15f
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }
        addView(coreCaption, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setAvatar(ai.nexola.jarvis.OrbStateHolder.snap.avatar)
    }

    fun setAvatar(avatar: ai.nexola.jarvis.Avatar) {
        ai.nexola.jarvis.OrbStateHolder.setAvatar(avatar)
        val lockedAvatar = ai.nexola.jarvis.OrbStateHolder.snap.avatar
        if (::coreCaption.isInitialized) {
            coreCaption.text = "${lockedAvatar.displayName.uppercase()} ARC REACTOR"
            coreCaption.setTextColor(lockedAvatar.baseColor)
        }
        if (::brandTitle.isInitialized) {
            brandTitle.text = lockedAvatar.displayName.uppercase()
            brandTitle.setTextColor(lockedAvatar.baseColor)
        }
        if (::subtitleText.isInitialized) {
            subtitleText.text = "${lockedAvatar.displayName.uppercase()} — LIVE VOICE"
        }
    }

    private fun createStatus() {
        statusText = TextView(context).apply {
            text = "VOICE CORE STANDBY"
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
        cloudStatusText = TextView(context).apply {
            text = "Cloud voice ON"; textSize = 10f; letterSpacing = 0.04f
            setTextColor(muted); gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(6))
        }
        addView(cloudStatusText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val modeLabel = TextView(context).apply {
            text = "VOICE ENGINE MODE"
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(2))
        }
        addView(modeLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        voiceModeSpinner = Spinner(context)
        voiceModeSpinner.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            VoiceEngineMode.entries.map { it.label }
        )
        voiceModeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!updatingVoiceMode) {
                    listener?.onVoiceModeChanged(VoiceEngineMode.entries.getOrElse(position) { VoiceEngineMode.AUTO })
                }
            }
        }
        addView(voiceModeSpinner, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
    }

    private fun createTranscript() {
        val title = TextView(context).apply {
            text = "LIVE TRANSCRIPT"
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

        // Transcript starts empty; the selected avatar greets when Live Voice begins.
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
    fun setCloudVoiceStatus(status: String) {
        if (::cloudStatusText.isInitialized) cloudStatusText.text = status
    }

    fun setVoiceEngineMode(mode: VoiceEngineMode) {
        if (!::voiceModeSpinner.isInitialized) return
        updatingVoiceMode = true
        voiceModeSpinner.setSelection(VoiceEngineMode.entries.indexOf(mode).coerceAtLeast(0))
        updatingVoiceMode = false
    }

    fun setListening(active: Boolean) {
        listening = active

        voiceButton.text = if (active) {
            "STOP LISTENING"
        } else {
            "START LIVE VOICE"
        }

        ai.nexola.jarvis.OrbStateHolder.setState(if (active) ai.nexola.jarvis.OrbState.LISTENING else ai.nexola.jarvis.OrbState.IDLE)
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
