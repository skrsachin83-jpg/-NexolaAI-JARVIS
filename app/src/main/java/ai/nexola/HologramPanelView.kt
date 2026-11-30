package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.TextView

/**
 * Small translucent HUD card. It floats in, stays readable for eight seconds,
 * then fades away without blocking the orb or the screen controls.
 */
class HologramPanelView(context: Context) : TextView(context) {
    private val handler = Handler(Looper.getMainLooper())
    private var hideTask: Runnable? = null

    init {
        textSize = 10.5f
        gravity = Gravity.CENTER_VERTICAL
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Color.rgb(206, 247, 255))
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(11).toFloat()
            setColor(Color.argb(26, 56, 214, 245))
            setStroke(dp(1), Color.argb(190, 56, 214, 245))
        }
        elevation = dp(8).toFloat()
        alpha = 0f
        visibility = GONE
        isClickable = false
        isFocusable = false
    }

    fun showPanel(title: String, message: String) {
        hideTask?.let { handler.removeCallbacks(it) }
        text = "$title\n$message"
        visibility = VISIBLE
        animate().cancel()
        alpha = 0f
        translationY = dp(9).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(320L).start()

        hideTask = Runnable {
            animate().alpha(0f).translationY(-dp(7).toFloat()).setDuration(420L)
                .withEndAction { visibility = GONE }
                .start()
        }
        handler.postDelayed(hideTask!!, 8000L)
    }

    fun clearPanel() {
        hideTask?.let { handler.removeCallbacks(it) }
        hideTask = null
        animate().cancel()
        alpha = 0f
        visibility = GONE
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
