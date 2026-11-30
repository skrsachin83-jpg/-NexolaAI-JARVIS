package ai.nexola.jarvis

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Transparent layer that shows floating "hologram" cards (weather, time, news, system check,
 * replies on the lock screen). Cards fade in, float, then fade out by themselves.
 * Put one on top of an OrbView. It never intercepts touches.
 */
class HoloCardLayer @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs), OrbStateHolder.HoloListener {

    private val main = Handler(Looper.getMainLooper())
    private var count = 0

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        OrbStateHolder.addHoloListener(this)
    }

    override fun onDetachedFromWindow() {
        OrbStateHolder.removeHoloListener(this)
        super.onDetachedFromWindow()
    }

    override fun onHolo(h: HoloData) {
        val snap = OrbStateHolder.snap
        val accent = OrbPalette.color(snap.avatar, snap.mood)
        val r = Color.red(accent)
        val g = Color.green(accent)
        val b = Color.blue(accent)

        if (childCount >= 3) removeViewAt(0)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(46, r, g, b))
                setStroke(dp(1), Color.argb(150, r, g, b))
            }
            addView(TextView(context).apply {
                text = h.title
                textSize = 12f
                setTextColor(accent)
            })
            if (!h.big.isNullOrEmpty()) {
                addView(TextView(context).apply {
                    text = h.big
                    textSize = 24f
                    setTextColor(Color.WHITE)
                })
            }
            if (!h.small.isNullOrEmpty()) {
                addView(TextView(context).apply {
                    text = h.small
                    textSize = 13f
                    setTextColor(Color.rgb(215, 243, 251))
                })
            }
        }

        val screenW = resources.displayMetrics.widthPixels
        val width = (screenW * if (h.wide) 0.84f else 0.42f).toInt()
        val lp = LayoutParams(width, LayoutParams.WRAP_CONTENT)
        val left = count % 2 == 0
        lp.gravity = if (h.wide) Gravity.TOP or Gravity.CENTER_HORIZONTAL
        else if (left) Gravity.TOP or Gravity.START else Gravity.TOP or Gravity.END
        lp.topMargin = dp(90) + (count % 3) * dp(120)
        lp.marginStart = dp(16)
        lp.marginEnd = dp(16)
        count++

        card.alpha = 0f
        card.translationY = dp(10).toFloat()
        addView(card, lp)
        card.animate().alpha(1f).translationY(0f).setDuration(600).start()

        main.postDelayed({
            card.animate().alpha(0f).setDuration(600).withEndAction {
                if (card.parent === this) removeView(card)
            }.start()
        }, 9000)
    }

    // never take touches
    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?): Boolean = false

    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean = false
}
