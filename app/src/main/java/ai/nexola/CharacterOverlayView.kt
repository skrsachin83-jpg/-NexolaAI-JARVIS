package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Handler
import android.os.Looper

/**
 * One shared, temporary character indicator used by Home, Chat and Voice.
 * It is hidden while idle and fades away shortly after the assistant finishes.
 */
class CharacterOverlayView(context: Context) : LinearLayout(context) {
    private val orb = OrbView(context)
    private val nameLabel = TextView(context)
    private val stateLabel = TextView(context)
    private val handler = Handler(Looper.getMainLooper())
    private var hideRunnable: Runnable? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        isClickable = false
        isFocusable = false
        alpha = 0f
        visibility = View.GONE
        clipChildren = false
        clipToPadding = false

        orb.setState(OrbView.OrbState.LISTENING)
        addView(orb, LayoutParams(dp(164), dp(164)))

        nameLabel.apply {
            text = "NEXULA"
            textSize = 11f
            letterSpacing = 0.18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(130, 235, 255))
            setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.rgb(0, 160, 255))
            setPadding(0, dp(2), 0, 0)
        }
        addView(nameLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        stateLabel.apply {
            text = "LISTENING · सुन रहा हूँ"
            textSize = 9f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(160, 205, 225))
            setPadding(0, dp(5), 0, 0)
        }
        addView(stateLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun showCharacter(name: String, state: OrbView.OrbState) {
        hideRunnable?.let { handler.removeCallbacks(it) }
        hideRunnable = null
        nameLabel.text = name.uppercase()
        orb.setState(state)
        stateLabel.text = when (state) {
            OrbView.OrbState.LISTENING -> "LISTENING · सुन रहा हूँ"
            OrbView.OrbState.THINKING -> "THINKING · सोच रहा हूँ"
            OrbView.OrbState.SPEAKING -> "SPEAKING · जवाब दे रहा हूँ"
        }
        if (visibility != View.VISIBLE) {
            alpha = 0f
            visibility = View.VISIBLE
            animate().alpha(1f).setDuration(180L).start()
        }
    }

    fun hideNow() {
        hideRunnable?.let { handler.removeCallbacks(it) }
        hideRunnable = null
        if (visibility != View.VISIBLE) return
        animate().cancel()
        animate().alpha(0f).setDuration(220L).withEndAction {
            visibility = View.GONE
        }.start()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
