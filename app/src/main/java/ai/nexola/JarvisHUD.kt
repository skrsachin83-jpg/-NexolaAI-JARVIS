
package ai.nexola

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class JarvisHUD @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), ai.nexola.jarvis.OrbStateHolder.StateListener {

    enum class State {
        IDLE,
        LISTENING,
        THINKING,
        SPEAKING
    }

    private var startTime = SystemClock.uptimeMillis()

    private val cyan = Color.rgb(0, 217, 255)
    private val brightCyan = Color.rgb(130, 245, 255)
    private val blue = Color.rgb(35, 130, 255)
    private val purple = Color.rgb(135, 90, 255)
    private val white = Color.rgb(220, 248, 255)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val rect = RectF()

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density

    fun setState(state: State) {
        val orbState = when (state) {
            State.IDLE -> ai.nexola.jarvis.OrbState.IDLE
            State.LISTENING -> ai.nexola.jarvis.OrbState.LISTENING
            State.THINKING -> ai.nexola.jarvis.OrbState.THINKING
            State.SPEAKING -> ai.nexola.jarvis.OrbState.SPEAKING
        }
        ai.nexola.jarvis.OrbStateHolder.setState(orbState)
    }

    fun getState(): State = when (ai.nexola.jarvis.OrbStateHolder.snap.state) {
        ai.nexola.jarvis.OrbState.IDLE -> State.IDLE
        ai.nexola.jarvis.OrbState.LISTENING -> State.LISTENING
        ai.nexola.jarvis.OrbState.THINKING -> State.THINKING
        ai.nexola.jarvis.OrbState.SPEAKING -> State.SPEAKING
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ai.nexola.jarvis.OrbStateHolder.addStateListener(this)
        if (getState() != State.IDLE) invalidate()
    }

    override fun onDetachedFromWindow() {
        ai.nexola.jarvis.OrbStateHolder.removeStateListener(this)
        super.onDetachedFromWindow()
    }

    override fun onOrbStateChanged(state: ai.nexola.jarvis.OrbState) {
        startTime = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val currentState = getState()
        if (currentState == State.IDLE) return

        val elapsed =
            (SystemClock.uptimeMillis() - startTime) / 1000f

        val cx = width / 2f
        val cy = height * 0.43f
        val radius = min(width * 0.39f, height * 0.36f)

        if (radius <= 0f) return

        val pulse = (sin(elapsed * 2.2f) + 1f) / 2f

        val rotationSpeed = when (currentState) {
            State.IDLE -> 12f
            State.LISTENING -> 38f
            State.THINKING -> 75f
            State.SPEAKING -> 28f
        }

        val rotation = elapsed * rotationSpeed

        val glow = when (currentState) {
            State.IDLE -> 0.65f + pulse * 0.2f
            State.LISTENING -> 0.8f + pulse * 0.2f
            State.THINKING -> 0.85f
            State.SPEAKING -> 0.7f + pulse * 0.3f
        }

        drawOuterGlow(canvas, cx, cy, radius, glow)
        drawOrbRings(canvas, cx, cy, radius, rotation)
        drawRadialTicks(canvas, cx, cy, radius, rotation)
        drawOrbitDots(canvas, cx, cy, radius, rotation)
        drawReactorCore(canvas, cx, cy, radius, pulse)

        if (currentState == State.SPEAKING) {
            drawSoundWaves(canvas, cx, cy, radius, elapsed)
        }

        drawStatus(canvas, cx, elapsed, currentState)

        // Keep animation running only while attached.
        if (isAttachedToWindow) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawOuterGlow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        glow: Float
    ) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx,
            cy,
            radius * 1.25f,
            intArrayOf(
                Color.argb((55 * glow).toInt(), 0, 190, 255),
                Color.argb((24 * glow).toInt(), 0, 100, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )

        canvas.drawCircle(cx, cy, radius * 1.25f, paint)
        paint.shader = null
    }

    private fun drawOrbRings(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        rotation: Float
    ) {
        // Outer circular frame
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.5f)
        paint.color = Color.argb(125, 0, 217, 255)
        canvas.drawCircle(cx, cy, radius, paint)

        // Rotating segmented rings
        val ringRadii = floatArrayOf(
            radius * 0.91f,
            radius * 0.77f,
            radius * 0.63f,
            radius * 0.48f
        )

        ringRadii.forEachIndexed { index, ringRadius ->
            paint.strokeWidth = dp(
                if (index == 1) 2f else 1.2f
            )

            paint.color = when (index) {
                1 -> Color.argb(210, 0, 217, 255)
                2 -> Color.argb(170, 70, 160, 255)
                else -> Color.argb(130, 0, 190, 255)
            }

            rect.set(
                cx - ringRadius,
                cy - ringRadius,
                cx + ringRadius,
                cy + ringRadius
            )

            val direction = if (index % 2 == 0) 1f else -1f
            val start = rotation * direction + index * 47f

            canvas.drawArc(
                rect,
                start,
                235f,
                false,
                paint
            )

            canvas.drawArc(
                rect,
                start + 250f,
                55f,
                false,
                paint
            )
        }

        // Fine inner ring
        paint.strokeWidth = dp(0.8f)
        paint.color = Color.argb(100, 130, 90, 255)
        canvas.drawCircle(cx, cy, radius * 0.36f, paint)
    }

    private fun drawRadialTicks(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        rotation: Float
    ) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.4f)

        for (i in 0 until 72) {
            val angle = Math.toRadians(
                (i * 5f + rotation * 0.35f).toDouble()
            )

            val outer = radius * 0.98f
            val inner = if (i % 6 == 0) {
                radius * 0.88f
            } else {
                radius * 0.94f
            }

            val x1 = cx + cos(angle).toFloat() * inner
            val y1 = cy + sin(angle).toFloat() * inner
            val x2 = cx + cos(angle).toFloat() * outer
            val y2 = cy + sin(angle).toFloat() * outer

            paint.color = if (i % 6 == 0) {
                Color.argb(210, 0, 217, 255)
            } else {
                Color.argb(90, 65, 170, 220)
            }

            canvas.drawLine(x1, y1, x2, y2, paint)
        }
    }

    private fun drawOrbitDots(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        rotation: Float
    ) {
        paint.style = Paint.Style.FILL

        for (i in 0 until 6) {
            val angle = Math.toRadians(
                (rotation * (if (i % 2 == 0) 1 else -1) +
                    i * 60f).toDouble()
            )

            val orbitRadius = radius * 0.72f
            val x = cx + cos(angle).toFloat() * orbitRadius
            val y = cy + sin(angle).toFloat() * orbitRadius

            paint.color = if (i % 2 == 0) cyan else purple
            canvas.drawCircle(x, y, dp(3.2f), paint)
            canvas.drawCircle(x, y, dp(6f), Paint().apply {
                color = Color.argb(55, 0, 217, 255)
                style = Paint.Style.FILL
                isAntiAlias = true
            })
        }
    }

    private fun drawReactorCore(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        pulse: Float
    ) {
        val coreRadius = radius * (
            0.24f + pulse * 0.018f
        )

        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx,
            cy,
            coreRadius * 1.7f,
            intArrayOf(
                brightCyan,
                cyan,
                Color.argb(170, 0, 100, 220),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.28f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )

        canvas.drawCircle(cx, cy, coreRadius * 1.7f, paint)
        paint.shader = null

        paint.color = Color.argb(220, 5, 45, 75)
        canvas.drawCircle(cx, cy, coreRadius * 0.72f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)
        paint.color = brightCyan
        canvas.drawCircle(cx, cy, coreRadius * 0.72f, paint)

        paint.style = Paint.Style.FILL
        paint.color = white
        canvas.drawCircle(cx, cy, coreRadius * 0.25f, paint)

        paint.color = Color.argb(100, 0, 217, 255)
        canvas.drawCircle(cx, cy, coreRadius * 0.42f, paint)
    }

    private fun drawSoundWaves(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        elapsed: Float
    ) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)

        for (i in 0 until 3) {
            val wave = (elapsed * 1.5f + i * 0.33f) % 1f
            val waveRadius = radius * (0.28f + wave * 0.65f)
            val alpha = ((1f - wave) * 150).toInt()

            paint.color = Color.argb(alpha, 0, 220, 255)
            canvas.drawCircle(cx, cy, waveRadius, paint)
        }
    }

    private fun drawStatus(
        canvas: Canvas,
        cx: Float,
        elapsed: Float,
        currentState: State
    ) {
        val label = when (currentState) {
            State.IDLE -> "NEXULA STANDBY"
            State.LISTENING -> "LISTENING"
            State.THINKING -> "PROCESSING"
            State.SPEAKING -> "SPEAKING"
        }

        val subLabel = when (currentState) {
            State.IDLE -> "SYSTEM READY"
            State.LISTENING -> "VOICE INPUT ACTIVE"
            State.THINKING -> "ANALYZING REQUEST"
            State.SPEAKING -> "VOICE OUTPUT ACTIVE"
        }

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create(
            "sans-serif-medium",
            Typeface.BOLD
        )

        paint.textSize = dp(14f)
        paint.color = if (
            currentState == State.THINKING
        ) purple else cyan

        val alpha = if (currentState == State.LISTENING) {
            (180 + 75 * ((sin(elapsed * 4f) + 1f) / 2f)).toInt()
        } else {
            230
        }

        paint.alpha = alpha.coerceIn(0, 255)
        canvas.drawText(
            label,
            cx,
            height * 0.86f,
            paint
        )

        paint.alpha = 170
        paint.textSize = dp(9f)
        paint.color = white

        canvas.drawText(
            subLabel,
            cx,
            height * 0.91f,
            paint
        )

        paint.alpha = 255
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // Animation stops automatically when the view is detached.
    }
}
