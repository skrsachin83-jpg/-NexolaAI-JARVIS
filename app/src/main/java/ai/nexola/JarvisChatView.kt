
package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class JarvisChatView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onSendMessage(message: String)
        fun onMicrophoneRequested()
        fun onSpeakMessage(message: String)
    }

    var listener: Listener? = null

    private val navy = Color.rgb(5, 16, 31)
    private val panel = Color.rgb(15, 37, 59)
    private val cyan = Color.rgb(0, 220, 255)
    private val white = Color.rgb(230, 244, 255)
    private val muted = Color.rgb(135, 174, 200)

    private val messageContainer = LinearLayout(context)
    private val inputField = EditText(context)
    private val sendButton = Button(context)
    private val micButton = Button(context)
    private val thinkingText = TextView(context)
    private val orbView = OrbView(context)
    private lateinit var orbPanel: LinearLayout
    private lateinit var orbStatusText: TextView
    private lateinit var messageScroll: ScrollView

    init {
        orientation = VERTICAL
        setBackgroundColor(navy)
        setPadding(dp(12), dp(10), dp(12), dp(10))

        createHeader()
        createOrb()
        createMessages()
        createInputPanel()
    }

    private fun createHeader() {
        val header = TextView(context).apply {
            text = "NEXULA  •  AI CHAT"
            textSize = 19f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(16))
        }

        addView(
            header,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createOrb() {
        orbPanel = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(0), 0, dp(5))
        }

        orbView.apply {
            setState(OrbView.OrbState.LISTENING)
            contentDescription = "Nexula Arc Reactor. Live assistant status."
        }
        orbPanel.addView(
            orbView,
            LinearLayout.LayoutParams(dp(188), dp(188))
        )

        orbStatusText = TextView(context).apply {
            text = "तैयार हूँ"
            textSize = 12f
            letterSpacing = 0.06f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(cyan)
            setPadding(0, dp(1), 0, dp(7))
        }
        orbPanel.addView(
            orbStatusText,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            orbPanel,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    fun setEmbeddedOrbVisible(visible: Boolean) {
        if (::orbPanel.isInitialized) orbPanel.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setOrbState(state: OrbView.OrbState, ready: Boolean = false) {
        orbView.setState(state)
        orbStatusText.text = when {
            ready -> "तैयार हूँ"
            state == OrbView.OrbState.LISTENING -> "सुन रहा हूँ"
            state == OrbView.OrbState.THINKING -> "सोच रहा हूँ"
            else -> "बोल रहा हूँ"
        }
    }

    fun setOrbLevel(level: Float) {
        orbView.setLevel(level)
    }

    private fun createMessages() {
        messageScroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
        }

        messageContainer.orientation = VERTICAL
        messageContainer.setPadding(dp(4), dp(8), dp(4), dp(8))

        messageScroll.addView(
            messageContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        thinkingText.apply {
            text = "Nexula is thinking..."
            textSize = 12f
            setTextColor(cyan)
            visibility = View.GONE
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        messageContainer.addView(thinkingText)

        addView(
            messageScroll,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
    }

    private fun createInputPanel() {
        val inputPanel = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(7), dp(6), dp(7))
            background = roundedBackground(panel, 16)
        }

        inputField.apply {
            hint = "Message Nexula..."
            textSize = 14f
            setTextColor(white)
            setHintTextColor(muted)
            setSingleLine(false)
            maxLines = 4
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = null
        }

        micButton.apply {
            text = "MIC"
            textSize = 10f
            isAllCaps = false
            setTextColor(cyan)
            background = roundedBackground(navy, 10)
            setOnClickListener {
                listener?.onMicrophoneRequested()
            }
        }

        sendButton.apply {
            text = "SEND"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.BLACK)
            setTypeface(null, Typeface.BOLD)
            background = roundedBackground(cyan, 10)

            setOnClickListener {
                val message = inputField.text.toString().trim()

                if (message.isNotEmpty()) {
                    listener?.onSendMessage(message)
                    inputField.text.clear()
                }
            }
        }

        inputPanel.addView(
            inputField,
            LinearLayout.LayoutParams(
                0,
                LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        inputPanel.addView(
            micButton,
            LinearLayout.LayoutParams(
                dp(48),
                dp(44)
            ).apply {
                marginStart = dp(5)
            }
        )

        inputPanel.addView(
            sendButton,
            LinearLayout.LayoutParams(
                dp(58),
                dp(44)
            ).apply {
                marginStart = dp(5)
            }
        )

        addView(
            inputPanel,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        )
    }

    fun addMessage(
        sender: String,
        message: String,
        isUser: Boolean
    ) {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = roundedBackground(
                if (isUser) Color.rgb(18, 65, 91) else panel,
                14
            )
        }

        val name = TextView(context).apply {
            text = sender
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (isUser) cyan else Color.rgb(130, 220, 255))
        }

        val body = TextView(context).apply {
            text = message
            textSize = 14f
            setTextColor(white)
            setPadding(0, dp(5), 0, 0)
            setTextIsSelectable(true)
        }

        card.addView(name)
        card.addView(body)

        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8), 0, 0)
        }
        fun actionLabel(label: String, click: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(cyan)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { click() }
            }
        }
        actions.addView(actionLabel("COPY") {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Nexula message", message))
            android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
        })
        if (!isUser) {
            actions.addView(actionLabel("LISTEN") {
                listener?.onSpeakMessage(message)
            })
        }
        card.addView(actions)

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            addView(
                card,
                LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT
                )
            )
        }

        messageContainer.addView(
            row,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
        )
        messageScroll.post { messageScroll.fullScroll(View.FOCUS_DOWN) }
    }

    fun showThinking(show: Boolean) {
        thinkingText.visibility = if (show) View.VISIBLE else View.GONE
    }

    fun clearMessages() {
        messageContainer.removeAllViews()
        messageContainer.addView(thinkingText)
        thinkingText.visibility = View.GONE
    }

    fun setInputEnabled(enabled: Boolean) {
        inputField.isEnabled = enabled
        sendButton.isEnabled = enabled
        micButton.isEnabled = enabled
        sendButton.alpha = if (enabled) 1f else 0.5f
        micButton.alpha = if (enabled) 1f else 0.5f
    }

    fun setDraftMessage(message: String) {
        inputField.setText(message)
        inputField.setSelection(inputField.text.length)
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), Color.argb(65, 0, 220, 255))
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
