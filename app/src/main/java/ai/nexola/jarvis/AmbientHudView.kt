package ai.nexola.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen, touch-through holographic energy field behind the existing Arc Reactor.
 * It deliberately draws no branding, status text, buttons or controls.
 */
class AmbientHudView(context: Context) : View(context), OrbStateHolder.StateListener {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private var phase = 0f

    override fun onAttachedToWindow() { super.onAttachedToWindow(); OrbStateHolder.addStateListener(this); if (OrbStateHolder.snap.state != OrbState.IDLE) invalidate() }
    override fun onDetachedFromWindow() { OrbStateHolder.removeStateListener(this); super.onDetachedFromWindow() }
    override fun onOrbStateChanged(state: OrbState) { invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val snap = OrbStateHolder.snap
        if (!OrbBehaviorPolicy.shouldDraw(snap.state)) return

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.47f
        val radius = min(w, h) * 0.49f
        val color = snap.avatar.baseColor
        val fast = when (snap.state) {
            OrbState.THINKING -> 2.6f
            OrbState.SPEAKING -> 1.8f
            OrbState.LISTENING -> 0.85f
            OrbState.IDLE -> 0f
        }
        phase += 0.018f * fast

        // Soft full-screen atmospheric bloom, strongest around the reactor.
        glow.style = Paint.Style.FILL
        glow.shader = RadialGradient(
            cx, cy, radius * 1.18f,
            intArrayOf(withAlpha(color, if (snap.state == OrbState.THINKING) 54 else 38),
                withAlpha(color, 15), Color.TRANSPARENT),
            floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, glow)
        glow.shader = null

        // Large, faint concentric HUD rings that extend across the display.
        for (i in 0..5) {
            val r = radius * (0.56f + i * 0.115f)
            line.color = withAlpha(color, (30 - i * 3).coerceAtLeast(8))
            line.strokeWidth = if (i == 2) 2.2f else 1f
            line.pathEffect = null
            canvas.drawCircle(cx, cy, r, line)
        }

        // Rotating segmented energy arcs.
        for (i in 0..3) {
            val r = radius * (0.72f + i * 0.095f)
            line.color = withAlpha(color, 62 - i * 9)
            line.strokeWidth = if (i == 1) 3f else 1.6f
            val rect = android.graphics.RectF(cx-r, cy-r, cx+r, cy+r)
            val start = phase * (if (i % 2 == 0) 55f else -42f) + i * 73f
            canvas.drawArc(rect, start, 42f + i * 7f, false, line)
            canvas.drawArc(rect, start + 178f, 27f + i * 5f, false, line)
        }

        // Circuit traces from the four screen edges toward the reactor.
        line.color = withAlpha(color, 34)
        line.strokeWidth = 1.25f
        for (i in 0..7) {
            val offset = (i + 1) / 9f
            val y = h * offset
            path.reset()
            if (i % 2 == 0) {
                path.moveTo(0f, y)
                path.lineTo(w * 0.12f, y)
                path.lineTo(w * 0.18f, y + (if (i % 4 == 0) 34f else -34f))
                path.lineTo(w * 0.31f, y + (if (i % 4 == 0) 34f else -34f))
            } else {
                path.moveTo(w, y)
                path.lineTo(w * 0.88f, y)
                path.lineTo(w * 0.82f, y + (if (i % 3 == 0) 30f else -30f))
                path.lineTo(w * 0.69f, y + (if (i % 3 == 0) 30f else -30f))
            }
            canvas.drawPath(path, line)
        }

        // Moving energy particles around the core.
        glow.style = Paint.Style.FILL
        for (i in 0 until 42) {
            val a = i * (2f * PI.toFloat() / 42f) + phase * (if (i % 2 == 0) 1f else -0.72f)
            val rr = radius * (0.68f + (i % 5) * 0.075f)
            val x = cx + cos(a) * rr
            val y = cy + sin(a) * rr
            glow.color = withAlpha(color, 45 + (i % 4) * 22)
            canvas.drawCircle(x, y, if (i % 7 == 0) 3.2f else 1.4f, glow)
        }

        postInvalidateDelayed(33)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
