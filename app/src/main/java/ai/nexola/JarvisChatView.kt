
package ai.nexola

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class JarvisChatView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onSendMessage(message: String)
        fun onMicrophoneRequested()
    }

    var listener: Listener? = null

    private val navy = Color.rgb(8, 26, 45)
    private val panel = Color.rgb(16, 43, 69)
    private val cyan = Color.rgb(0, 217, 255)
    private val white = Color.rgb(225, 243, 255)
    private val muted = Color.rgb(135, 174, 200)

    private lateinit var messageContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var messageInput: EditText
    private lateinit var sendButton: Button
    private lateinit var typingIndicator: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(navy)

        createHeader()
        createMessagesArea()
        createTypingIndicator()
        createInputArea()

        addMessage(
            "Nexula",
            "Welcome Sir, Nexula is online. How can I assist you?",
            false
        )
    }

    private fun createHeader() {
        val header = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(14))
            background = roundedBackground(panel, 0)
        }

        val title = TextView(context).apply {
            text = NexulaTheme.BRAND_NAME
            textSize = 21f
            letterSpacing = 0.14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(context).apply {
            text = "SECURE AI COMMUNICATION CHANNEL"
            textSize = 9f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }

        header.addView(title)
        header.addView(subtitle)

        addView(
            header,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createMessagesArea() {
        scrollView = ScrollView(context).apply {
            isFillViewport = false
            clipToPadding = false
            setPadding(dp(12), dp(14), dp(12), dp(12))
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        messageContainer = LinearLayout(context).apply {
            orientation = VERTICAL
        }

        scrollView.addView(
            messageContainer,
            ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT
            )
        )

        addView(
            scrollView,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
    }

    private fun createTypingIndicator() {
        typingIndicator = TextView(context).apply {
            text = "NEXULA IS THINKING..."
            textSize = 10f
            letterSpacing = 0.1f
            setTextColor(cyan)
            setPadding(dp(18), dp(6), dp(18), dp(8))
            visibility = View.GONE
        }

        addView(
            typingIndicator,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createInputArea() {
        val inputPanel = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(12))
            background = roundedBackground(panel, 16)
        }

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        messageInput = EditText(context).apply {
            hint = "Message Nexula..."
            textSize = 14f
            setTextColor(white)
            setHintTextColor(muted)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBackground(navy, 12)
            minLines = 1
            maxLines = 5
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = false
        }

        row.addView(
            messageInput,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        val micButton = Button(context).apply {
            text = "MIC"
            textSize = 10f
            isAllCaps = false
            setTextColor(cyan)
            background = roundedBackground(navy, 12)
            stateListAnimator = null

            setOnClickListener {
                listener?.onMicrophoneRequested()
            }
        }

        row.addView(
            micButton,
            LinearLayout.LayoutParams(dp(60), dp(48))
        )

        sendButton = Button(context).apply {
            text = "SEND"
            textSize = 10f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                colors = intArrayOf(
                    Color.rgb(0, 130, 190),
                    Color.rgb(0, 85, 155)
                )
                cornerRadius = dp(12).toFloat()
            }
            stateListAnimator = null

            setOnClickListener {
                sendCurrentMessage()
            }
        }

        row.addView(
            sendButton,
            LinearLayout.LayoutParams(dp(72), dp(48))
        )

        inputPanel.addView(
            row,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )

        val footer = TextView(context).apply {
            text = "NEXULA AI  •  ALWAYS READY TO ASSIST"
            textSize = 8f
            letterSpacing = 0.08f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(9), 0, 0)
        }

        inputPanel.addView(footer)

        val params = LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(dp(10), dp(6), dp(10), dp(10))
        }

        addView(inputPanel, params)
    }

    private fun sendCurrentMessage() {
        val message = messageInput.text.toString().trim()

        if (message.isEmpty()) return

        messageInput.text.clear()
        addMessage("Sir", message, true)
        listener?.onSendMessage(message)
    }

    fun addMessage(
        sender: String,
        message: String,
        isUser: Boolean
    ) {
        val wrapper = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = if (isUser) {
                Gravity.END
            } else {
                Gravity.START
            }
            setPadding(0, dp(5), 0, dp(5))
        }

        val label = TextView(context).apply {
            text = if (isUser) "YOU" else "NEXULA"
            textSize = 9f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (isUser) muted else cyan)
            setPadding(dp(5), 0, dp(5), dp(4))
        }

        val bubble = TextView(context).apply {
            text = message
            textSize = 14f
            setTextColor(white)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = roundedBackground(
                if (isUser) {
                    Color.rgb(20, 62, 91)
                } else {
                    panel
                },
                14
            )
            maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
            setTextIsSelectable(true)
        }

        wrapper.addView(label)
        wrapper.addView(bubble)

        if (!isUser) {
            val copyButton = TextView(context).apply {
                text = "COPY"
                textSize = 9f
                setTextColor(cyan)
                setPadding(dp(6), dp(7), dp(6), dp(3))
                isClickable = true

                setOnClickListener {
                    val clipboard = context.getSystemService(
                        Context.CLIPBOARD_SERVICE
                    ) as ClipboardManager

                    clipboard.setPrimaryClip(
                        ClipData.newPlainText(
                            "Nexula message",
                            message
                        )
                    )
                }
            }

            wrapper.addView(copyButton)
        }

        messageContainer.addView(
            wrapper,
            LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )

        scrollView.post {
            scrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    fun showThinking(show: Boolean) {
        typingIndicator.visibility =
            if (show) View.VISIBLE else View.GONE
    }

    fun clearMessages() {
        messageContainer.removeAllViews()
    }

    fun setInputEnabled(enabled: Boolean) {
        messageInput.isEnabled = enabled
        sendButton.isEnabled = enabled
    }

    fun setDraftMessage(message: String) {
        messageInput.setText(message)
        messageInput.setSelection(message.length)
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), Color.argb(65, 0, 217, 255))
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
